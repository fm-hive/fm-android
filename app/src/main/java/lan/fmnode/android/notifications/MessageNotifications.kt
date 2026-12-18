package lan.fmnode.android.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import lan.fmnode.android.MainActivity
import lan.fmnode.android.R
import lan.fmnode.android.crypto.CryptoService
import lan.fmnode.android.network.NetworkSession
import lan.fmnode.android.storage.MessageEntity
import lan.fmnode.android.storage.NotificationRuleEntity

/** One locally known address offered to the @ picker and sender rules. */
data class NotificationContact(
    val address: String,
    val name: String = "",
    val thumbprint: String = "",
)

/** A received message that matched a local rule. */
data class NotificationCandidate(
    val message: MessageEntity,
    val echoName: String,
    val reason: String,
)

object MessageNotifications {
    private val json = Json { ignoreUnknownKeys = true }
    private const val CHANNEL_ID = "fm_messages"
    private const val CHANNEL_NAME = "FM messages"
    private val protocolTypes = setOf(
        "vote", "election", "merge", "conflict", "recover", "refill",
        "change_policy", "remove_echo", "excommunicate", "appeal", "broadcast",
    )

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.app_name)
                },
            )
        }
    }

    private fun parseData(message: MessageEntity): JsonObject =
        runCatching { json.parseToJsonElement(message.dataJson).jsonObject }.getOrDefault(JsonObject(emptyMap()))

    private fun normalizeSubject(value: String?): String =
        (value ?: "")
            .replace(Regex("^(Re:\\s*|re:\\s*|RE:\\s*|Re\\s+|re\\s+|RE\\s+|Re|re|RE)"), "")
            .replace(Regex("^(Fwd:\\s*|fwd:\\s*|FWD:\\s*|Fw:\\s*|fw:\\s*)", RegexOption.IGNORE_CASE), "")
            .trim()

    private fun addresses(value: String?, aliases: Map<String, String>): List<String> =
        (value ?: "").split(',').mapNotNull { part ->
            val raw = part.trim()
            if (raw.isEmpty() || raw.equals("all", ignoreCase = true)) null
            else AddressMap.resolve(aliases, raw.removePrefix("@").let { if (it.startsWith(":")) it else ":$it" })
        }

    private fun mentions(text: String?, aliases: Map<String, String>): List<String> {
        val out = mutableListOf<String>()
        Regex("@:?([0-9]+(?::[0-9]+)+)").findAll(text ?: "").forEach { m ->
            out += AddressMap.resolve(aliases, ":" + m.groupValues[1])
        }
        return out
    }

    private fun isOwn(message: MessageEntity, session: NetworkSession): Boolean {
        if (message.senderAddress == session.profile.address) return true
        val kid = message.jws?.let { CryptoService.jwsKid(it) } ?: return false
        return kid == CryptoService.thumbprint(session.publicKey)
    }

    private fun isToMe(
        message: MessageEntity,
        data: JsonObject,
        session: NetworkSession,
        aliases: Map<String, String>,
    ): Boolean {
        val me = session.profile.address
        if (me.isBlank()) return false
        if (message.type == "netmail" && AddressMap.resolve(aliases, message.recipientAddress ?: "") == me) return true
        if (addresses(data["to"]?.jsonPrimitive?.contentOrNull, aliases).contains(me)) return true
        val text = listOfNotNull(
            data["body"]?.jsonPrimitive?.contentOrNull,
            data["message"]?.jsonPrimitive?.contentOrNull,
            data["subject"]?.jsonPrimitive?.contentOrNull,
        ).joinToString("\n")
        return mentions(text, aliases).contains(me)
    }

    private fun ruleMatchesSender(
        rule: NotificationRuleEntity,
        message: MessageEntity,
        aliases: Map<String, String>,
    ): Boolean {
        val kid = message.jws?.let { CryptoService.jwsKid(it) }
        val entries = runCatching {
            json.parseToJsonElement(rule.fromUsersJson).jsonArray
        }.getOrDefault(JsonArray(emptyList()))
        for (element in entries) {
            val obj = element as? JsonObject ?: continue
            val thumb = (obj["thumbprint"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val address = (obj["address"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            if (thumb.isNotBlank() && kid != null && thumb == kid) return true
            if (address.isNotBlank() &&
                AddressMap.resolve(aliases, message.senderAddress) == AddressMap.resolve(aliases, address)
            ) return true
        }
        return false
    }

    private suspend fun inMyThread(message: MessageEntity, data: JsonObject, session: NetworkSession): Boolean {
        val echo = message.echoName
        val list = runCatching { session.database.messageDao().getEcho(echo) }.getOrDefault(emptyList())
        if (list.isEmpty()) return false
        val byId = list.filter { it.messageId.isNotBlank() }.associateBy { it.messageId }
        val myKid = CryptoService.thumbprint(session.publicKey)
        fun mine(m: MessageEntity): Boolean =
            m.senderAddress == session.profile.address ||
                (m.jws?.let { CryptoService.jwsKid(it) } == myKid)
        var current: MessageEntity? = message
        val seen = mutableSetOf<String>()
        while (current != null && seen.add(current.messageId)) {
            val parentId = parseData(current)["reply_to_message_id"]?.jsonPrimitive?.contentOrNull
            if (parentId.isNullOrBlank()) break
            val parent = byId[parentId] ?: break
            if (mine(parent)) return true
            current = parent
        }
        val subject = normalizeSubject(data["subject"]?.jsonPrimitive?.contentOrNull)
        if (subject.isBlank()) return false
        return list.any { mine(it) && normalizeSubject(parseData(it)["subject"]?.jsonPrimitive?.contentOrNull) == subject }
    }

    private suspend fun ruleFor(session: NetworkSession, echoName: String): NotificationRuleEntity? {
        val dao = session.database.notificationRuleDao()
        val stored = dao.get(echoName)
        if (stored != null) return stored
        if (echoName == NetworkSession.NETMAIL_ECHO) {
            return NotificationRuleEntity(
                echoName = echoName,
                enabled = true,
                anyMessage = false,
                toMe = true,
                myThreads = false,
            )
        }
        return null
    }

    private suspend fun allowed(rule: NotificationRuleEntity?): Boolean {
        if (rule == null) return false
        if (!rule.enabled) return false
        return rule.anyMessage || rule.toMe || rule.myThreads ||
            runCatching { json.parseToJsonElement(rule.fromUsersJson).jsonArray.isNotEmpty() }.getOrDefault(false)
    }

    /** Returns new messages that match the local rules of their echoes. */
    suspend fun candidates(session: NetworkSession, messages: List<MessageEntity>): List<NotificationCandidate> {
        val out = mutableListOf<NotificationCandidate>()
        val aliases = AddressMap.aliases(session)
        for (message in messages) {
            if (message.notifiedAt != null) continue
            if (message.type in protocolTypes) continue
            if (message.type !in setOf("echomail", "announcement", "netmail")) continue
            if (isOwn(message, session)) continue
            val echoName = if (message.type == "netmail") NetworkSession.NETMAIL_ECHO else message.echoName
            val rule = ruleFor(session, echoName) ?: continue
            if (!allowed(rule)) continue
            val data = parseData(message)
            val reason = when {
                rule.anyMessage -> "any"
                rule.toMe && isToMe(message, data, session, aliases) -> "toMe"
                ruleMatchesSender(rule, message, aliases) -> "from"
                rule.myThreads && inMyThread(message, data, session) -> "thread"
                else -> continue
            }
            out += NotificationCandidate(message, echoName, reason)
        }
        return out
    }

    /** Shows system notifications for candidates and marks them as notified. */
    suspend fun show(context: Context, session: NetworkSession, candidates: List<NotificationCandidate>) {
        if (candidates.isEmpty()) return
        ensureChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        for (candidate in candidates) {
            val message = candidate.message
            val data = parseData(message)
            val subject = data["subject"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val body = data["body"]?.jsonPrimitive?.contentOrNull
                ?: data["message"]?.jsonPrimitive?.contentOrNull
                ?: ""
            val title = if (message.type == "netmail") context.getString(R.string.notification_netmail) else candidate.echoName
            val text = if (subject.isNotBlank()) subject else body.take(160)
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("fm_profile_id", session.profile.id)
                putExtra("fm_echo", candidate.echoName)
                putExtra("fm_message_id", message.messageId)
            }
            val pending = PendingIntent.getActivity(
                context,
                message.messageId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_fm)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(pending)
                .build()
            manager.notify(message.messageId.hashCode(), notification)
            session.database.messageDao().markNotified(
                message.echoName,
                message.messageId,
                System.currentTimeMillis(),
            )
        }
    }
}
