package org.example.dsdsrestore;

import android.app.Activity;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.IBinder;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import rikka.shizuku.Shizuku;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int SHIZUKU_REQUEST = 42;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private TextView status;
    private Button inspectButton;
    private Button scanButton;
    private Button radioConfigButton;
    private IDsdsService remote;

    private final Shizuku.OnRequestPermissionResultListener permissionListener = (requestCode, grantResult) -> {
        if (requestCode == SHIZUKU_REQUEST) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) bindService();
            else show("Shizuku permission was denied. Grant it in Shizuku and try again.");
        }
    };

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            remote = IDsdsService.Stub.asInterface(service);
            runOnUiThread(() -> {
                inspectButton.setEnabled(true);
                scanButton.setEnabled(true);
                radioConfigButton.setEnabled(true);
                show("Connected to Shizuku UserService. Version 1.7 checks named radio HAL instances and MediaTek slot state; read-only.");
            });
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            remote = null;
            runOnUiThread(() -> {
                inspectButton.setEnabled(false);
                scanButton.setEnabled(false);
                radioConfigButton.setEnabled(false);
                show("Shizuku UserService disconnected.");
            });
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        Shizuku.addRequestPermissionResultListener(permissionListener);
        refreshShizukuState();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("DSDS Restore — Radio HAL");
        title.setTextSize(23);
        title.setTypeface(null, 1);
        root.addView(title);

        TextView description = new TextView(this);
        description.setText("Version 1.7 checks the named Android Radio and MediaTek RadioEx HAL instances (including slot1/slot2) and reads MediaTek per-slot state. It only looks up services and calls interfaceChain/ping; it does not send radio commands, change SIM power, write properties, reboot, flash firmware, or erase data.");
        description.setTextSize(14);
        description.setPadding(0, dp(10), 0, dp(14));
        root.addView(description);

        Button connectButton = new Button(this);
        connectButton.setText("Connect to Shizuku");
        connectButton.setOnClickListener(v -> connectShizuku());
        root.addView(connectButton);

        inspectButton = new Button(this);
        inspectButton.setText("Inspect Android telephony");
        inspectButton.setEnabled(false);
        inspectButton.setOnClickListener(v -> inspect());
        root.addView(inspectButton);

        scanButton = new Button(this);
        scanButton.setText("Scan MediaTek Binder API");
        scanButton.setEnabled(false);
        scanButton.setOnClickListener(v -> scanMtkApi());
        root.addView(scanButton);

        radioConfigButton = new Button(this);
        radioConfigButton.setText("Probe Radio HAL slots (read-only)");
        radioConfigButton.setEnabled(false);
        radioConfigButton.setOnClickListener(v -> probeRadioConfig());
        root.addView(radioConfigButton);

        ScrollView scroll = new ScrollView(this);
        status = new TextView(this);
        status.setTextSize(12);
        status.setTextIsSelectable(true);
        status.setPadding(0, dp(16), 0, dp(16));
        scroll.addView(status);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 0, 1f);
        root.addView(scroll, lp);

        setContentView(root);
    }

    private void refreshShizukuState() {
        if (!Shizuku.pingBinder()) {
            show("Shizuku is not running. Start it first, then tap Connect to Shizuku.");
        } else {
            show("Shizuku is running. Tap Connect to Shizuku.");
        }
    }

    private void connectShizuku() {
        if (!Shizuku.pingBinder()) {
            show("Shizuku is not running. Start the Shizuku service first.");
            return;
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            Shizuku.requestPermission(SHIZUKU_REQUEST);
            show("Approve the permission request in Shizuku.");
            return;
        }
        bindService();
    }

    private void bindService() {
        try {
            Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                    new ComponentName(getPackageName(), DsdsUserService.class.getName()))
                    .daemon(false)
                    .processNameSuffix("dsds_restore")
                    .tag("dsds_restore_user_service")
                    .version(3);
            Shizuku.bindUserService(args, serviceConnection);
            show("Starting Shizuku UserService…");
        } catch (Throwable t) {
            show("Could not bind Shizuku UserService: " + t);
        }
    }

    private void setButtonsEnabled(boolean enabled) {
        inspectButton.setEnabled(enabled);
        scanButton.setEnabled(enabled);
        radioConfigButton.setEnabled(enabled);
    }

    private void runReport(String heading, ReportCall call) {
        if (remote == null) return;
        setButtonsEnabled(false);
        status.setText(heading);
        worker.execute(() -> {
            try {
                String report = call.run(remote);
                runOnUiThread(() -> {
                    setButtonsEnabled(true);
                    status.setText(report);
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    setButtonsEnabled(true);
                    show("Diagnostic failed: " + t);
                });
            }
        });
    }

    private interface ReportCall {
        String run(IDsdsService service) throws Exception;
    }

    private void inspect() {
        runReport("Inspecting Android telephony…", IDsdsService::inspect);
    }

    private void scanMtkApi() {
        runReport("Scanning MediaTek Binder API…", IDsdsService::scanMtkApi);
    }

    private void probeRadioConfig() {
        runReport("Probing Radio Config HAL…", IDsdsService::probeRadioConfig);
    }

    private void show(String text) {
        if (status != null) status.setText(text);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener);
        if (remote != null && Shizuku.pingBinder()) {
            try {
                Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
                        new ComponentName(getPackageName(), DsdsUserService.class.getName()))
                        .daemon(false)
                        .processNameSuffix("dsds_restore")
                        .tag("dsds_restore_user_service")
                        .version(3);
                Shizuku.unbindUserService(args, serviceConnection, true);
            } catch (Throwable ignored) { }
        }
        worker.shutdown();
        super.onDestroy();
    }
}
