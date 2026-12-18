package lan.fmnode.android.storage

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** Echo conference as reported by the node (subscription state included). */
@Entity(tableName = "echoes")
data class EchoEntity(
    @PrimaryKey val name: String,
    val serverId: Int?,
    val description: String,
    val rulesJson: String,
    val subscribed: Boolean,
    val isLocal: Boolean,
    val lastReadTimestamp: Long,
)

/**
 * Received message. The content lives in [dataJson] (echomail/netmail data,
 * recovered from the JWS payload or decrypted from the JWE); netmail keeps the
 * encrypted [jwe] as delivered by the node.
 *
 * A `message_id` is only unique inside its echo: the same id is reused by
 * different conferences (an import of a real export lost 101 of 907 messages to
 * a message_id-only key), so the key is the echo/message pair.
 */
@Entity(tableName = "messages", primaryKeys = ["echoName", "messageId"])
data class MessageEntity(
    val messageId: String,
    val echoName: String,
    val type: String,
    val senderAddress: String,
    val recipientAddress: String?,
    val timestamp: Long,
    val dataJson: String,
    val jws: String?,
    val jwe: String?,
    val receivedAt: Long,
    val versionsJson: String? = null,
    val folderSlug: String? = null,
    /** When a system notification was shown for this message. */
    val notifiedAt: Long? = null,
    /** When the message was fully visible in the feed (null = unread). */
    val readAt: Long? = null,
)

/** A local blog: stored only in this network profile, never sent to the node. */
@Entity(tableName = "blogs")
data class BlogEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** A local blog post. [timestamp] is milliseconds, matching fm-app. */
@Entity(tableName = "blog_posts", indices = [Index("blogId")])
data class BlogPostEntity(
    @PrimaryKey val id: String,
    val blogId: String,
    val title: String,
    val body: String,
    val attachmentsJson: String,
    val timestamp: Long,
    val updatedAt: Long,
)

/** A user-created netmail folder. Messages point at it by [MessageEntity.folderSlug]. */
@Entity(tableName = "netmail_folders")
data class NetmailFolderEntity(
    @PrimaryKey val slug: String,
    val name: String,
    val createdAt: Long,
)

/** Public key cache of other network participants. */
@Entity(tableName = "pubkey_cache")
data class PubkeyEntity(
    @PrimaryKey val address: String,
    val signPublicKeyB64: String,
    val thumbprint: String,
    val updatedAt: Long,
    /** ML-KEM-768 public key (base64, standard alphabet); null for legacy peers. */
    val kemPublicKeyB64: String? = null,
)

/** Per-echo local notification rule (per network profile DB). */
@Entity(tableName = "notification_rules")
data class NotificationRuleEntity(
    @PrimaryKey val echoName: String,
    val enabled: Boolean = true,
    val anyMessage: Boolean = false,
    val toMe: Boolean = true,
    val myThreads: Boolean = true,
    /** JSON array of {address,name,thumbprint}. */
    val fromUsersJson: String = "[]",
    val updatedAt: Long = 0,
)

/** Queued outgoing message (raw data, signed at send time). */
@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: String,
    val echoName: String?,
    val recipientAddress: String?,
    val dataJson: String,
    val createdAt: Long,
    val attempts: Int,
    val lastError: String?,
)

/** Address -> display name directory built from message metadata. */
@Entity(tableName = "names")
data class NameEntity(
    @PrimaryKey val address: String,
    val name: String,
    val updatedAt: Long,
)

/** Unsent composer draft of one conference. */
@Entity(tableName = "drafts")
data class DraftEntity(
    @PrimaryKey val echoName: String,
    val subject: String,
    val body: String,
    val updatedAt: Long,
)

/** Address book entry for netmail recipients. */
@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val address: String,
    val name: String,
    val updatedAt: Long,
)

/** Per-profile key/value state (sync cursors, protocol settings, ...). */
@Entity(tableName = "meta")
data class MetaEntity(
    @PrimaryKey val key: String,
    val value: String,
)

