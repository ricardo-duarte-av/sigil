package pt.aguiarvieira.sigil.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

private const val NOTE_ROW =
    """
    SELECT n.id, n.pubkey, n.kind, n.createdAt, n.content, n.tags, n.rootId, n.replyToId,
        COALESCE(NULLIF(p.displayName, ''), p.name) AS authorName, p.picture AS authorPicture,
        n.repostedId, r.pubkey AS rPubkey, r.createdAt AS rCreatedAt, r.content AS rContent, r.tags AS rTags,
        COALESCE(NULLIF(rp.displayName, ''), rp.name) AS rAuthorName, rp.picture AS rAuthorPicture
    FROM notes n
    LEFT JOIN profiles p ON p.pubkey = n.pubkey
    LEFT JOIN notes r ON r.id = n.repostedId
    LEFT JOIN profiles rp ON rp.pubkey = r.pubkey
    """

@Dao
interface NostrDao {
    /** Events are immutable: a note already stored is never rewritten. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNotes(notes: List<NoteEntity>)

    @Query(
        """
        INSERT INTO profiles (pubkey, createdAt, name, displayName, picture, banner, about, nip05, lud16, website)
        VALUES (:pubkey, :createdAt, :name, :displayName, :picture, :banner, :about, :nip05, :lud16, :website)
        ON CONFLICT(pubkey) DO UPDATE SET
            createdAt = excluded.createdAt, name = excluded.name, displayName = excluded.displayName,
            picture = excluded.picture, banner = excluded.banner, about = excluded.about,
            nip05 = excluded.nip05, lud16 = excluded.lud16, website = excluded.website
        WHERE excluded.createdAt > profiles.createdAt
        """,
    )
    suspend fun upsertProfileIfNewer(
        pubkey: String,
        createdAt: Long,
        name: String?,
        displayName: String?,
        picture: String?,
        banner: String?,
        about: String?,
        nip05: String?,
        lud16: String?,
        website: String?,
    )

    @Query(
        """
        INSERT INTO follow_lists (pubkey, createdAt, follows, tags, content)
        VALUES (:pubkey, :createdAt, :follows, :tags, :content)
        ON CONFLICT(pubkey) DO UPDATE SET
            createdAt = excluded.createdAt, follows = excluded.follows, tags = excluded.tags, content = excluded.content
        WHERE excluded.createdAt > follow_lists.createdAt
        """,
    )
    suspend fun upsertFollowListIfNewer(
        pubkey: String,
        createdAt: Long,
        follows: String,
        tags: String,
        content: String,
    )

    @Query(
        """
        INSERT INTO relay_lists (pubkey, createdAt, read, write) VALUES (:pubkey, :createdAt, :read, :write)
        ON CONFLICT(pubkey) DO UPDATE SET createdAt = excluded.createdAt, read = excluded.read, write = excluded.write
        WHERE excluded.createdAt > relay_lists.createdAt
        """,
    )
    suspend fun upsertRelayListIfNewer(
        pubkey: String,
        createdAt: Long,
        read: String,
        write: String,
    )

    /** Keeps [article] unless a newer version of the same address is already stored. */
    @Query(
        """
        INSERT INTO articles (address, id, pubkey, d, createdAt, publishedAt, title, summary, image, content, hashtags)
        VALUES (:address, :id, :pubkey, :d, :createdAt, :publishedAt, :title, :summary, :image, :content, :hashtags)
        ON CONFLICT(address) DO UPDATE SET id = excluded.id, createdAt = excluded.createdAt,
        publishedAt = excluded.publishedAt, title = excluded.title, summary = excluded.summary,
        image = excluded.image, content = excluded.content, hashtags = excluded.hashtags
        WHERE excluded.createdAt > articles.createdAt
        """,
    )
    suspend fun upsertArticleIfNewer(
        address: String,
        id: String,
        pubkey: String,
        d: String,
        createdAt: Long,
        publishedAt: Long,
        title: String?,
        summary: String?,
        image: String?,
        content: String,
        hashtags: String,
    )

