plugins {
    alias(libs.plugins.sigil.android.feature)
}

android {
    namespace = "pt.aguiarvieira.sigil.feature.notifications"
}

dependencies {
    implementation(projects.core.ui)
}