/** Echo with the sender's cached display name (for message lists). */
data class MessageRow(
    val messageId: String,
    val echoName: String,
    val type: String,
    val senderAddress: String,
    val recipientAddress: String?,
    val timestamp: Long,
    val dataJson: String,
    val jws: String?,
    val jwe: String?,
    val versionsJson: String?,
    val senderName: String?,
    val folderSlug: String?,
    val readAt: Long? = null,
)

/** Unread counter of one echo. */
data class EchoUnread(
    val echoName: String,
    val count: Int,
)

@Dao
interface EchoDao {
    @Query("SELECT * FROM echoes ORDER BY name")
    fun observeAll(): Flow<List<EchoEntity>>

    @Query("SELECT * FROM echoes WHERE subscribed = 1 ORDER BY name")
    fun observeSubscribed(): Flow<List<EchoEntity>>

    @Query("SELECT * FROM echoes ORDER BY name")
    suspend fun getAll(): List<EchoEntity>

    @Query("SELECT * FROM echoes WHERE name = :name")
    suspend fun getByName(name: String): EchoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(echoes: List<EchoEntity>)

    @Query("UPDATE echoes SET subscribed = :subscribed WHERE name = :name")
    suspend fun setSubscribed(name: String, subscribed: Boolean)

    @Query("UPDATE echoes SET lastReadTimestamp = :timestamp WHERE name = :name")
    suspend fun setLastRead(name: String, timestamp: Long)

    @Query("DELETE FROM echoes WHERE name = :name")
    suspend fun delete(name: String)
}

