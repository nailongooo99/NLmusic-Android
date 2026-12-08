plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
}
android { namespace = "io.github.neoruaa.glasmio.scaffold" }
dependencies {
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)
    testImplementation("junit:junit:4.13.2")
    api(project(":glasmio-ui"))
    api("androidx.navigation3:navigation3-runtime:1.2.2")
    api("androidx.navigationevent:navigationevent-compose:1.2.0")
    api("top.yukonga.miuix.kmp:miuix-navigation3-ui-android:0.9.3")
    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.3")
    implementation("androidx.activity:activity-compose:1.13.0")
}