    /** Keeps [list] unless a newer version of the same address is already stored. */
    @Query(
        """
        INSERT INTO people_lists (address, pubkey, d, createdAt, title, members, tags, content)
        VALUES (:address, :pubkey, :d, :createdAt, :title, :members, :tags, :content)
        ON CONFLICT(address) DO UPDATE SET createdAt = excluded.createdAt, title = excluded.title,
        members = excluded.members, tags = excluded.tags, content = excluded.content
        WHERE excluded.createdAt > people_lists.createdAt
        """,
    )
    suspend fun upsertPeopleListIfNewer(
        address: String,
        pubkey: String,
        d: String,
        createdAt: Long,
        title: String,
        members: String,
        tags: String,
        content: String,
    )

    /** [pubkey]'s people lists, by title. */
    @Query("SELECT * FROM people_lists WHERE pubkey = :pubkey ORDER BY title COLLATE NOCASE")
    fun peopleLists(pubkey: String): Flow<List<PeopleListEntity>>

    @Query("SELECT * FROM people_lists WHERE address = :address")
    suspend fun peopleListNow(address: String): PeopleListEntity?

    /** NIP-09 for an addressable list: drops the version [pubkey] deleted, if not newer than [before]. */
    @Query("DELETE FROM people_lists WHERE address = :address AND pubkey = :pubkey AND createdAt <= :before")
    suspend fun deletePeopleList(
        address: String,
        pubkey: String,
        before: Long,
    )

    /** Recipients with receipts not yet checked against their lightning service. */
    @Query("SELECT DISTINCT recipient FROM zaps WHERE verified = 0 LIMIT :limit")
    fun unverifiedZapRecipients(limit: Int): Flow<List<String>>

    /** [recipient]'s lightning service signs as [signer]: its receipts count, any others go. */
    @Transaction
    suspend fun settleZaps(
        recipient: String,
        signer: String,
    ) {
        markZapsVerified(recipient, signer)
        deleteUnverifiedZaps(recipient)
    }

    @Query("UPDATE zaps SET verified = 1 WHERE recipient = :recipient AND signer = :signer AND verified = 0")
    suspend fun markZapsVerified(
        recipient: String,
        signer: String,
    )

    @Query("DELETE FROM zaps WHERE recipient = :recipient AND verified = 0")
    suspend fun deleteUnverifiedZaps(recipient: String)

    /** Keeps a poll response unless the same person's newer one is stored. */
    @Query(
        """
        INSERT INTO poll_votes (pollId, pubkey, createdAt, options) VALUES (:pollId, :pubkey, :createdAt, :options)
        ON CONFLICT(pollId, pubkey) DO UPDATE SET createdAt = excluded.createdAt, options = excluded.options
        WHERE excluded.createdAt > poll_votes.createdAt
        """,
    )
    suspend fun upsertPollVoteIfNewer(
        pollId: String,
        pubkey: String,
        createdAt: Long,
        options: String,
    )

    /** Votes cast on [pollId] up to [until] (when the poll closed). */
    @Query("SELECT * FROM poll_votes WHERE pollId = :pollId AND createdAt <= :until")
    fun pollVotes(
        pollId: String,
        until: Long,
    ): Flow<List<PollVoteEntity>>

    /** Articles by [authors], newest first. */
    @Query("SELECT * FROM articles WHERE pubkey IN (:authors) ORDER BY publishedAt DESC LIMIT :limit")
    fun articles(
        authors: List<String>,
        limit: Int,
    ): Flow<List<ArticleEntity>>

    @Query("SELECT * FROM articles WHERE address = :address")
    fun article(address: String): Flow<ArticleEntity?>

    @Query("SELECT * FROM profiles WHERE pubkey = :pubkey")
    fun profile(pubkey: String): Flow<ProfileEntity?>

    @Query("SELECT * FROM profiles WHERE pubkey IN (:pubkeys)")
    fun profiles(pubkeys: List<String>): Flow<List<ProfileEntity>>

    /** Authors of the newest cached notes who have no cached profile yet. */
    @Query(
        """
        SELECT n.pubkey FROM notes n LEFT JOIN profiles p ON p.pubkey = n.pubkey
        WHERE p.pubkey IS NULL
        GROUP BY n.pubkey ORDER BY MAX(n.createdAt) DESC LIMIT :limit
        """,
    )
    suspend fun authorsWithoutProfile(limit: Int): List<String>