@Dao
interface MessageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(message: MessageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(messages: List<MessageEntity>)

    @Query("SELECT * FROM messages WHERE echoName = :echo ORDER BY timestamp ASC, messageId ASC")
    fun observeEcho(echo: String): Flow<List<MessageEntity>>

    @Query(
        """
        SELECT m.messageId AS messageId, m.echoName AS echoName, m.type AS type,
               m.senderAddress AS senderAddress, m.recipientAddress AS recipientAddress,
               m.timestamp AS timestamp, m.dataJson AS dataJson, m.jws AS jws, m.jwe AS jwe,
               m.versionsJson AS versionsJson, m.folderSlug AS folderSlug, m.readAt AS readAt,
               n.name AS senderName
        FROM messages m
        LEFT JOIN names n ON n.address = m.senderAddress
        WHERE m.echoName = :echo
        ORDER BY m.timestamp ASC, m.messageId ASC
        """,
    )
    fun observeEchoRows(echo: String): Flow<List<MessageRow>>

    @Query(
        """
        SELECT m.messageId AS messageId, m.echoName AS echoName, m.type AS type,
               m.senderAddress AS senderAddress, m.recipientAddress AS recipientAddress,
               m.timestamp AS timestamp, m.dataJson AS dataJson, m.jws AS jws, m.jwe AS jwe,
               m.versionsJson AS versionsJson, m.folderSlug AS folderSlug, m.readAt AS readAt,
               n.name AS senderName
        FROM messages m
        LEFT JOIN names n ON n.address = m.senderAddress
        WHERE LOWER(m.dataJson) LIKE '%' || LOWER(:query) || '%'
           OR LOWER(COALESCE(n.name, '')) LIKE '%' || LOWER(:query) || '%'
           OR LOWER(m.senderAddress) LIKE '%' || LOWER(:query) || '%'
        ORDER BY m.timestamp DESC
        LIMIT 300
        """,
    )
    suspend fun search(query: String): List<MessageRow>

    @Query(
        """
        SELECT m.messageId AS messageId, m.echoName AS echoName, m.type AS type,
               m.senderAddress AS senderAddress, m.recipientAddress AS recipientAddress,
               m.timestamp AS timestamp, m.dataJson AS dataJson, m.jws AS jws, m.jwe AS jwe,
               m.versionsJson AS versionsJson, m.folderSlug AS folderSlug, m.readAt AS readAt,
               n.name AS senderName
        FROM messages m
        LEFT JOIN names n ON n.address = m.senderAddress
        WHERE m.type IN ('vote', 'election', 'excommunicate', 'change_policy',
                         'remove_echo', 'refill', 'merge', 'conflict', 'recover', 'appeal')
        ORDER BY m.timestamp DESC
        LIMIT 300
        """,
    )
    fun observeProtocols(): Flow<List<MessageRow>>

    @Query(
        """
        SELECT m.echoName AS echoName, COUNT(*) AS count
        FROM messages m
        JOIN echoes e ON e.name = m.echoName
        WHERE e.subscribed = 1 AND m.readAt IS NULL AND m.senderAddress != :me
        GROUP BY m.echoName
        """,
    )
    fun observeUnreadSummary(me: String): Flow<List<EchoUnread>>

    @Query("SELECT * FROM messages WHERE echoName = :echo ORDER BY timestamp ASC, messageId ASC")
    suspend fun getEcho(echo: String): List<MessageEntity>

    /**
     * Newest messages of [echo], used when a newly joined client needs the
     * netmail history. Callers usually reverse the list to keep chronological
     * order.
     */
    @Query("SELECT * FROM messages WHERE echoName = :echo ORDER BY timestamp DESC, messageId DESC LIMIT :limit")
    suspend fun getRecent(echo: String, limit: Int): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    suspend fun getById(messageId: String): MessageEntity?

    /**
     * Messages of [echo] older than [before] that still carry their JWS: only
     * signed messages can be relayed to somebody else during a refill.
     */
    @Query(
        """
        SELECT * FROM messages
        WHERE echoName = :echo AND timestamp < :before AND jws IS NOT NULL AND jws != ''
        ORDER BY timestamp ASC, messageId ASC
        """,
    )
    suspend fun getSignedBefore(echo: String, before: Long): List<MessageEntity>

    /** Exact lookup: a message id is only unique inside its echo. */
    @Query("SELECT * FROM messages WHERE echoName = :echo AND messageId = :messageId")
    suspend fun getByEchoAndId(echo: String, messageId: String): MessageEntity?

    @Query("UPDATE messages SET notifiedAt = :at WHERE echoName = :echo AND messageId = :messageId")
    suspend fun markNotified(echo: String, messageId: String, at: Long)

    @Query("UPDATE messages SET senderAddress = :newAddress WHERE senderAddress = :oldAddress")
    suspend fun renameSender(oldAddress: String, newAddress: String)

    @Query("UPDATE messages SET recipientAddress = :newAddress WHERE recipientAddress = :oldAddress")
    suspend fun renameRecipient(oldAddress: String, newAddress: String)

    @Query(
        "SELECT COUNT(*) FROM messages WHERE echoName = :echo AND timestamp > :since " +
            "AND senderAddress != :me",
    )
    fun observeUnread(echo: String, since: Long, me: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM messages WHERE echoName = '__netmail__' AND readAt IS NULL AND senderAddress != :me")
    fun observeUnreadNetmail(me: String): Flow<Int>

    /** Marks fully visible messages of [echoName] as read (own messages excluded). */
    @Query(
        "UPDATE messages SET readAt = :at WHERE echoName = :echoName " +
            "AND messageId IN (:ids) AND readAt IS NULL AND senderAddress != :me",
    )
    suspend fun markRead(echoName: String, ids: List<String>, at: Long, me: String)

    @Query(
        "UPDATE messages SET dataJson = :dataJson, versionsJson = :versionsJson, " +
            "receivedAt = :receivedAt WHERE echoName = :echo AND messageId = :messageId",
    )
    suspend fun updateContent(
        echo: String,
        messageId: String,
        dataJson: String,
        versionsJson: String?,
        receivedAt: Long,
    )

    @Query("SELECT * FROM messages ORDER BY timestamp ASC, messageId ASC")
    suspend fun getAll(): List<MessageEntity>

    @Query("UPDATE messages SET folderSlug = :folderSlug WHERE echoName = :echo AND messageId = :messageId")
    suspend fun setFolder(echo: String, messageId: String, folderSlug: String?)

    /** Removes one row of a given echo (used when a message is deleted upstream). */
    @Query("DELETE FROM messages WHERE echoName = :echo AND messageId = :messageId")
    suspend fun delete(echo: String, messageId: String)

    /** Removes the whole local copy of an echo; the subscription is kept (#388). */
    @Query("DELETE FROM messages WHERE echoName = :echo")
    suspend fun deleteByEcho(echo: String)

    /** Moves locally stored messages when the node renames a conference. */
    @Query("UPDATE messages SET echoName = :newName WHERE echoName = :oldName")
    suspend fun renameEcho(oldName: String, newName: String)

    @Query("DELETE FROM messages WHERE folderSlug = :folderSlug")
    suspend fun deleteByFolder(folderSlug: String)
}

@Dao
interface PubkeyDao {
    @Query("SELECT * FROM pubkey_cache WHERE address = :address")
    suspend fun get(address: String): PubkeyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pubkey: PubkeyEntity)

    @Query("UPDATE OR REPLACE pubkey_cache SET address = :newAddress WHERE address = :oldAddress")
    suspend fun renameAddress(oldAddress: String, newAddress: String)
}

