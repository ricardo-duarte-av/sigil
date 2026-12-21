plugins {
    alias(libs.plugins.sigil.android.library)
    alias(libs.plugins.sigil.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "pt.aguiarvieira.sigil.core.data"
}

dependencies {
    api(projects.core.nostr)
    api(projects.core.relay)
    api(projects.core.database)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.secp256k1.jni.jvm)
}
