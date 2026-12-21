package pt.aguiarvieira.sigil.feature.onboarding

import android.content.Context
import android.content.Intent
import android.net.Uri

/** NIP-55: the Android signer app protocol (Amber and friends). */
internal object Nip55 {
    private val URI: Uri = Uri.parse("nostrsigner:")

    /** Kinds the app asks permission to sign up front, so the signer can remember the choice. */
    private const val PERMISSIONS =
        """[{"type":"sign_event","kind":0},{"type":"sign_event","kind":1},{"type":"sign_event","kind":3},""" +
            """{"type":"sign_event","kind":6},{"type":"sign_event","kind":7},{"type":"sign_event","kind":10002},""" +
            """{"type":"nip44_encrypt"},{"type":"nip44_decrypt"}]"""

    fun isSignerInstalled(context: Context): Boolean =
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, URI), 0).isNotEmpty()

    fun getPublicKeyIntent(): Intent =
        Intent(Intent.ACTION_VIEW, URI)
            .putExtra("type", "get_public_key")
            .putExtra("permissions", PERMISSIONS)

    /** The key (npub or hex, depending on the signer) and the signer's package, from its result. */
    fun parseResult(data: Intent?): Pair<String, String>? {
        val key = data?.getStringExtra("result") ?: return null
        val pkg = data.getStringExtra("package") ?: return null
        return key to pkg
    }
}