@Dao
interface OutboxDao {
    @Insert
    suspend fun insert(entry: OutboxEntity): Long

    @Query("SELECT * FROM outbox ORDER BY id")
    suspend fun getAll(): List<OutboxEntity>

    @Query("SELECT * FROM outbox ORDER BY id")
    fun observeAll(): Flow<List<OutboxEntity>>

    @Query("DELETE FROM outbox WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE outbox SET attempts = :attempts, lastError = :error WHERE id = :id")
    suspend fun updateAttempt(id: Long, attempts: Int, error: String?)

    /** Rewrites the signed payload after the user address changed (#11). */
    @Query("UPDATE outbox SET dataJson = :data WHERE id = :id")
    suspend fun updateData(id: Long, data: String)

    @Query("UPDATE outbox SET echoName = :newName WHERE echoName = :oldName")
    suspend fun renameEcho(oldName: String, newName: String)

    @Query("UPDATE outbox SET recipientAddress = :newAddress WHERE recipientAddress = :oldAddress")
    suspend fun renameRecipient(oldAddress: String, newAddress: String)
}

@Dao
interface NameDao {
    @Query("SELECT * FROM names WHERE address = :address")
    suspend fun get(address: String): NameEntity?

    @Query("SELECT * FROM names")
    suspend fun getAll(): List<NameEntity>

    @Query("SELECT * FROM names ORDER BY name, address")
    fun observeAll(): Flow<List<NameEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(name: NameEntity)

    @Query("UPDATE OR REPLACE names SET address = :newAddress WHERE address = :oldAddress")
    suspend fun renameAddress(oldAddress: String, newAddress: String)
}

@Dao
interface DraftDao {
    @Query("SELECT * FROM drafts WHERE echoName = :echoName")
    suspend fun get(echoName: String): DraftEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: DraftEntity)

    @Query("DELETE FROM drafts WHERE echoName = :echoName")
    suspend fun delete(echoName: String)

    @Query("UPDATE drafts SET echoName = :newName WHERE echoName = :oldName")
    suspend fun renameEcho(oldName: String, newName: String)
}

@Dao
interface NotificationRuleDao {
    @Query("SELECT * FROM notification_rules")
    suspend fun getAll(): List<NotificationRuleEntity>

    @Query("SELECT * FROM notification_rules ORDER BY echoName")
    fun observeAll(): Flow<List<NotificationRuleEntity>>

