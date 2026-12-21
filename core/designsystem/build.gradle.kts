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
    implementation(projects.core.nostr)
}
