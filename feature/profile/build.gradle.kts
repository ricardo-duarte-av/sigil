plugins {
    alias(libs.plugins.sigil.android.feature)
}

android {
    namespace = "pt.aguiarvieira.sigil.feature.profile"
}

dependencies {
    implementation(projects.core.ui)
    implementation(libs.androidx.activity.compose)
}
