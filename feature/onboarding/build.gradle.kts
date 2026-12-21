plugins {
    alias(libs.plugins.sigil.android.feature)
}

android {
    namespace = "pt.aguiarvieira.sigil.feature.onboarding"
}

dependencies {
    implementation(projects.core.data)
    implementation(libs.androidx.activity.compose)
}