    @Query("SELECT pubkey FROM profiles WHERE pubkey IN (:pubkeys)")
    suspend fun knownProfiles(pubkeys: List<String>): List<String>

    @Query(
        """
        INSERT INTO mute_lists (pubkey, createdAt, tags, content) VALUES (:pubkey, :createdAt, :tags, :content)
        ON CONFLICT(pubkey) DO UPDATE SET createdAt = excluded.createdAt, tags = excluded.tags, content = excluded.content
        WHERE excluded.createdAt > mute_lists.createdAt
        """,
    )
    suspend fun upsertMuteListIfNewer(
        pubkey: String,
        createdAt: Long,
        tags: String,
        content: String,
    )

    @Query("SELECT * FROM mute_lists WHERE pubkey = :pubkey")
    fun muteList(pubkey: String): Flow<MuteListEntity?>

    @Query("SELECT * FROM mute_lists WHERE pubkey = :pubkey")
    suspend fun muteListNow(pubkey: String): MuteListEntity?

    @Query(
        """
        INSERT INTO interest_lists (pubkey, createdAt, tags, content) VALUES (:pubkey, :createdAt, :tags, :content)
        ON CONFLICT(pubkey) DO UPDATE SET createdAt = excluded.createdAt, tags = excluded.tags, content = excluded.content
        WHERE excluded.createdAt > interest_lists.createdAt
        """,
    )
    suspend fun upsertInterestListIfNewer(
        pubkey: String,
        createdAt: Long,
        tags: String,
        content: String,
    )

    @Query("SELECT * FROM interest_lists WHERE pubkey = :pubkey")
    fun interestList(pubkey: String): Flow<InterestListEntity?>

    @Query("SELECT * FROM interest_lists WHERE pubkey = :pubkey")
    suspend fun interestListNow(pubkey: String): InterestListEntity?

    @Query(
        """
        INSERT INTO bookmark_lists (pubkey, createdAt, tags, content) VALUES (:pubkey, :createdAt, :tags, :content)
        ON CONFLICT(pubkey) DO UPDATE SET createdAt = excluded.createdAt, tags = excluded.tags, content = excluded.content
        WHERE excluded.createdAt > bookmark_lists.createdAt
        """,
    )
    suspend fun upsertBookmarkListIfNewer(
        pubkey: String,
        createdAt: Long,
        tags: String,
        content: String,
    )

    @Query("SELECT * FROM bookmark_lists WHERE pubkey = :pubkey")
    fun bookmarkList(pubkey: String): Flow<BookmarkListEntity?>

    @Query("SELECT * FROM bookmark_lists WHERE pubkey = :pubkey")
    suspend fun bookmarkListNow(pubkey: String): BookmarkListEntity?

    @Query("SELECT * FROM follow_lists WHERE pubkey = :pubkey")
    fun followList(pubkey: String): Flow<FollowListEntity?>

    @Query("SELECT * FROM follow_lists WHERE pubkey = :pubkey")
    suspend fun followListNow(pubkey: String): FollowListEntity?

    @Query("SELECT * FROM relay_lists WHERE pubkey IN (:pubkeys)")
    suspend fun relayLists(pubkeys: List<String>): List<RelayListEntity>

    @Query("SELECT * FROM relay_lists WHERE pubkey = :pubkey")
    fun relayList(pubkey: String): Flow<RelayListEntity?>

    /** Top-level notes and reposts by [authors], newest first. */
    @Query("$NOTE_ROW WHERE n.pubkey IN (:authors) AND n.replyToId IS NULL ORDER BY n.createdAt DESC LIMIT :limit")
    fun feed(
        authors: List<String>,
        limit: Int,
    ): Flow<List<NoteRow>>

    /** Every top-level note and repost the cache holds, newest first. */
    @Query("$NOTE_ROW WHERE n.replyToId IS NULL ORDER BY n.createdAt DESC LIMIT :limit")
    fun everything(limit: Int): Flow<List<NoteRow>>

    /**
     * Top-level notes carrying a hashtag, newest first. [tTag] is the `["t","<tag>"` fragment of the
     * stored tag JSON, `%`-wrapped and LIKE-escaped with `\`; LIKE ignores ASCII case, as tags vary.
     */
    @Query(
        "$NOTE_ROW WHERE n.kind = 1 AND n.replyToId IS NULL AND n.tags LIKE :tTag ESCAPE '\\' " +
            "ORDER BY n.createdAt DESC LIMIT :limit",
    )
    fun withHashtag(
        tTag: String,
        limit: Int,
    ): Flow<List<NoteRow>>

