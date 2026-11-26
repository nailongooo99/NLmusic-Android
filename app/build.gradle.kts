plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.apple.android.music"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.apple.android.music"
        minSdk = 33
        targetSdk = 37
        versionCode = 3
        versionName = "3.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro")
        }
    }
}
dependencies {
    // Native CommonMark/GFM renderer for the about-page Markdown document.
    implementation("io.noties.markwon:core:4.6.2")
    implementation("io.noties.markwon:ext-strikethrough:4.6.2")
    implementation("io.noties.markwon:ext-tables:4.6.2")
    implementation("io.noties.markwon:ext-tasklist:4.6.2")
    implementation("io.noties.markwon:linkify:4.6.2")
    implementation("io.noties.markwon:html:4.6.2")
    implementation("io.noties.markwon:image:4.6.2")

    implementation(project(":glasmio-scaffold"))
    implementation(project(":glasmio-preference"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // LX Mobile's TrackPlayer delegates Android audio to ExoPlayer. Media3 supports SAF/HTTPS.
    // Media3 CacheDataSource and SimpleCache live in the datasource module, not datasource-cache.
    implementation("androidx.media3:media3-datasource:1.11.1")
    implementation("androidx.media3:media3-database:1.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    // COUI 17 components are composed only when the user selects ColorOS流体.
    // Keep the Android-only artifact version aligned with the uploaded coui-coui17 source (2.1.0).
    implementation("io.github.suqi8.coui.kmp:coui-ui-android:2.1.0")
    implementation("io.github.suqi8.coui.kmp:coui-preference-android:2.1.0")
    implementation("io.github.suqi8.coui.kmp:coui-icons-android:2.1.0")
    implementation("io.github.suqi8.coui.kmp:coui-blur-android:2.1.0")
    testImplementation("junit:junit:4.13.2")
}
