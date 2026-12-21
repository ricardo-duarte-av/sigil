plugins {
    alias(libs.plugins.sigil.android.feature)
}

android {
    namespace = "pt.aguiarvieira.sigil.feature.feed"
}

dependencies {
    implementation(projects.core.ui)
}
