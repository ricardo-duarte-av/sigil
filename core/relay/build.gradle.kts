plugins {
    alias(libs.plugins.sigil.android.library)
}

android {
    namespace = "pt.aguiarvieira.sigil.core.relay"
}

dependencies {
    api(projects.core.nostr)
    api(libs.okhttp)
    api(libs.kotlinx.coroutines.core)

    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.secp256k1.jni.jvm)
}
