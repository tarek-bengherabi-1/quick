package org.example.dsdsrestore;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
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
    private Button enableButton;
    private IDsdsService remote;
    private boolean ready;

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
                show("Connected to Shizuku UserService. Run Inspect first; it does not change anything.");
            });
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            remote = null;
            ready = false;
            runOnUiThread(() -> {
                inspectButton.setEnabled(false);
                enableButton.setEnabled(false);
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
        title.setText("DSDS Restore for begonia");
        title.setTextSize(23);
        title.setTypeface(null, 1);
        root.addView(title);

        TextView description = new TextView(this);
        description.setText("This app inspects Android telephony state and, after explicit confirmation and permission checks, requests Android 10's switchMultiSimConfig(2) API through a Shizuku shell UserService. The API request may be ignored if the modem reports only one supported logical modem. If accepted, the phone may reboot. It does not flash firmware or erase user data.");
        description.setTextSize(14);
        description.setPadding(0, dp(10), 0, dp(14));
        root.addView(description);

        Button connectButton = new Button(this);
        connectButton.setText("Connect to Shizuku");
        connectButton.setOnClickListener(v -> connectShizuku());
        root.addView(connectButton);

        inspectButton = new Button(this);
        inspectButton.setText("Inspect (read-only)");
        inspectButton.setEnabled(false);
        inspectButton.setOnClickListener(v -> inspect());
        root.addView(inspectButton);

        enableButton = new Button(this);
        enableButton.setText("Attempt DSDS request (may reboot)");
        enableButton.setEnabled(false);
        enableButton.setOnClickListener(v -> confirmEnable());
        root.addView(enableButton);

        ScrollView scroll = new ScrollView(this);
        status = new TextView(this);
        status.setTextSize(13);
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
            return;
        }
        show("Shizuku is running. Tap Connect to Shizuku.");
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
                    .version(1);
            Shizuku.bindUserService(args, serviceConnection);
            show("Starting Shizuku UserService…");
        } catch (Throwable t) {
            show("Could not bind Shizuku UserService: " + t);
        }
    }

    private void inspect() {
        if (remote == null) return;
        inspectButton.setEnabled(false);
        worker.execute(() -> {
            try {
                String report = remote.inspect();
                boolean can = remote.canEnableDsds();
                runOnUiThread(() -> {
                    ready = can;
                    enableButton.setEnabled(can);
                    inspectButton.setEnabled(true);
                    status.setText(report + "\nEnable button: " + (can ? "AVAILABLE" : "BLOCKED until all checks pass"));
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    ready = false;
                    enableButton.setEnabled(false);
                    inspectButton.setEnabled(true);
                    show("Inspection call failed: " + t);
                });
            }
        });
    }

    private void confirmEnable() {
        if (!ready || remote == null) {
            show("Run Inspect again first.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Request dual-SIM configuration?")
                .setMessage("This submits the DSDS request to Android. The modem/framework may reject it if its static capability still reports one logical modem. If accepted, the phone may reboot. This is not a factory reset and is not intended to erase personal data. Continue only with both SIMs inserted and adequate battery.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Submit DSDS request", (dialog, which) -> enable())
                .show();
    }

    private void enable() {
        if (remote == null) return;
        enableButton.setEnabled(false);
        inspectButton.setEnabled(false);
        worker.execute(() -> {
            try {
                String result = remote.enableDsds();
                runOnUiThread(() -> {
                    ready = false;
                    inspectButton.setEnabled(true);
                    enableButton.setEnabled(false);
                    show(result);
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    ready = false;
                    inspectButton.setEnabled(true);
                    enableButton.setEnabled(false);
                    show("Request failed: " + t);
                });
            }
        });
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
                        .version(1);
                Shizuku.unbindUserService(args, serviceConnection, true);
            } catch (Throwable ignored) { }
        }
        worker.shutdown();
        super.onDestroy();
    }
}
