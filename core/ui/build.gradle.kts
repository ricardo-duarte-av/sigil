plugins {
    alias(libs.plugins.sigil.android.library)
    alias(libs.plugins.sigil.android.compose)
}

android {
    namespace = "pt.aguiarvieira.sigil.core.ui"
}

dependencies {
    api(projects.core.designsystem)
    api(projects.core.data)
}
