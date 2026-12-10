plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Fixed deployment endpoint; the existing analytics preference still controls reporting.
val analyticsEndpoint = "https://www.nailong.link/nlmusic/nailong-analytics/public/api.php?action=ingest"
val analyticsEndpointLiteral = "\"" + analyticsEndpoint.replace("\\", "\\\\").replace("\"", "\\\"")
    .replace("\n", "\\n").replace("\r", "\\r") + "\""
// 本机沿用 Android Studio 的原 Debug 密钥；CI 必须显式提供原密钥库。
// 签名密码只通过环境变量读取，不写入 Git、Gradle 参数或仓库配置文件。
// Optional public client credential issued for NLmusic distribution.
// A value placed in BuildConfig is extractable from the APK; never use a private server secret.
val sodaPublicClientToken = providers.environmentVariable("NLMUSIC_SODAM_PUBLIC_CLIENT_TOKEN").orNull.orEmpty()
require(sodaPublicClientToken.length <= 2048 &&
    sodaPublicClientToken.all { it.code in 33..126 }) {
    "Invalid NLmusic public client credential format."
}
val sodaPublicClientLiteral = "\"" + sodaPublicClientToken
    .replace("\\", "\\\\").replace("\"", "\\\"") + "\""
val releaseSigningNames = listOf(
    "ANDROID_KEYSTORE_FILE",
    "ANDROID_KEYSTORE_PASSWORD",
    "ANDROID_KEY_ALIAS",
    "ANDROID_KEY_PASSWORD",
)
val releaseSigningValues = releaseSigningNames.associateWith {
    providers.environmentVariable(it).orNull
}
val externalReleaseSigning = releaseSigningValues.values.any { !it.isNullOrBlank() }
val requireExternalReleaseSigning =
    providers.environmentVariable("ANDROID_REQUIRE_RELEASE_SIGNING").orNull == "true"
if (externalReleaseSigning || requireExternalReleaseSigning) {
    val missing = releaseSigningNames.filter { releaseSigningValues[it].isNullOrBlank() }
    require(missing.isEmpty()) { "Missing release signing environment variables: ${missing.joinToString()}" }
}

android {
    namespace = "com.apple.android.music"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }
    defaultConfig {
        applicationId = "com.apple.android.music"
        minSdk = 33
        targetSdk = 37
        versionCode = 7
        versionName = "3.4"
        buildConfigField("String", "ANALYTICS_ENDPOINT", analyticsEndpointLiteral)
        buildConfigField("String", "SODAM_PUBLIC_CLIENT_TOKEN", "\"\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    signingConfigs {
        if (externalReleaseSigning) {
            create("githubRelease") {
                val keyFile = rootProject.file(releaseSigningValues.getValue("ANDROID_KEYSTORE_FILE")!!)
                require(keyFile.isFile) { "Release keystore file does not exist." }
                storeFile = keyFile
                storePassword = releaseSigningValues.getValue("ANDROID_KEYSTORE_PASSWORD")!!
                keyAlias = releaseSigningValues.getValue("ANDROID_KEY_ALIAS")!!
                keyPassword = releaseSigningValues.getValue("ANDROID_KEY_PASSWORD")!!
            }
        }
    }
    buildTypes {
        release {
            buildConfigField("String", "SODAM_PUBLIC_CLIENT_TOKEN", sodaPublicClientLiteral)
            if (externalReleaseSigning) {
                signingConfig = signingConfigs.getByName("githubRelease")
            } else {
                signingConfig = signingConfigs.getByName("debug")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro")
        }
    }
}
// Preserve the existing signing certificate; explicitly include legacy JAR
// signatures for APK inspection tools, alongside modern APK signatures.
// Only Release is affected; Debug keeps its existing signing scheme.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.signingConfig.enableV1Signing.set(true)
        variant.signingConfig.enableV2Signing.set(true)
        variant.signingConfig.enableV3Signing.set(true)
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
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation(platform(libs.androidx.compose.bom))
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // LX Mobile's TrackPlayer delegates Android audio to ExoPlayer. Media3 supports SAF/HTTPS.
    // Media3 CacheDataSource and SimpleCache live in the datasource module, not datasource-cache.
    implementation("androidx.media3:media3-datasource:1.11.1")
    implementation("androidx.media3:media3-database:1.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.zxing:core:3.5.3")
    // COUI 17 components are composed only when the user selects ColorOS流体.
    // Keep the Android-only artifact version aligned with the uploaded coui-coui17 source (2.1.0).
    implementation("io.github.suqi8.coui.kmp:coui-ui-android:2.1.0")
    implementation("io.github.suqi8.coui.kmp:coui-preference-android:2.1.0")
    implementation("io.github.suqi8.coui.kmp:coui-icons-android:2.1.0")
    implementation("io.github.suqi8.coui.kmp:coui-blur-android:2.1.0")
    // Android-native tag writer, aligned with CurrentMusicX (LGPL-3.0 option).
    implementation("net.jthink:jaudiotagger:3.0.1")
    // COUI 17 (2.1.0) was compiled against Material Color Utilities 5.0.0.
    // The myMusic renderers only need the existing HCT and Color extensions.
    // Use the legacy 5.x artifact, and reject incompatible engine upgrades.
    implementation("com.materialkolor:material-kolor:5.0.0") {
        version { strictly("5.0.0") }
    }
    implementation("com.materialkolor:material-color-utilities:5.0.0") {
        version { strictly("5.0.0") }
    }
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core-ktx:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
