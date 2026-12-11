# DSDS Restore for Redmi Note 8 Pro (begonia)

A small Android 10+ helper that inspects telephony state and, only after explicit confirmation and successful checks, requests Android's `TelephonyManager.switchMultiSimConfig(2)` API through a Shizuku UserService.

This is not Pixel IMS. Pixel IMS overrides carrier IMS/VoLTE configuration; this project requests the Android modem multi-SIM configuration API.

## Safety checks

The Inspect button is read-only. The request button is enabled only when:
- Shizuku UserService runs as shell UID 2000 or root UID 0.
- READ_PHONE_STATE and MODIFY_PHONE_STATE are granted to that process.
- FEATURE_TELEPHONY_SUBSCRIPTION is present.
- isMultiSimSupported() returns MULTISIM_ALLOWED (0).
- Android reports fewer than two phone instances.

The app does not write system properties, flash firmware, modify modem NV data, clear storage, or factory-reset the device. The modem configuration operation may reboot the phone. Xiaomi's MediaTek implementation may reject or ignore the standard Android API, so a returned method call does not guarantee success.

## Install and use

1. Install the debug APK built by GitHub Actions.
2. Keep Shizuku running and grant DSDS Restore its Shizuku permission.
3. Tap Connect to Shizuku.
4. Tap Inspect (read-only).
5. Share the complete inspection report before using Enable dual-SIM.

Do not press Enable if the inspection report does not match the conditions above or if the phone is low on battery.
