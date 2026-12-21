plugins {
    alias(libs.plugins.sigil.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "pt.aguiarvieira.sigil.core.nostr"
}

dependencies {
    // Quartz: event model, NIP-19, crypto and signing. Everything else goes through this module's
    // own types, so the rest of the app never imports com.vitorpamplona.*.
    api(libs.quartz)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)

    // secp256k1's host-JVM native library, so unit tests can generate keys and sign.
    testImplementation(libs.secp256k1.jni.jvm)
}
