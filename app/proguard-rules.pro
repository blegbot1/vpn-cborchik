# ProGuard rules for vpn-cborchik (CyberPortalLite Android)

# Keep application class and entry points
-keep class com.cyberportal.lite.App { *; }
-keep class com.cyberportal.lite.MainActivity { *; }

# Keep VpnService subclasses (system binds them via intent filter)
-keep class com.cyberportal.lite.EngineVpnService { *; }
-keep class com.cyberportal.lite.WarpTunnelService { *; }

# Keep native methods and JNI calls
-keepclasseswithmembers class * {
    native <methods>;
}

# Keep GoBackend and native library entry points
-keep class org.amnezia.awg.** { *; }
-keep class go.** { *; }
-keep class gfvpnclient.** { *; }
-keep class io.github.romanvht.byedpi.core.** { *; }

# Keep model classes used in JSON/Parcelable
-keep class com.cyberportal.lite.ConfigItem { *; }
-keep class com.cyberportal.lite.WarpConfig { *; }
-keep class com.cyberportal.lite.Stats { *; }

# Keep BroadcastReceiver and Service components
-keep class * extends android.app.Service { *; }
-keep class * extends android.content.BroadcastReceiver { *; }

# Preserve annotations
-keep @interface android.annotation.Keep

# Do not obfuscate BuildConfig
-keep class com.cyberportal.lite.BuildConfig { *; }

# Warn suppression for native libs
-dontwarn org.amnezia.awg.**
-dontwarn go.**
-dontwarn gfvpnclient.**
-dontwarn io.github.romanvht.byedpi.core.**
-dontwarn com.cyberportal.lite.**

# Keep names for reflection used by native code
-keepnames class * implements android.os.Parcelable { *; }