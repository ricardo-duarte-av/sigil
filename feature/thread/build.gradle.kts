plugins {
    alias(libs.plugins.sigil.android.feature)
}

android {
    namespace = "pt.aguiarvieira.sigil.feature.thread"
}

dependencies {
    implementation(projects.core.ui)
}
