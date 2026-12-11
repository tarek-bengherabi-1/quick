# Why this route is being tested

Android API 29 documents TelephonyManager.switchMultiSimConfig(int) for switching between single-SIM and multi-SIM modem configurations. It requires MODIFY_PHONE_STATE (or carrier privileges for the allowed direction) and FEATURE_TELEPHONY_SUBSCRIPTION.

The API delegates to the telephony service and modem configuration layer. Whether Xiaomi's Android 10 MediaTek framework and modem implement the path in a way that repairs this particular missing-DSDS state is unknown; this is an experiment, not a confirmed fix.

Shizuku does not grant root. The UserService simply runs with the ADB shell identity when Shizuku was started through ADB. This app verifies the actual UID and permissions at runtime and refuses to make the request otherwise.

Sources:
- Android API: https://developer.android.com/reference/android/telephony/TelephonyManager#switchMultiSimConfig(int)
- Shizuku API: https://github.com/RikkaApps/Shizuku-API
- Shizuku API 13 UserService Context-constructor example: https://github.com/RikkaApps/Shizuku-API/blob/master/demo/src/main/java/rikka/shizuku/demo/service/UserService.java

Important: the app must first be inspected on the actual Redmi Note 8 Pro. The app cannot prove in advance that MTK RIL/vendor integration will accept or implement the standard API.
