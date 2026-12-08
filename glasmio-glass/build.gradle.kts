plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}
android { namespace = "io.github.neoruaa.glasmio.glass" }
dependencies {
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)
    testImplementation("junit:junit:4.13.2")
    api(project(":glasmio-core"))
    api(project(":glasmio-icons"))
    api("io.github.kyant0:shapes:1.2.1")
}

android {
    ndkVersion = "30.0.16248370"
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    defaultConfig { consumerProguardFiles("consumer-rules.pro") }
}
