plugins {
    alias(libs.plugins.sigil.android.library)
    alias(libs.plugins.sigil.android.compose)
    alias(libs.plugins.sigil.hilt)
}

android {
    namespace = "pt.aguiarvieira.sigil.core.ui"
}

dependencies {
    api(projects.core.designsystem)
    api(projects.core.data)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
}
