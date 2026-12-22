package pt.aguiarvieira.sigil.core.data.zap

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import pt.aguiarvieira.sigil.core.database.ZapEntity
import java.math.BigDecimal

/** Reading NIP-57 zap receipts (kind 9735) and the BOLT-11 invoices in them. */
object ZapReceipts {
    const val KIND = 9735
    private val HEX_KEY = Regex("^[0-9a-f]{64}$")

    /**
     * A receipt's row, or null when it can't be counted: no recipient, no invoice amount, or a zap
     * request that names someone else or another amount. The sender and comment come from the zap
     * request the receipt embeds (`description`); an anonymous zap has no sender. [signer] signed
     * the receipt: it is checked later against the recipient's lightning service.
     */
    fun parse(
        id: String,
        createdAt: Long,
        tags: List<List<String>>,
        signer: String = "",
    ): ZapEntity? {
        fun tag(name: String) = tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)
        val recipient = tag("p")?.takeIf(HEX_KEY::matches)
        val msats = tag("bolt11")?.let(::amountMsats)
        if (recipient == null || msats == null) return null
        val request = tag("description")?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        val requestTags = request?.tags().orEmpty().takeIf { requestMatches(it, recipient, msats) } ?: return null
        val anonymous = requestTags.any { it.firstOrNull() == "anon" }
        val sender =
            (tag("P") ?: request?.string("pubkey"))?.takeIf { HEX_KEY.matches(it) && !anonymous }
        return ZapEntity(
            id = id,
            noteId = tag("e")?.takeIf(HEX_KEY::matches),
            recipient = recipient,
            sender = sender,
            msats = msats,
            comment = request?.string("content").orEmpty(),
            createdAt = createdAt,
            signer = signer,
        )
    }

    /**
     * The amount a BOLT-11 invoice asks for, in millisats: the digits and multiplier after the
     * `lnbc`/`lntb`/`lnbcrt`/`lntbs` prefix. Null when it asks for no set amount or isn't one.
     */
    fun amountMsats(invoice: String): Long? {
        val hrp = invoice.lowercase().removePrefix("lightning:").substringBeforeLast('1', "")
        val match = HRP.matchEntire(hrp) ?: return null
        val amount = match.groupValues[2].toBigDecimalOrNull() ?: return null
        val multiplier = MSATS_PER_UNIT[match.groupValues[3]] ?: return null
        val msats = amount.multiply(multiplier)
        return if (msats.signum() > 0 && msats.stripTrailingZeros().scale() <= 0) msats.toLong() else null
    }

    private val HRP = Regex("""^ln(bcrt|bc|tbs|tb|sb)(\d+)([munp]?)$""")

    /** Millisats in one unit of each multiplier; no multiplier means whole bitcoin. */
    private val MSATS_PER_UNIT =
        mapOf(
            "" to BigDecimal("100000000000"),
            "m" to BigDecimal("100000000"),
            "u" to BigDecimal("100000"),
            "n" to BigDecimal("100"),
            "p" to BigDecimal("0.1"),
        )

    /** The zap request asked to pay this recipient this much, when it says so at all. */
    private fun requestMatches(
        tags: List<List<String>>,
        recipient: String,
        msats: Long,
    ): Boolean {
        fun tag(name: String) = tags.firstOrNull { it.size > 1 && it[0] == name }?.get(1)
        val named = tag("p")
        val asked = tag("amount")?.toLongOrNull()
        return (named == null || named == recipient) && (asked == null || asked == msats)
    }

    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.tags(): List<List<String>> =
        (this["tags"] as? JsonArray).orEmpty().mapNotNull { tag ->
            (tag as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        }
}
