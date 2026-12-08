# Keep the libraries' consumer rules from their modules.
# No JavaScript is dynamically executed by this application.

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
