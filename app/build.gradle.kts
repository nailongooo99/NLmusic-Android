import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.UnresolvedDependencyResult
import org.gradle.api.artifacts.type.ArtifactTypeDefinition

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
        versionCode = 8
        versionName = "7.3.5"
        buildConfigField("String", "ANALYTICS_ENDPOINT", analyticsEndpointLiteral)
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
    implementation("com.google.zxing:core:3.5.3")
    // COUI 17 components are composed only when the user selects ColorOS流体.
    // Keep the Android-only artifact version aligned with the uploaded coui-coui17 source (2.3.0).
    implementation("io.github.suqi8.coui.kmp:coui-ui-android:2.3.0")
    implementation("io.github.suqi8.coui.kmp:coui-preference-android:2.3.0")
    implementation("io.github.suqi8.coui.kmp:coui-icons-android:2.3.0")
    implementation("io.github.suqi8.coui.kmp:coui-blur-android:2.3.0")
    // Android-native tag writer, aligned with CurrentMusicX (LGPL-3.0 option).
    implementation("net.jthink:jaudiotagger:3.0.1")
    // MaterialKolor 6.x split the old monolithic material-kolor artifact.
    // NLmusic only uses its Compose color/ HCT extensions, now in core-android.
    // Both COUI 17 and the lyric palette must use ONE shared 6.x JVM color engine.
    implementation("com.materialkolor:material-kolor-core-android:6.1.0") {
        version { strictly("6.1.0") }
    }
    implementation("com.materialkolor:material-color-utilities-jvm:6.1.0") {
        version { strictly("6.1.0") }
    }
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test:core-ktx:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}

// The color engine is platform-independent Kotlin. Route BOTH engine coordinates
// to the same JVM binary for compile and runtime, instead of mixing AAR/JAR
// variants or relying on a constraint on the common metadata module.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("com.materialkolor:material-color-utilities"))
            .using(module("com.materialkolor:material-color-utilities-jvm:6.1.0"))
            .because("COUI 17 requires one consistent 6.x color-engine ABI")
        substitute(module("com.materialkolor:material-color-utilities-android"))
            .using(module("com.materialkolor:material-color-utilities-jvm:6.1.0"))
            .because("Avoid the Android engine AAR; use the pure JVM engine")
        substitute(module("com.materialkolor:material-kolor-core"))
            .using(module("com.materialkolor:material-kolor-core-android:6.1.0"))
            .because("MaterialKolor 6.x Compose extensions are published in the core module")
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
            "com/materialkolor/dynamiccolor/DynamicScheme.class",
            "com/materialkolor/dynamiccolor/DynamicScheme\$Platform.class",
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
            "material-kolor-core-android",
            "material-color-utilities-jvm",
        )
        for (configurationName in listOf("releaseCompileClasspath", "releaseRuntimeClasspath")) {
            val configuration = configurations.getByName(configurationName)
            val graph = configuration.incoming.resolutionResult
            // ResolutionResult.allComponents contains only successfully selected modules.
            // Report actual dependency failures before checking the expected module set.
            val unresolved = graph.allDependencies.filterIsInstance<UnresolvedDependencyResult>()
            check(unresolved.isEmpty()) {
                "[$configurationName] Unresolved dependencies:\n" +
                    unresolved.joinToString("\n") { dependency ->
                        "${dependency.attempted.displayName}: ${dependency.failure.message}"
                    }
            }
            val coui = graph.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .filter { it.group == "io.github.suqi8.coui.kmp" }
            val expectedCoui = setOf("coui-ui-android", "coui-preference-android", "coui-icons-android", "coui-blur-android")
            check(coui.map { it.module }.toSet().containsAll(expectedCoui) &&
                coui.all { it.version == "2.3.0" }) {
                "[COUI] Unexpected resolved modules in $configurationName: $coui"
            }
            println("[COUI] $configurationName resolved: $coui")
            val selected = graph.allComponents
                .mapNotNull { it.id as? ModuleComponentIdentifier }
                .filter { it.group == "com.materialkolor" }
            println("[MaterialKolor] $configurationName resolved: " +
                selected.joinToString { "${it.group}:${it.module}:${it.version}" })
            check(selected.map { it.module }.toSet() == expectedModules &&
                selected.all { it.version == "6.1.0" }) {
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
                // The engine alone cannot satisfy lyric color extension imports.
                // Check the core module actually contains the KTX package on both classpaths.
                val hasColorExtensions = owners.keys.any { it.startsWith("com/materialkolor/ktx/") }
                check(missing.isEmpty() && duplicates.isEmpty() && hasColorExtensions) {
                    "[MaterialKolor] $configurationName / $stage ABI verification failed. " +
                        "Missing: $missing; duplicates: $duplicates; KTX extensions present: $hasColorExtensions"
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
