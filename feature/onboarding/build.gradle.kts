plugins {
    alias(libs.plugins.sigil.android.feature)
}

android {
    namespace = "pt.aguiarvieira.sigil.feature.onboarding"
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(libs.androidx.activity.compose)
}
