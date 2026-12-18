plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}

// COUI-Kit 17.0.2-alpha2 snapshot; private local Android library, never published as Glasmio.
android {
    namespace = "com.itos.coui"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 33
        aarMetadata {
            minCompileSdk { version = release(37) { minorApiLevel = 1 } }
            minAgpVersion = "9.1.0"
        }
    }
    buildToolsVersion = "37.0.0"
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}
kotlin {
    compilerOptions {
        optIn.add("androidx.compose.foundation.style.ExperimentalFoundationStyleApi")
    }
}
dependencies {
    api(platform(libs.androidx.compose.bom))
    api("androidx.compose.ui:ui:1.13.0")
    api("androidx.compose.animation:animation:1.13.0")
    api("androidx.compose.foundation:foundation:1.13.0")
    api("androidx.navigation3:navigation3-ui:1.2.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.compose.runtime:runtime:1.13.0")
    implementation("androidx.dynamicanimation:dynamicanimation:1.1.0")
    implementation("androidx.core:core-ktx:1.19.1")
}
