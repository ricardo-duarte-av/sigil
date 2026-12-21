plugins {
    alias(libs.plugins.sigil.android.feature)
}

android {
    namespace = "pt.aguiarvieira.sigil.feature.relays"
}

dependencies {
    implementation(projects.core.ui)
}
