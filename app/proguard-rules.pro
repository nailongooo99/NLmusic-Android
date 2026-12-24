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

# Keep emergency path and diagnostic boundaries intact; R8 Full remains enabled for the rest.
-keep class com.apple.android.music.NLmusicApplication { *; }
-keep class com.apple.android.music.EmergencyCrashCollector { *; }
-keep class com.apple.android.music.RecoveryActivity { *; }
-keep class com.apple.android.music.RuntimeLog { *; }
-keep class com.apple.android.music.RuntimeLog$* { *; }
-keep class com.apple.android.music.RuntimeLogBuffer { *; }
-keep class com.apple.android.music.RuntimeLogText { *; }
-keep class com.apple.android.music.CrashReportStore { *; }
-keep class com.apple.android.music.CrashReportStore$* { *; }
-keep class com.apple.android.music.CrashReportRedaction { *; }
-keepnames class com.apple.android.music.MainActivity

# Reference recognition JavaScript callback
-keep class com.apple.android.music.NeteaseFingerprinter$Bridge { *; }

# Vendor native ABI and direct buffer callbacks from CurrentMusicX.
-keep class com.kugou.common.player.kugouplayer.** { *; }
-keep class com.netease.cloudmusic.media.audiofx.effects.** { *; }
-keep class com.netease.cloudmusic.core.mnn.** { *; }
-keep class io.github.currencortex.music.core.media.KugouPcmBridge { *; }
-keep class io.github.currencortex.music.core.media.NeteasePcmBridge { *; }

# Lyrics receiver SDK binder contracts (R8 Full remains enabled).
-keep class com.hchen.superlyricapi.** { *; }
-keep class io.github.proify.lyricon.** { *; }

# Build61: SuperLyricApi 4.0 BinderHub probes the runtime-only Android
# framework ServiceManager, which is not part of the public SDK android.jar.
# Ignore only this known missing class; keep all other R8 diagnostics enabled.
# This does not grant hidden-API access. ExternalLyricPublisher guards
# synchronous SDK calls against Exception and LinkageError on unsupported devices.
-dontwarn android.os.ServiceManager
