package org.example.dsdsrestore;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Process;
import android.telephony.TelephonyManager;

import androidx.annotation.Keep;

import java.lang.reflect.Method;
import java.util.Locale;

/** Runs under Shizuku's shell UID (normally 2000 when started with ADB). */
public final class DsdsUserService extends IDsdsService.Stub {
    private final Context context;

    /** Shizuku API 13+ creates this service with a package Context. */
    @Keep
    public DsdsUserService(Context context) {
        this.context = context;
    }

    private TelephonyManager telephony() {
        Object service = context.getSystemService(Context.TELEPHONY_SERVICE);
        if (!(service instanceof TelephonyManager)) {
            throw new IllegalStateException("TelephonyManager is unavailable in the Shizuku UserService context");
        }
        return (TelephonyManager) service;
    }

    private int permission(String name) {
        return context.checkPermission(name, Process.myPid(), Process.myUid());
    }

    private String property(String name) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Method get = c.getMethod("get", String.class);
            return String.valueOf(get.invoke(null, name));
        } catch (Throwable t) {
            return "<unavailable: " + t.getClass().getSimpleName() + ">";
        }
    }

    @Override
    public String inspect() {
        StringBuilder out = new StringBuilder();
        try {
            TelephonyManager tm = telephony();
            PackageManager pm = context.getPackageManager();
            int uid = Process.myUid();
            int pid = Process.myPid();
            int read = permission("android.permission.READ_PHONE_STATE");
            int modify = permission("android.permission.MODIFY_PHONE_STATE");
            boolean feature = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY);
            boolean subscriptionFeature = pm.hasSystemFeature("android.hardware.telephony.subscription");
            int phones = tm.getPhoneCount();
            int support = tm.isMultiSimSupported();
            boolean reboot = tm.doesSwitchMultiSimConfigTriggerReboot();

            out.append("DSDS Restore — inspection only\n\n");
            out.append("Android API: ").append(Build.VERSION.SDK_INT).append("\n");
            out.append("Shizuku process UID: ").append(uid)
                    .append(uid == 0 ? " (root)" : uid == 2000 ? " (ADB shell)" : " (unexpected)")
                    .append("\n");
            out.append("READ_PHONE_STATE: ").append(grant(read)).append("\n");
            out.append("MODIFY_PHONE_STATE: ").append(grant(modify)).append("\n");
            out.append("FEATURE_TELEPHONY: ").append(feature).append("\n");
            out.append("FEATURE_TELEPHONY_SUBSCRIPTION (API 33+): ").append(subscriptionFeature).append("\n");
            out.append("TelephonyManager phone count: ").append(phones).append("\n");
            out.append("Multi-SIM support: ").append(supportText(support)).append(" (value ").append(support).append(")\n");
            out.append("Modem config change requires reboot: ").append(reboot).append("\n\n");
            out.append("persist.radio.multisim.config = ").append(property("persist.radio.multisim.config")).append("\n");
            out.append("persist.vendor.radio.msimmode = ").append(property("persist.vendor.radio.msimmode")).append("\n");
            out.append("persist.vendor.radio.sim.mode = ").append(property("persist.vendor.radio.sim.mode")).append("\n");
            out.append("telephony.active_modems.max_count = ").append(property("telephony.active_modems.max_count")).append("\n");
            out.append("ro.telephony.max_active_modems = ").append(property("ro.telephony.max_active_modems")).append("\n");
            out.append("ro.telephony.sim_slots.count = ").append(property("ro.telephony.sim_slots.count")).append("\n");
            out.append("ro.telephony.sim.count = ").append(property("ro.telephony.sim.count")).append("\n\n");

            if (uid != 2000 && uid != 0) {
                out.append("STOP: Shizuku is not running this service as shell or root.\n");
            } else if (read != PackageManager.PERMISSION_GRANTED) {
                out.append("STOP: this Shizuku identity does not hold READ_PHONE_STATE.\n");
            } else if (modify != PackageManager.PERMISSION_GRANTED) {
                out.append("STOP: this Shizuku identity does not hold MODIFY_PHONE_STATE. No change can be made using this API.\n");
            } else if (!feature) {
                out.append("STOP: this build does not expose FEATURE_TELEPHONY.\n");
            } else if (phones >= 2) {
                out.append("No repair needed: Android already reports at least two phone instances.\n");
            } else {
                out.append("READY: Shizuku has the required permissions and Android reports one active phone.\n");
                out.append("A DSDS request can be attempted. The system telephony service may reject it if its static modem capability only lists one logical modem. If accepted, the phone may reboot.\n");
            }
        } catch (Throwable t) {
            out.append("Inspection failed: ").append(t.getClass().getName()).append(": ").append(t.getMessage()).append("\n");
            out.append("No configuration was changed.\n");
        }
        return out.toString();
    }

    @Override
    public boolean canEnableDsds() {
        try {
            if (Build.VERSION.SDK_INT < 29) return false;
            if (Process.myUid() != 2000 && Process.myUid() != 0) return false;
            if (permission("android.permission.READ_PHONE_STATE") != PackageManager.PERMISSION_GRANTED) return false;
            if (permission("android.permission.MODIFY_PHONE_STATE") != PackageManager.PERMISSION_GRANTED) return false;
            if (!context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return false;
            TelephonyManager tm = telephony();
            // isMultiSimSupported() can report one-modem capability when the multisim config\n            // property is empty. Do not gate the request on that value; PhoneConfigurationManager\n            // performs its own static modem-capability check before sending a modem command.\n            return tm.getPhoneCount() < 2;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public String enableDsds() {
        try {
            if (!canEnableDsds()) {
                return "Request blocked by the safety checks. Run Inspect again and read the report. No change was made.";
            }
            TelephonyManager tm = telephony();
            boolean reboot = tm.doesSwitchMultiSimConfigTriggerReboot();
            tm.switchMultiSimConfig(2);
            return "Called TelephonyManager.switchMultiSimConfig(2).\n"
                    + "Android reported reboot required: " + reboot + ".\n"
                    + "The call returned without a synchronous exception. This does not prove the modem accepted the request.\n"
                    + "If no reboot occurs, wait about 30 seconds, then reopen this app and run Inspect again.\n"
                    + "This operation does not intentionally erase user data.";
        } catch (SecurityException e) {
            return "Android rejected the request: missing MODIFY_PHONE_STATE or carrier privilege. No change was made.\n" + e;
        } catch (Throwable t) {
            return "The request failed: " + t.getClass().getName() + ": " + t.getMessage() + "\nNo further action was taken.";
        }
    }

    @Override
    public void destroy() {
        System.exit(0);
    }

    private static String grant(int result) {
        return result == PackageManager.PERMISSION_GRANTED ? "GRANTED" : "DENIED";
    }

    private static String supportText(int value) {
        switch (value) {
            case TelephonyManager.MULTISIM_ALLOWED: return "ALLOWED";
            case TelephonyManager.MULTISIM_NOT_SUPPORTED_BY_HARDWARE: return "NOT SUPPORTED BY HARDWARE";
            case TelephonyManager.MULTISIM_NOT_SUPPORTED_BY_CARRIER: return "NOT SUPPORTED BY CARRIER";
            default: return String.format(Locale.ROOT, "UNKNOWN (%d)", value);
        }
    }
}
