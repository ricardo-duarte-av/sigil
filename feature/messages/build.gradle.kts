plugins {
    alias(libs.plugins.sigil.android.feature)
}

android {
    namespace = "pt.aguiarvieira.sigil.feature.messages"
}

dependencies {
    implementation(projects.core.ui)
}
