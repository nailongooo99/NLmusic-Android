# Keep the libraries' consumer rules from their modules.
# LX bridge is called by name by the bundled WebView JavaScript in Release builds.
-keepclassmembers class com.apple.android.music.UserApiEngine$ScriptSlot$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}

# The isolated SodaM verification WebView uses a single completion-only JS bridge.
-keepclassmembers class com.apple.android.music.PassportVerificationActivity$SdkCompletion {
    @android.webkit.JavascriptInterface <methods>;
}

# Jaudiotagger 3.0.1 ID3 frame bodies are selected by reflection (CurrentMusicX reference).
-keep class org.jaudiotagger.tag.id3.framebody.** {
    public <init>(...);
}
-keepclassmembers class org.jaudiotagger.** {
    public <init>(...);
}
# The Android artwork implementation does not call the desktop image APIs.
-dontwarn java.awt.image.BufferedImage
-dontwarn javax.imageio.ImageIO
-dontwarn javax.imageio.stream.ImageInputStream

# [BUILD-FIX] Optional Markwon image decoders (SVG/GIF) are not bundled; ignore missing classes.
-dontwarn com.caverock.androidsvg.SVG
-dontwarn com.caverock.androidsvg.SVGParseException
-dontwarn pl.droidsonroids.gif.GifDrawable

# Startup-only verifier mitigation. Keep R8 Full for every other class.
# Keep the small Application boundary intact and prevent installer inlining.
-keep class com.apple.android.music.NLmusicApplication { *; }
-keepclassmembers class com.apple.android.music.RuntimeLog {
    *** install(...);
}
-keepclassmembers class com.apple.android.music.CrashReportStore {
    *** install(...);
}
