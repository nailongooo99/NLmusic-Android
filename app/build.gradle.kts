import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.type.ArtifactTypeDefinition

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
// Fixed deployment endpoint; the existing analytics preference still controls reporting.
val sourceCommit = providers.environmentVariable("GITHUB_SHA").orNull.orEmpty().takeIf { it.matches(Regex("[a-fA-F0-9]{7,64}")) } ?: "local-unidentified"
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
        versionCode = 7370
        versionName = "7.3.7"
        buildConfigField("String", "ANALYTICS_ENDPOINT", analyticsEndpointLiteral)
        buildConfigField("String", "SOURCE_COMMIT", "\"$sourceCommit\"")
        buildConfigField("String", "SODAM_PUBLIC_CLIENT_TOKEN", "\"\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    ndkVersion = "30.0.16248370"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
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
    implementation("androidx.window:window:1.5.1")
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
    implementation("io.github.proify.lyricon:provider:0.1.70")
    implementation("io.github.proify.lyricon.lyric:model:0.1.70")
    implementation("com.github.HChenX:SuperLyricApi:4.0")
    implementation("com.xzakota.hyper.notification:focus-api:1.4")
    implementation("com.google.zxing:core:3.5.3")
    // Latest supplied COUI-Kit core, independent of the legacy COUI package.
    implementation(project(":coui-kit"))
    // Legacy components retained for navigation/search/dialogs and specialized controls
    // until their different APIs and backdrop lifecycles can be migrated safely.
    implementation(libs.coui.ui)
    implementation(libs.coui.preference)
    implementation(libs.coui.icons)
    implementation(libs.coui.blur)
    // Every legacy binary remains on one tested baseline; the 2.3 source port
    // is isolated in com.apple.android.music.coui23, not a second binary release.
    constraints {
        implementation(libs.coui.core)
        implementation(libs.coui.squircle)
    }
    // Android-native tag writer, aligned with CurrentMusicX (LGPL-3.0 option).
    implementation("net.jthink:jaudiotagger:3.0.1")
    // COUI 17 expects the 5.x DynamicScheme ABI. Keep the Compose extensions
    // from the explicit Android artifact; use ONE shared pure JVM color engine.
    // Do not allow the multiplatform metadata or Android engine to re-enter
    // the dependency graph through COUI or MaterialKolor's transitive dependencies.
    implementation("com.materialkolor:material-kolor-android:5.0.1") {
        version { strictly("5.0.1") }
    }
    implementation("com.materialkolor:material-color-utilities-jvm:5.0.1") {
        version { strictly("5.0.1") }
    }
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core-ktx:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    // Instrumentation for real pointer arbitration and the Android back dispatcher.
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// The color engine is platform-independent Kotlin. Route BOTH engine coordinates
// to the same JVM binary for compile and runtime, instead of mixing AAR/JAR
// variants or relying on a constraint on the common metadata module.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("com.materialkolor:material-color-utilities"))
            .using(module("com.materialkolor:material-color-utilities-jvm:5.0.1"))
            .because("COUI 17 requires one consistent 5.x color-engine ABI")
        substitute(module("com.materialkolor:material-color-utilities-android"))
            .using(module("com.materialkolor:material-color-utilities-jvm:5.0.1"))
            .because("Avoid the Android engine AAR; use the pure JVM engine")
        substitute(module("com.materialkolor:material-kolor"))
            .using(module("com.materialkolor:material-kolor-android:5.0.1"))
            .because("Use the explicit Android Compose extensions")
    }
}

// Inspect the actual archives, not just declared Gradle versions. Also inspect
// the class JARs after AGP's AAR-to-classes transform. Missing or duplicate
// definitions are fatal; never mask them with -dontwarn or disable R8.
fun materialKolorClassEntries(file: File): List<String> {
    if (file.isDirectory) {
        return file.walkTopDown().filter { it.isFile }.flatMap { child ->
            when {
                child.extension == "jar" -> materialKolorClassEntries(child).asSequence()
                child.extension == "class" ->
                    sequenceOf(child.relativeTo(file).invariantSeparatorsPath)
                else -> emptySequence()
            }
        }.toList()
    }
    if (file.extension !in setOf("jar", "aar", "zip")) return emptyList()
    return buildList {
        ZipFile(file).use { archive ->
            val entries = archive.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                if (entry.name.endsWith(".class")) {
                    add(entry.name)
                } else if (file.extension == "aar" &&
                    (entry.name == "classes.jar" ||
                        (entry.name.startsWith("libs/") && entry.name.endsWith(".jar")))) {
                    ZipInputStream(archive.getInputStream(entry)).use { nested ->
                        while (true) {
                            val member = nested.nextEntry ?: break
                            if (!member.isDirectory && member.name.endsWith(".class")) add(member.name)
                            nested.closeEntry()
                        }
                    }
                }
            }
        }
    }
}

