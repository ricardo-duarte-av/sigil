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
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)

    testImplementation(libs.secp256k1.jni.jvm)
}