    @Query("SELECT * FROM notification_rules WHERE echoName = :echoName")
    suspend fun get(echoName: String): NotificationRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: NotificationRuleEntity)

    @Query("UPDATE notification_rules SET echoName = :newName WHERE echoName = :oldName")
    suspend fun renameEcho(oldName: String, newName: String)
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY name, address")
    fun observeAll(): Flow<List<ContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: ContactEntity)

    @Query("UPDATE OR REPLACE contacts SET address = :newAddress WHERE address = :oldAddress")
    suspend fun renameAddress(oldAddress: String, newAddress: String)

    @Query("DELETE FROM contacts WHERE address = :address")
    suspend fun delete(address: String)
}

@Dao
interface BlogDao {
    @Query("SELECT * FROM blogs ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<BlogEntity>>

    @Query("SELECT * FROM blogs ORDER BY createdAt ASC")
    suspend fun getAll(): List<BlogEntity>

    @Query("SELECT * FROM blogs WHERE id = :id")
    suspend fun getById(id: String): BlogEntity?

    @Query("SELECT * FROM blogs WHERE LOWER(name) = LOWER(:name)")
    suspend fun getByName(name: String): BlogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(blog: BlogEntity)

    @Query("DELETE FROM blogs WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface BlogPostDao {
    @Query("SELECT * FROM blog_posts WHERE blogId = :blogId ORDER BY timestamp DESC, id DESC")
    fun observeByBlog(blogId: String): Flow<List<BlogPostEntity>>

    @Query("SELECT * FROM blog_posts WHERE blogId = :blogId ORDER BY timestamp DESC, id DESC")
    suspend fun getByBlog(blogId: String): List<BlogPostEntity>

    @Query("SELECT * FROM blog_posts ORDER BY timestamp ASC")
    suspend fun getAll(): List<BlogPostEntity>

    @Query("SELECT * FROM blog_posts WHERE id = :id")
    suspend fun getById(id: String): BlogPostEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(post: BlogPostEntity)

    @Query("DELETE FROM blog_posts WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM blog_posts WHERE blogId = :blogId")
    suspend fun deleteByBlog(blogId: String)
}

@Dao
interface NetmailFolderDao {
    @Query("SELECT * FROM netmail_folders ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<NetmailFolderEntity>>

    @Query("SELECT * FROM netmail_folders ORDER BY createdAt ASC")
    suspend fun getAll(): List<NetmailFolderEntity>

    @Query("SELECT * FROM netmail_folders WHERE slug = :slug")
    suspend fun getBySlug(slug: String): NetmailFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: NetmailFolderEntity)

    @Query("DELETE FROM netmail_folders WHERE slug = :slug")
    suspend fun delete(slug: String)
}

@Dao
interface MetaDao {
    @Query("SELECT value FROM meta WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(state: MetaEntity)

    @Query("DELETE FROM meta WHERE `key` = :key")
    suspend fun delete(key: String)
}

@Database(
    entities = [
        EchoEntity::class,
        MessageEntity::class,
        PubkeyEntity::class,
        OutboxEntity::class,
        NameEntity::class,
        MetaEntity::class,
        DraftEntity::class,
        ContactEntity::class,
        BlogEntity::class,
        BlogPostEntity::class,
        NetmailFolderEntity::class,
        NotificationRuleEntity::class,
    ],
    version = 7,
    exportSchema = true,
)
abstract class ProfileDatabase : RoomDatabase() {
    abstract fun echoDao(): EchoDao
    abstract fun messageDao(): MessageDao
    abstract fun pubkeyDao(): PubkeyDao
    abstract fun outboxDao(): OutboxDao
    abstract fun nameDao(): NameDao
    abstract fun metaDao(): MetaDao
    abstract fun draftDao(): DraftDao
    abstract fun contactDao(): ContactDao
    abstract fun blogDao(): BlogDao
    abstract fun blogPostDao(): BlogPostDao
    abstract fun netmailFolderDao(): NetmailFolderDao
    abstract fun notificationRuleDao(): NotificationRuleDao

    companion object {
        /** Adds drafts, contacts and the message edit history (v1 -> v2). */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS drafts (" +
                        "echoName TEXT NOT NULL PRIMARY KEY, subject TEXT NOT NULL, " +
                        "body TEXT NOT NULL, updatedAt INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS contacts (" +
                        "address TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, " +
                        "updatedAt INTEGER NOT NULL)",
                )
                db.execSQL("ALTER TABLE messages ADD COLUMN versionsJson TEXT")
            }
        }

        /** Local blogs and custom netmail folders (#actualization). */
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN folderSlug TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS netmail_folders (" +
                        "slug TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, createdAt INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS blogs (" +
                        "id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, description TEXT NOT NULL, " +
                        "createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS blog_posts (" +
                        "id TEXT NOT NULL PRIMARY KEY, blogId TEXT NOT NULL, title TEXT NOT NULL, " +
                        "body TEXT NOT NULL, attachmentsJson TEXT NOT NULL, timestamp INTEGER NOT NULL, " +
                        "updatedAt INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_blog_posts_blogId ON blog_posts(blogId)")
            }
        }