    /** Everything [pubkey] posted, replies included, newest first. */
    @Query("$NOTE_ROW WHERE n.pubkey = :pubkey ORDER BY n.createdAt DESC LIMIT :limit")
    fun byAuthor(
        pubkey: String,
        limit: Int,
    ): Flow<List<NoteRow>>

    @Query("$NOTE_ROW WHERE n.id = :id")
    fun note(id: String): Flow<NoteRow?>

    @Query("$NOTE_ROW WHERE n.id IN (:ids) ORDER BY n.createdAt DESC")
    fun notesByIds(ids: List<String>): Flow<List<NoteRow>>

    /** Cached profiles whose names or NIP-05 contain [query] (already `%`-wrapped). */
    @Query(
        """
        SELECT * FROM profiles
        WHERE name LIKE :query OR displayName LIKE :query OR nip05 LIKE :query
        ORDER BY (displayName LIKE :query OR name LIKE :query) DESC, createdAt DESC LIMIT :limit
        """,
    )
    fun searchProfiles(
        query: String,
        limit: Int,
    ): Flow<List<ProfileEntity>>

    /** A thread: its root and every note that names it as root or replies to it, oldest first. */
    @Query("$NOTE_ROW WHERE n.id = :rootId OR n.rootId = :rootId OR n.replyToId = :rootId ORDER BY n.createdAt ASC")
    fun thread(rootId: String): Flow<List<NoteRow>>

