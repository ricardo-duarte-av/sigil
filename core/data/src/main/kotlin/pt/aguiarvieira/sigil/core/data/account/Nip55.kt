package pt.aguiarvieira.sigil.core.data.account

import android.content.Context
import android.content.Intent
import android.net.Uri

/** NIP-55: the Android signer app protocol (Amber and friends). */
object Nip55 {
    private val URI: Uri = Uri.parse("nostrsigner:")

    fun isSignerInstalled(context: Context): Boolean =
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, URI), 0).isNotEmpty()

    /**
     * Asks for the account's key, and for permission to do everything Sigil does
     * ([SignerPermissions]) without asking each time. [packageName] targets one signer app (the
     * account's own, when asking again); without it, Android lets the user pick.
     */
    fun getPublicKeyIntent(packageName: String? = null): Intent =
        Intent(Intent.ACTION_VIEW, URI)
            .putExtra("type", "get_public_key")
            .putExtra("permissions", SignerPermissions.nip55)
            .apply { packageName?.let(::setPackage) }

    /** The key (npub or hex, depending on the signer) and the signer's package, from its result. */
    fun parseResult(data: Intent?): Pair<String, String>? {
        val key = data?.getStringExtra("result") ?: return null
        val pkg = data.getStringExtra("package") ?: return null
        return key to pkg
    }
}