        /**
         * Messages are keyed by echo + id (v3 -> v4): a `message_id` is only
         * unique inside its conference, and a single-key table silently dropped
         * every colliding message of an import.
         *
         * SQLite cannot change a primary key in place, so the table is rebuilt.
         * Existing rows keep the one id they had; the old key made collisions
         * impossible anyway.
         */
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS messages_new (" +
                        "messageId TEXT NOT NULL, echoName TEXT NOT NULL, type TEXT NOT NULL, " +
                        "senderAddress TEXT NOT NULL, recipientAddress TEXT, timestamp INTEGER NOT NULL, " +
                        "dataJson TEXT NOT NULL, jws TEXT, jwe TEXT, receivedAt INTEGER NOT NULL, " +
                        "versionsJson TEXT, folderSlug TEXT, PRIMARY KEY(echoName, messageId))",
                )
                db.execSQL(
                    "INSERT OR REPLACE INTO messages_new (messageId, echoName, type, senderAddress, " +
                        "recipientAddress, timestamp, dataJson, jws, jwe, receivedAt, versionsJson, folderSlug) " +
                        "SELECT messageId, echoName, type, senderAddress, recipientAddress, timestamp, " +
                        "dataJson, jws, jwe, receivedAt, versionsJson, folderSlug FROM messages",
                )
                db.execSQL("DROP TABLE messages")
                db.execSQL("ALTER TABLE messages_new RENAME TO messages")
            }
        }

        /** ML-KEM-768 public keys of other participants (post-quantum netmail). */
        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE pubkey_cache ADD COLUMN kemPublicKeyB64 TEXT")
            }
        }

        /**
         * Per-message read state (#72): messages become read only when they are
         * fully visible in the feed. Existing messages at or before the old
         * per-echo lastReadTimestamp are backfilled as read; netmail history is
         * treated as read to avoid an unread flood after upgrade.
         */
        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN readAt INTEGER")
                db.execSQL(
                    "UPDATE messages SET readAt = timestamp " +
                        "WHERE echoName = '__netmail__' OR NOT EXISTS (" +
                        "SELECT 1 FROM echoes e WHERE e.name = messages.echoName " +
                        "AND messages.timestamp > e.lastReadTimestamp)",
                )
            }
        }

        /** Local per-echo notification rules and the notification ledger. */
        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN notifiedAt INTEGER")
                // Existing history must not produce a notification flood.
                db.execSQL("UPDATE messages SET notifiedAt = 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS notification_rules (" +
                        "echoName TEXT NOT NULL PRIMARY KEY, enabled INTEGER NOT NULL DEFAULT 1, " +
                        "anyMessage INTEGER NOT NULL DEFAULT 0, toMe INTEGER NOT NULL DEFAULT 1, " +
                        "myThreads INTEGER NOT NULL DEFAULT 1, fromUsersJson TEXT NOT NULL DEFAULT '[]', " +
                        "updatedAt INTEGER NOT NULL DEFAULT 0)",
                )
            }
        }
    }
}