    @Query("SELECT rootId FROM notes WHERE id = :id")
    suspend fun rootOf(id: String): String?

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun noteEntity(id: String): NoteEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReaction(reaction: ReactionEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertZap(zap: ZapEntity)

    @Query("SELECT EXISTS(SELECT 1 FROM deletions WHERE id = :id)")
    suspend fun isDeleted(id: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDeletions(deletions: List<DeletionEntity>)

    @Query("DELETE FROM notes WHERE id IN (:ids) AND pubkey = :pubkey")
    suspend fun deleteNotes(
        ids: List<String>,
        pubkey: String,
    )

    @Query("DELETE FROM reactions WHERE id IN (:ids) AND pubkey = :pubkey")
    suspend fun deleteReactions(
        ids: List<String>,
        pubkey: String,
    )

    /** Remembers the deletions and drops what they retract, only where [pubkey] wrote it. */
    @Transaction
    suspend fun deleteEvents(
        deletions: List<DeletionEntity>,
        ids: List<String>,
        pubkey: String,
    ) {
        insertDeletions(deletions)
        deleteNotes(ids, pubkey)
        deleteReactions(ids, pubkey)
    }

    /** Sats per zapped note, over every receipt the cache holds. */
    @Query("SELECT noteId, SUM(msats) AS msats FROM zaps WHERE noteId IS NOT NULL AND verified = 1 GROUP BY noteId")
    fun zapTotals(): Flow<List<ZapTotal>>

    /** Notes [sender] has zapped (as far as the receipts seen say). */
    @Query("SELECT DISTINCT noteId FROM zaps WHERE sender = :sender AND noteId IS NOT NULL AND verified = 1")
    fun zappedBy(sender: String): Flow<List<String>>

    /** [pubkey]'s reactions, the newest per note first. */
    @Query("SELECT noteId, content, emojiUrl FROM reactions WHERE pubkey = :pubkey ORDER BY createdAt DESC")
    fun reactionsBy(pubkey: String): Flow<List<ReactionRow>>

    /** [noteId]'s reactions by emoji, most used first (one per person and emoji). */
    @Query(
        """
        SELECT content, MAX(emojiUrl) AS emojiUrl, COUNT(DISTINCT pubkey) AS count FROM reactions
        WHERE noteId = :noteId GROUP BY content ORDER BY count DESC LIMIT :limit
        """,
    )
    fun reactionCounts(
        noteId: String,
        limit: Int,
    ): Flow<List<ReactionCount>>

    /** Notes [pubkey] has reposted. */
    @Query("SELECT DISTINCT repostedId FROM notes WHERE pubkey = :pubkey AND repostedId IS NOT NULL")
    fun repostedBy(pubkey: String): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueue(event: OutboxEntity)

    @Query("SELECT * FROM outbox ORDER BY createdAt ASC")
    suspend fun outbox(): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox")
    fun outboxSize(): Flow<Int>

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun dequeue(id: String)

    @Query("UPDATE outbox SET attempts = attempts + 1 WHERE id = :id")
    suspend fun countAttempt(id: String)

    @Query(
        """
        INSERT INTO dm_relay_lists (pubkey, createdAt, relays) VALUES (:pubkey, :createdAt, :relays)
        ON CONFLICT(pubkey) DO UPDATE SET createdAt = excluded.createdAt, relays = excluded.relays
        WHERE excluded.createdAt > dm_relay_lists.createdAt
        """,
    )
    suspend fun upsertDmRelaysIfNewer(
        pubkey: String,
        createdAt: Long,
        relays: String,
    )

    @Query("SELECT * FROM dm_relay_lists WHERE pubkey = :pubkey")
    fun dmRelayList(pubkey: String): Flow<DmRelayListEntity?>

    @Query("SELECT * FROM dm_relay_lists WHERE pubkey IN (:pubkeys)")
    suspend fun dmRelayLists(pubkeys: List<String>): List<DmRelayListEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGiftWrap(wrap: GiftWrapEntity)

    @Query("SELECT * FROM gift_wraps WHERE state = 0 ORDER BY createdAt DESC LIMIT :limit")
    suspend fun pendingGiftWraps(limit: Int): List<GiftWrapEntity>

    @Query("SELECT COUNT(*) FROM gift_wraps WHERE state = 0")
    fun pendingGiftWrapCount(): Flow<Int>

    @Query("UPDATE gift_wraps SET state = :state WHERE id = :id")
    suspend fun setGiftWrapState(
        id: String,
        state: Int,
    )

    @Query("UPDATE gift_wraps SET state = 1, messageId = :messageId WHERE id = :id")
    suspend fun markGiftWrapOpened(
        id: String,
        messageId: String,
    )

    /** Wraps nobody has been told about yet (unreadable ones aren't worth telling). */
    @Query("SELECT * FROM gift_wraps WHERE announced = 0 AND state != 2")
    suspend fun unannouncedGiftWraps(): List<GiftWrapEntity>

    @Query("UPDATE gift_wraps SET announced = 1 WHERE id IN (:ids)")
    suspend fun markGiftWrapsAnnounced(ids: List<String>)

    @Query("UPDATE gift_wraps SET announced = 1 WHERE announced = 0")
    suspend fun markAllGiftWrapsAnnounced()

    @Query("SELECT * FROM messages WHERE id IN (:ids)")
    suspend fun messagesByIds(ids: List<String>): List<MessageEntity>

    @Query("SELECT MAX(createdAt) FROM gift_wraps")
    suspend fun newestGiftWrap(): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessage(message: MessageEntity)

    /** Each conversation's newest message (SQLite takes the other columns from the MAX row). */
    @Query(
        """
        SELECT room, sender, CASE WHEN kind = 15 THEN '📎' ELSE content END AS content, MAX(createdAt) AS createdAt,
        SUM(seen = 0) AS unread FROM messages
        GROUP BY room
        ORDER BY createdAt DESC
        """,
    )
    fun rooms(): Flow<List<RoomRow>>

    @Query("UPDATE messages SET seen = 1 WHERE room = :room AND seen = 0")
    suspend fun markRoomSeen(room: String)

    /** Messages nobody has looked at yet, for the Messages badge. */
    @Query("SELECT COUNT(*) FROM messages WHERE seen = 0")
    fun unseenMessageCount(): Flow<Int>

    @Query("SELECT * FROM messages WHERE room = :room ORDER BY createdAt DESC LIMIT :limit")
    fun messages(
        room: String,
        limit: Int,
    ): Flow<List<MessageEntity>>

    /** Messages from others newer than [since], newest first (for system notifications). */
    @Query("SELECT * FROM messages WHERE sender != :me AND createdAt > :since ORDER BY createdAt DESC LIMIT :limit")
    suspend fun messagesFromOthers(
        me: String,
        since: Long,
        limit: Int,
    ): List<MessageEntity>

    @Query("SELECT COUNT(*) FROM gift_wraps WHERE state = 0")
    suspend fun pendingGiftWrapTotal(): Int

    /** Decrypted messages and their wraps belong to one account: they go when it signs out. */
    @Query("DELETE FROM messages")
    suspend fun clearOpenedMessages()

    @Query("DELETE FROM message_reactions")
    suspend fun clearMessageReactions()

    /** Decrypted messages and the reactions to them, as on sign-out or an account switch. */
    @Transaction
    suspend fun clearMessages() {
        clearOpenedMessages()
        clearMessageReactions()
    }

    @Query(
        """
        INSERT INTO message_reactions (messageId, sender, content, createdAt) VALUES (:messageId, :sender, :content, :createdAt)
        ON CONFLICT(messageId, sender) DO UPDATE SET content = excluded.content, createdAt = excluded.createdAt
        WHERE excluded.createdAt > message_reactions.createdAt
        """,
    )
    suspend fun upsertMessageReactionIfNewer(
        messageId: String,
        sender: String,
        content: String,
        createdAt: Long,
    )

    /** Reactions to the messages of [room]. */
    @Query(
        "SELECT r.* FROM message_reactions r JOIN messages m ON m.id = r.messageId WHERE m.room = :room",
    )
    fun messageReactions(room: String): Flow<List<MessageReactionEntity>>

    @Query("DELETE FROM gift_wraps")
    suspend fun clearGiftWraps()

    /**
     * The account's notifications, newest first: notes and reposts that tag it ([pTag] is the
     * `["p","<hex>"` fragment of the stored tag JSON) and reactions to its notes. Its own are left out.
     */
    @Query(
        """
        SELECT x.*, COALESCE(NULLIF(p.displayName, ''), p.name) AS actorName, p.picture AS actorPicture,
            t.content AS noteContent
        FROM (
            SELECT id, kind, pubkey AS actor, createdAt,
                CASE WHEN kind = 1 THEN id ELSE repostedId END AS noteId, content, 0 AS msats, 0 AS anonymous
            FROM notes
            WHERE kind IN (1, 6, 16) AND pubkey != :me AND tags LIKE :pTag
            UNION ALL
            SELECT id, 7 AS kind, pubkey AS actor, createdAt, noteId, content, 0 AS msats, 0 AS anonymous
            FROM reactions WHERE noteAuthor = :me AND pubkey != :me
            UNION ALL
            SELECT id, 9735 AS kind, COALESCE(sender, signer) AS actor, createdAt, noteId, comment AS content, msats,
                sender IS NULL AS anonymous
            FROM zaps WHERE recipient = :me AND verified = 1 AND (sender IS NULL OR sender != :me)
        ) x
        LEFT JOIN profiles p ON p.pubkey = x.actor
        LEFT JOIN notes t ON t.id = x.noteId
        ORDER BY x.createdAt DESC
        LIMIT :limit
        """,
    )
    fun notifications(
        me: String,
        pTag: String,
        limit: Int,
    ): Flow<List<NotificationRow>>

    @Query(
        """
        SELECT COUNT(*) FROM (
            SELECT id FROM notes WHERE kind IN (1, 6, 16) AND pubkey != :me AND tags LIKE :pTag AND createdAt > :since
            UNION ALL
            SELECT id FROM reactions WHERE noteAuthor = :me AND pubkey != :me AND createdAt > :since
            UNION ALL
            SELECT id FROM zaps WHERE recipient = :me AND verified = 1 AND (sender IS NULL OR sender != :me) AND createdAt > :since
        )
        """,
    )
    fun notificationsSince(
        me: String,
        pTag: String,
        since: Long,
    ): Flow<Int>

    @Query("SELECT id FROM notes WHERE id IN (:ids)")
    suspend fun knownNotes(ids: List<String>): List<String>

    @Query("SELECT noteId FROM reactions WHERE noteAuthor = :me ORDER BY createdAt DESC LIMIT :limit")
    suspend fun reactedNoteIds(
        me: String,
        limit: Int,
    ): List<String>

    @Query("SELECT MAX(createdAt) FROM notes WHERE pubkey IN (:authors)")
    suspend fun newestBy(authors: List<String>): Long?
}
