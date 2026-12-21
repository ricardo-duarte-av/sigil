package pt.aguiarvieira.sigil.core.data.sync

/** NIP-10 threading: which note a reply belongs under, from its `e` tags. */
object Nip10 {
    data class Thread(
        val rootId: String?,
        val replyToId: String?,
    )

    fun tagValues(
        tags: Array<Array<String>>,
        name: String,
    ): List<String> = tags.filter { it.size >= 2 && it[0] == name }.map { it[1] }

    /**
     * Marked tags (`["e", id, relay, "root"|"reply"]`) win. Without markers, the deprecated
     * positional form applies: the first `e` is the root and the last the parent. `mention`
     * tags never thread a note.
     */
    fun thread(tags: Array<Array<String>>): Thread {
        val eTags = tags.filter { it.size >= 2 && it[0] == "e" && EventIngestor.isHexKey(it[1]) }
        val root = eTags.lastOrNull { it.getOrNull(3) == "root" }?.get(1)
        val reply = eTags.lastOrNull { it.getOrNull(3) == "reply" }?.get(1)
        if (root != null || reply != null) return Thread(root ?: reply, reply ?: root)
        val positional = eTags.filter { it.getOrNull(3) != "mention" }.map { it[1] }
        return when (positional.size) {
            0 -> Thread(null, null)
            else -> Thread(positional.first(), positional.last())
        }
    }
}
