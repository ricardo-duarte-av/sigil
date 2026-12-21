plugins {
    alias(libs.plugins.sigil.android.library)
    alias(libs.plugins.sigil.android.compose)
    alias(libs.plugins.sigil.screenshots)
}

android {
    namespace = "pt.aguiarvieira.sigil.core.designsystem"
}

dependencies {
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.animation)
    api(libs.androidx.compose.material.icons.extended)
    implementation(libs.material.kolor)
    api(libs.coil.compose)
    // Registers Coil's OkHttp network fetcher through the service loader.
    implementation(libs.coil.network.okhttp)
    implementation(projects.core.nostr)
}
