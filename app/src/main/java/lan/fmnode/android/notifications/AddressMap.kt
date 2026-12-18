package lan.fmnode.android.notifications

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import lan.fmnode.android.network.NetworkSession
import lan.fmnode.android.storage.MetaEntity

/**
 * Address aliases from a merge. The node delivers a merge_address_map event;
 * clients rewrite local address books/rules and resolve old addresses through
 * this map. Signed message payloads are never rewritten.
 */
object AddressMap {
    private const val META = "address_aliases"
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun aliases(session: NetworkSession): Map<String, String> {
        val raw = session.database.metaDao().get(META) ?: return emptyMap()
        return runCatching {
            (json.parseToJsonElement(raw) as JsonArray).mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val old = (obj["old"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                val new = (obj["new"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                if (old.isBlank() || new.isBlank() || old == new) null else old to new
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    fun resolve(aliases: Map<String, String>, address: String): String {
        var current = address.trim()
        val seen = mutableSetOf<String>()
        while (current in aliases && seen.add(current)) current = aliases[current] ?: break
        return current
    }

    suspend fun resolve(session: NetworkSession, address: String): String =
        resolve(aliases(session), address)

    suspend fun apply(session: NetworkSession, entries: JsonArray) {
        val existing = aliases(session).toMutableMap()
        val added = mutableListOf<Pair<String, String>>()
        for (element in entries) {
            val obj = element as? JsonObject ?: continue
            val old = (obj["old"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val new = (obj["new"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (old.isBlank() || new.isBlank() || old == new) continue
            if (existing[old] != new) {
                existing[old] = new
                added += old to new
            }
        }
        if (added.isEmpty()) return
        val encoded = buildJsonArray {
            existing.forEach { (old, new) -> add(buildJsonObject { put("old", old); put("new", new) }) }
        }
        session.database.metaDao().put(MetaEntity(META, encoded.toString()))
        for ((old, new) in added) {
            runCatching { session.database.messageDao().renameSender(old, new) }
            runCatching { session.database.messageDao().renameRecipient(old, new) }
            runCatching { session.database.nameDao().renameAddress(old, new) }
            runCatching { session.database.contactDao().renameAddress(old, new) }
            runCatching { session.database.pubkeyDao().renameAddress(old, new) }
            runCatching { session.database.outboxDao().renameRecipient(old, new) }
        }
        // Notification sender rules are matched by thumbprint, but keep their
        // displayed address current for the editor and the picker.
        for (rule in session.database.notificationRuleDao().getAll()) {
            val users = runCatching { json.parseToJsonElement(rule.fromUsersJson).jsonArray }
                .getOrDefault(JsonArray(emptyList()))
            var changed = false
            val mapped = buildJsonArray {
                for (element in users) {
                    val obj = element as? JsonObject ?: continue
                    val address = (obj["address"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val replacement = existing[address] ?: address
                    if (replacement != address) changed = true
                    add(buildJsonObject {
                        put("address", replacement)
                        put("name", (obj["name"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                        put("thumbprint", (obj["thumbprint"] as? JsonPrimitive)?.contentOrNull.orEmpty())
                    })
                }
            }
            if (changed) runCatching {
                session.database.notificationRuleDao().upsert(rule.copy(fromUsersJson = mapped.toString()))
            }
        }
    }
}
