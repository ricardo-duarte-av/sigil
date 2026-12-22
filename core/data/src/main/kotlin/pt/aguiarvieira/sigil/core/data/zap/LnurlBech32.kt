package pt.aguiarvieira.sigil.core.data.zap

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** LUD-06 `lnurl1…` strings: bech32 (checksum checked, no length cap) around an https URL. */
internal object LnurlBech32 {
    private const val CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l"
    private const val CHECKSUM = 6
    private const val BITS_IN = 5
    private const val BITS_OUT = 8
    private const val HRP = "lnurl"

    /** The https URL inside [text], or null when it isn't a valid `lnurl1…`. */
    fun decode(text: String): HttpUrl? {
        val lower = text.trim().lowercase().removePrefix("lightning:")
        if (!lower.startsWith(HRP + "1")) return null
        val values = lower.substring(HRP.length + 1).map { CHARSET.indexOf(it) }
        if (values.size <= CHECKSUM || values.any { it < 0 } || !checksumOk(values)) return null
        val bytes = regroup(values.dropLast(CHECKSUM)) ?: return null
        return String(bytes, Charsets.UTF_8).toHttpUrlOrNull()?.takeIf { it.isHttps }
    }

    private fun checksumOk(values: List<Int>): Boolean {
        val expanded = HRP.map { it.code shr BITS_IN } + 0 + HRP.map { it.code and MASK_5 }
        return polymod(expanded + values) == 1
    }

    @Suppress("MagicNumber") // The BIP-173 generator constants.
    private fun polymod(values: List<Int>): Int {
        val generator = intArrayOf(0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3)
        var check = 1
        for (value in values) {
            val top = check ushr 25
            check = ((check and 0x1ffffff) shl 5) xor value
            for (i in 0 until 5) if ((top ushr i) and 1 == 1) check = check xor generator[i]
        }
        return check
    }

    /** Five-bit groups to bytes; leftover bits must be zero padding. */
    private fun regroup(values: List<Int>): ByteArray? {
        var acc = 0
        var bits = 0
        val out = ArrayList<Byte>(values.size * BITS_IN / BITS_OUT)
        for (value in values) {
            acc = (acc shl BITS_IN) or value
            bits += BITS_IN
            while (bits >= BITS_OUT) {
                bits -= BITS_OUT
                out += ((acc shr bits) and MASK_8).toByte()
            }
        }
        val padding = acc and ((1 shl bits) - 1)
        return if (bits >= BITS_IN || padding != 0) null else out.toByteArray()
    }

    private const val MASK_5 = 31
    private const val MASK_8 = 0xff
}
