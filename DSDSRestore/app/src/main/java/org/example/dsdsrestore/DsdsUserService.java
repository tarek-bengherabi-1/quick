package org.example.dsdsrestore;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.os.Parcel;
import android.os.Process;
import android.telephony.TelephonyManager;

import androidx.annotation.Keep;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Keep
public final class DsdsUserService extends IDsdsService.Stub {
    private final Context context;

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
            Method get = c.getDeclaredMethod("get", String.class);
            get.setAccessible(true);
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
            int read = permission("android.permission.READ_PHONE_STATE");
            int modify = permission("android.permission.MODIFY_PHONE_STATE");

            out.append("DSDS Restore 1.6 — Android inspection\n\n");
            out.append("Android API: ").append(Build.VERSION.SDK_INT).append("\n");
            out.append("Shizuku UID: ").append(uid)
                    .append(uid == 0 ? " (root)" : uid == 2000 ? " (ADB shell)" : " (unexpected)")
                    .append("\n");
            out.append("READ_PHONE_STATE: ").append(grant(read)).append("\n");
            out.append("MODIFY_PHONE_STATE: ").append(grant(modify)).append("\n");
            out.append("FEATURE_TELEPHONY: ")
                    .append(pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)).append("\n");
            out.append("TelephonyManager phone count: ").append(tm.getPhoneCount()).append("\n");
            out.append("Multi-SIM support result: ").append(supportText(tm.isMultiSimSupported()))
                    .append(" (").append(tm.isMultiSimSupported()).append(")\n");
            out.append("Reboot required for modem config change: ")
                    .append(tm.doesSwitchMultiSimConfigTriggerReboot()).append("\n\n");

            out.append("persist.radio.multisim.config = ")
                    .append(property("persist.radio.multisim.config")).append("\n");
            out.append("persist.vendor.radio.msimmode = ")
                    .append(property("persist.vendor.radio.msimmode")).append("\n");
            out.append("persist.vendor.radio.sim.mode = ")
                    .append(property("persist.vendor.radio.sim.mode")).append("\n");
            out.append("persist.vendor.radio.simswitch = ")
                    .append(property("persist.vendor.radio.simswitch")).append("\n");
            out.append("ro.vendor.mtk_ril_mode = ")
                    .append(property("ro.vendor.mtk_ril_mode")).append("\n");
            out.append("ro.vendor.mtk_sim_card_onoff = ")
                    .append(property("ro.vendor.mtk_sim_card_onoff")).append("\n");
            out.append("\nThis build is diagnostic only and does not request a modem change.\n");
        } catch (Throwable t) {
            out.append("Inspection failed: ").append(t.getClass().getName())
                    .append(": ").append(t.getMessage()).append("\n");
        }
        return out.toString();
    }

    @Override
    public String scanMtkApi() {
        StringBuilder out = new StringBuilder();
        out.append("DSDS Restore 1.6 — MediaTek API scan (READ-ONLY)\n\n");
        out.append("No configuration methods are invoked.\n\n");
        try {
            out.append("Hidden-API reflection: ").append(enableHiddenApiReflection()).append("\n\n");
        } catch (Throwable t) {
            out.append("Hidden-API setup warning: ").append(t).append("\n\n");
        }

        IBinder binder = getServiceBinder("phoneEx");
        if (binder == null) {
            out.append("phoneEx Binder: NOT FOUND\n");
        } else {
            out.append("phoneEx Binder: PRESENT\n");
            try {
                out.append("Binder descriptor: ").append(binder.getInterfaceDescriptor()).append("\n");
                out.append("Binder alive: ").append(binder.isBinderAlive()).append("\n");
            } catch (Throwable t) {
                out.append("Binder metadata error: ").append(rootCause(t)).append("\n");
            }
            out.append("\nMTK per-slot read-only state queries:\n");
            out.append("Slot 0: ").append(readMtkSlotState(binder, 0)).append("\n");
            out.append("Slot 1: ").append(readMtkSlotState(binder, 1)).append("\n");
        }

        String[] names = new String[] {
                "com.mediatek.internal.telephony.IMtkTelephonyEx",
                "com.mediatek.internal.telephony.IMtkTelephonyEx$Stub",
                "com.mediatek.internal.telephony.MtkTelephonyManagerEx",
                "com.mediatek.telephony.MtkTelephonyManagerEx"
        };
        for (String name : names) {
            appendClassScan(out, name);
            if (out.length() > 22000) {
                out.append("\nOutput truncated.\n");
                break;
            }
        }

        out.append("\nThe setSimPower(slot=1, ...) method is deliberately not called: ");
        out.append("the current phone count is one, so the active MTK command-interface array may not contain slot 1.\n");
        return out.toString();
    }

    private String readMtkSlotState(IBinder binder, int slot) {
        StringBuilder out = new StringBuilder();
        out.append("slot=").append(slot);
        out.append(", getSimOnOffState=").append(transactMtkInt(binder, 11, slot));
        out.append(", getSimOnOffExecutingState=").append(transactMtkInt(binder, 12, slot));
        out.append(", isRadioOffBySimManagement=").append(transactMtkBoolean(binder, 21, slot));
        return out.toString();
    }

    private String transactMtkInt(IBinder binder, int transaction, int slot) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken("com.mediatek.internal.telephony.IMtkTelephonyEx");
            data.writeInt(slot);
            boolean handled = binder.transact(transaction, data, reply, 0);
            if (!handled) return "<not handled>";
            reply.readException();
            return String.valueOf(reply.readInt());
        } catch (Throwable t) {
            return "<error: " + rootCause(t) + ">";
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private String transactMtkBoolean(IBinder binder, int transaction, int slot) {
        String value = transactMtkInt(binder, transaction, slot);
        if ("0".equals(value)) return "false";
        if ("1".equals(value)) return "true";
        return value;
    }

    private IBinder getServiceBinder(String name) {
        try {
            Class<?> manager = Class.forName("android.os.ServiceManager");
            Method getService = manager.getDeclaredMethod("getService", String.class);
            getService.setAccessible(true);
            Object value = getService.invoke(null, name);
            return value instanceof IBinder ? (IBinder) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public String probeRadioConfig() {
        StringBuilder out = new StringBuilder();
        out.append("DSDS Restore 1.6 — Radio Config HAL probe (READ-ONLY)\n\n");
        out.append("This probe does not call setModemsConfig or register/replace response callbacks.\n\n");
        out.append("Android API: ").append(Build.VERSION.SDK_INT).append("\n");
        out.append("Shizuku UID: ").append(Process.myUid()).append("\n");
        out.append("persist.radio.multisim.config = ")
                .append(property("persist.radio.multisim.config")).append("\n");
        out.append("ro.telephony.sim_slots.count = ")
                .append(property("ro.telephony.sim_slots.count")).append("\n");
        out.append("ro.telephony.max_active_modems = ")
                .append(property("ro.telephony.max_active_modems")).append("\n");
        out.append("telephony.active_modems.max_count = ")
                .append(property("telephony.active_modems.max_count")).append("\n\n");

        out.append("Radio Config HIDL service lookup:\n");
        boolean found = false;
        String[] hidlVersions = {
                "android.hardware.radio.config.V1_1.IRadioConfig",
                "android.hardware.radio.config.V1_0.IRadioConfig"
        };
        for (String className : hidlVersions) {
            out.append("\n=== ").append(className).append(" ===\n");
            try {
                Class<?> iface = Class.forName(className);
                Method getService = iface.getDeclaredMethod("getService");
                getService.setAccessible(true);
                Object service = getService.invoke(null);
                if (service == null) {
                    out.append("getService(): returned null\n");
                    continue;
                }
                found = true;
                out.append("getService(): PRESENT\n");
                try {
                    Class<?> base = Class.forName("android.hidl.base.V1_0.IBase");
                    Method chainMethod = base.getMethod("interfaceChain");
                    Object chain = chainMethod.invoke(service);
                    out.append("interfaceChain: ").append(chain).append("\n");
                } catch (Throwable t) {
                    out.append("interfaceChain error: ").append(rootCause(t)).append("\n");
                }
                for (Method method : iface.getMethods()) {
                    if ("setModemsConfig".equals(method.getName())
                            || "getModemsConfig".equals(method.getName())
                            || "getPhoneCapability".equals(method.getName())) {
                        out.append("method: ").append(formatMethod(method)).append("\n");
                    }
                }
                out.append("No HIDL method was invoked.\n");
            } catch (ClassNotFoundException e) {
                out.append("Java HIDL interface class not found in this build.\n");
            } catch (Throwable t) {
                out.append("Lookup failed: ").append(rootCause(t)).append("\n");
            }
        }

        out.append("\nRadio Config service available: ").append(found).append("\n");
        out.append("Next step depends on this result. Direct setModemsConfig would be a modem-changing operation and needs a response strategy; this build intentionally does not send it.\n");
        return out.toString();
    }

    private void appendClassScan(StringBuilder out, String className) {
        out.append("\n=== ").append(className).append(" ===\n");
        try {
            Class<?> c = Class.forName(className);
            out.append("CLASS FOUND: ").append(c.getName()).append("\n");
            out.append("Superclass: ").append(c.getSuperclass() == null ? "<none>" : c.getSuperclass().getName()).append("\n");

            Method[] methods = c.getDeclaredMethods();
            List<Method> selected = new ArrayList<>();
            for (Method m : methods) {
                String n = m.getName().toLowerCase(Locale.ROOT);
                if (n.contains("sim") || n.contains("slot") || n.contains("multi")
                        || n.contains("phone") || n.contains("radio") || n.contains("modem")
                        || n.contains("switch") || n.contains("capab") || n.contains("power")) {
                    selected.add(m);
                }
            }
            Collections.sort(selected, Comparator.comparing(Method::getName));
            out.append("Declared methods: ").append(methods.length)
                    .append("; SIM/radio-related methods: ").append(selected.size()).append("\n");
            for (Method m : selected) out.append("  ").append(formatMethod(m)).append("\n");

            if (className.endsWith("$Stub")) {
                Field[] fields = c.getDeclaredFields();
                List<Field> tx = new ArrayList<>();
                for (Field f : fields) if (f.getName().startsWith("TRANSACTION_")) tx.add(f);
                Collections.sort(tx, Comparator.comparing(Field::getName));
                out.append("Binder transaction constants: ").append(tx.size()).append("\n");
                for (Field f : tx) {
                    try {
                        f.setAccessible(true);
                        out.append("  ").append(f.getName()).append(" = ").append(f.get(null)).append("\n");
                    } catch (Throwable t) {
                        out.append("  ").append(f.getName()).append(" = <blocked: ")
                                .append(t.getClass().getSimpleName()).append(">\n");
                    }
                }
            }
        } catch (ClassNotFoundException e) {
            out.append("CLASS NOT FOUND\n");
        } catch (Throwable t) {
            out.append("CLASS SCAN ERROR: ").append(rootCause(t)).append("\n");
        }
    }

    private String formatMethod(Method m) {
        StringBuilder b = new StringBuilder();
        if (Modifier.isStatic(m.getModifiers())) b.append("static ");
        b.append(m.getReturnType().getSimpleName()).append(" ").append(m.getName()).append("(");
        Class<?>[] params = m.getParameterTypes();
        for (int i = 0; i < params.length; i++) {
            if (i > 0) b.append(", ");
            b.append(params[i].getSimpleName());
        }
        return b.append(")").toString();
    }

    private String enableHiddenApiReflection() {
        try {
            Class<?> vm = Class.forName("dalvik.system.VMRuntime");
            Method getRuntime = vm.getDeclaredMethod("getRuntime");
            getRuntime.setAccessible(true);
            Object runtime = getRuntime.invoke(null);
            Method exemptions = vm.getDeclaredMethod("setHiddenApiExemptions", String[].class);
            exemptions.setAccessible(true);
            exemptions.invoke(runtime, (Object) new String[] {"L"});
            return "enabled for diagnostic reflection";
        } catch (Throwable t) {
            return "not enabled: " + rootCause(t);
        }
    }

    private static String rootCause(Throwable t) {
        Throwable x = t;
        while (x.getCause() != null && x.getCause() != x) x = x.getCause();
        return x.getClass().getName() + ": " + x.getMessage();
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

    @Override
    public void destroy() {
        System.exit(0);
    }
}
