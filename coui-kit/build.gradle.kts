// COUI-Kit 17.0.2-alpha2, vendored from the supplied snapshot.
// Keep this module independent from Glasmio's publishing conventions.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.itos.coui"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 31
        aarMetadata {
            minCompileSdk {
                version = release(37) { minorApiLevel = 1 }
            }
            minAgpVersion = "9.1.0"
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        optIn.add("androidx.compose.foundation.style.ExperimentalFoundationStyleApi")
    }
}

dependencies {
    api("androidx.compose.ui:ui:1.13.0")
    api("androidx.compose.animation:animation:1.13.0")
    api("androidx.compose.foundation:foundation:1.13.0")
    // NLmusic uses Glasmio's existing Navigation3 UI provider. The unused
    // COUI-Kit Nav3 adapter is retained under upstream-only/, outside source sets.
    // LocalActivity is used by CouiTopAppBarDefaults independently of Nav3.
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.compose.runtime:runtime:1.13.0")
    implementation("androidx.dynamicanimation:dynamicanimation:1.1.0")
    implementation("androidx.core:core-ktx:1.19.1")
}
