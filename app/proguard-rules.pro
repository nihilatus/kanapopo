# R8 / ProGuard rules for KoboDeck BT KB Release builds

# Preserve enum values() / valueOf() used by SharedPreferences storage keys
-keepclassmembers enum com.kobodeck.btkeyboard.hid.BlePowerOnReconnectMode {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-keepclassmembers enum com.kobodeck.btkeyboard.keyboard.KeyboardLayoutType {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve AndroidViewModel constructors used by ViewModelProvider reflection
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}

# Strip verbose debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