val materialKolorPreflight = tasks.register("verifyMaterialKolorReleaseClasspath") {
    group = "verification"
    description = "Verify COUI 17 color engine ABI on Release classpaths before R8"
    notCompatibleWithConfigurationCache("Inspects resolved Gradle artifacts at execution time")
    doLast {
        val required = listOf(
            "com/materialkolor/scheme/DynamicScheme.class",
            "com/materialkolor/scheme/DynamicScheme\$Platform.class",
            "com/materialkolor/dynamiccolor/ColorSpec\$SpecVersion.class",
            "com/materialkolor/hct/Hct.class",
            "com/materialkolor/scheme/SchemeContent.class",
            "com/materialkolor/scheme/SchemeExpressive.class",
            "com/materialkolor/scheme/SchemeFidelity.class",
            "com/materialkolor/scheme/SchemeFruitSalad.class",
            "com/materialkolor/scheme/SchemeMonochrome.class",
            "com/materialkolor/scheme/SchemeNeutral.class",
            "com/materialkolor/scheme/SchemeRainbow.class",
            "com/materialkolor/scheme/SchemeTonalSpot.class",
            "com/materialkolor/scheme/SchemeVibrant.class",
        )
        val expectedModules = setOf(
            "material-kolor-android",
            "material-color-utilities-jvm",
        )
        for (configurationName in listOf("releaseCompileClasspath", "releaseRuntimeClasspath")) {
            val configuration = configurations.getByName(configurationName)
            val selected = configuration.incoming.resolutionResult.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .filter { it.group == "com.materialkolor" }
            println("[MaterialKolor] $configurationName resolved: " +
                selected.joinToString { "${it.group}:${it.module}:${it.version}" })
            check(selected.map { it.module }.toSet() == expectedModules &&
                selected.all { it.version == "5.0.1" }) {
                "[MaterialKolor] Unexpected resolved modules in $configurationName: $selected"
            }

            for (transformed in listOf(false, true)) {
                val stage = if (transformed) "AGP class JARs" else "original archives"
                val artifacts = configuration.incoming.artifactView {
                    componentFilter { id ->
                        id is ModuleComponentIdentifier && id.group == "com.materialkolor"
                    }
                    if (transformed) {
                        attributes.attribute(
                            ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, "android-classes-jar"
                        )
                    }
                }.artifacts.artifacts
                val owners = mutableMapOf<String, MutableList<String>>()
                for (artifact in artifacts) {
                    val owner = "${artifact.id.componentIdentifier.displayName} [${artifact.file.name}]"
                    println("[MaterialKolor] $configurationName / $stage: $owner")
                    for (entry in materialKolorClassEntries(artifact.file)) {
                        if (entry.startsWith("com/materialkolor/")) {
                            owners.getOrPut(entry) { mutableListOf() }.add(owner)
                        }
                    }
                }
                val missing = required.filter { owners[it].isNullOrEmpty() }
                val duplicates = owners.filterValues { it.size > 1 }
                check(missing.isEmpty() && duplicates.isEmpty()) {
                    "[MaterialKolor] $configurationName / $stage ABI verification failed. " +
                        "Missing: $missing; duplicates: $duplicates"
                }
                required.forEach { println("[MaterialKolor] verified $it -> ${owners.getValue(it).single()}") }
            }
        }
        println("[MaterialKolor] PASS: Release compile/runtime archives and AGP class JARs")
    }
}

// Local Release builds must run the same check, even outside GitHub Actions.
tasks.matching { it.name == "minifyReleaseWithR8" }.configureEach {
    dependsOn(materialKolorPreflight)
}
