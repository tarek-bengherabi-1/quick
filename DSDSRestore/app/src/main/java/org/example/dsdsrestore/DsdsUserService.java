package org.example.dsdsrestore;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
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

/** Read-only diagnostics running under Shizuku's shell UID (normally 2000). */
public final class DsdsUserService extends IDsdsService.Stub {
    private final Context context;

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

            out.append("DSDS Restore 1.5 — Android inspection\n\n");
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

            out.append("\nImportant: the standard switchMultiSimConfig(2) path was rejected by this firmware's ");
            out.append("UiccController slot-count check. This build does not repeat that request.\n");
        } catch (Throwable t) {
            out.append("Inspection failed: ").append(t.getClass().getName())
                    .append(": ").append(t.getMessage()).append("\n");
        }
        return out.toString();
    }

    @Override
    public String scanMtkApi() {
        StringBuilder out = new StringBuilder();
        out.append("DSDS Restore 1.5 — MediaTek API scan (READ-ONLY)\n\n");
        out.append("No methods are invoked by this scan.\n\n");

        try {
            out.append("Hidden-API reflection: ").append(enableHiddenApiReflection()).append("\n\n");
        } catch (Throwable t) {
            out.append("Hidden-API setup warning: ").append(t).append("\n\n");
        }

        try {
            Class<?> manager = Class.forName("android.os.ServiceManager");
            Method getService = manager.getDeclaredMethod("getService", String.class);
            getService.setAccessible(true);
            Object value = getService.invoke(null, "phoneEx");
            if (value instanceof IBinder) {
                IBinder binder = (IBinder) value;
                out.append("phoneEx Binder: PRESENT\n");
                try {
                    out.append("Binder descriptor: ").append(binder.getInterfaceDescriptor()).append("\n");
                } catch (Throwable t) {
                    out.append("Binder descriptor error: ").append(t).append("\n");
                }
                try {
                    out.append("Binder alive: ").append(binder.isBinderAlive()).append("\n");
                } catch (Throwable t) {
                    out.append("Binder liveness error: ").append(t).append("\n");
                }
            } else {
                out.append("phoneEx Binder: NOT FOUND (ServiceManager returned ")
                        .append(value == null ? "null" : value.getClass().getName()).append(")\n");
            }
        } catch (Throwable t) {
            out.append("phoneEx Binder lookup failed: ").append(rootCause(t)).append("\n");
        }

        String[] names = new String[] {
                "com.mediatek.internal.telephony.IMtkTelephonyEx",
                "com.mediatek.internal.telephony.IMtkTelephonyEx$Stub",
                "com.mediatek.internal.telephony.MtkTelephonyManagerEx",
                "com.mediatek.telephony.MtkTelephonyManagerEx",
                "com.mediatek.internal.telephony.ITelephonyEx",
                "com.mediatek.internal.telephony.MtkPhoneEx"
        };

        for (String name : names) {
            appendClassScan(out, name);
            if (out.length() > 26000) {
                out.append("\nOutput truncated to keep the report readable.\n");
                break;
            }
        }

        out.append("\nInterpretation: send this complete report back. The next build can call only a confirmed method ");
        out.append("with a known signature; this build deliberately makes no telephony changes.\n");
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
            for (Method m : selected) {
                out.append("  ").append(formatMethod(m)).append("\n");
            }

            if (className.endsWith("$Stub")) {
                Field[] fields = c.getDeclaredFields();
                List<Field> tx = new ArrayList<>();
                for (Field f : fields) {
                    if (f.getName().startsWith("TRANSACTION_")) tx.add(f);
                }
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
        b.append(")");
        return b.toString();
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
