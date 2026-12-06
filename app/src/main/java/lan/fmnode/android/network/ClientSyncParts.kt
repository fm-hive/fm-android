package lan.fmnode.android.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Splitting of large client-sync operations (#391).
 *
 * The node limits each `client_sync_append` payload by the policy
 * `max_message_size` (default 1 MiB). A single message with attachments (or a
 * refill chunk) may exceed that limit after JSON -> JWE -> base64. Large ops
 * are therefore split into `part` ops containing slices of the original JSON;
 * the receiving client reassembles them before processing.
 */
object ClientSyncParts {
    const val PART = "part"
    /** Plaintext slice budget; JWE/base64 overhead needs the margin. */
    fun partDataBudget(maxMessageSize: Int): Int =
        maxOf(16 * 1024, minOf(512 * 1024, maxMessageSize * 45 / 100))

    fun split(op: JsonObject, maxMessageSize: Int): List<JsonObject> {
        val text = op.toString()
        val budget = partDataBudget(maxMessageSize)
        if (text.toByteArray(Charsets.UTF_8).size <= budget) return listOf(op)
        val chunks = splitUtf8(text, budget)
        val transferId = UUID.randomUUID().toString()
        return chunks.mapIndexed { index, data ->
            buildJsonObject {
                put("op", PART)
                put("transferId", transferId)
                put("index", index)
                put("total", chunks.size)
                put("data", data)
            }
        }
    }

    /** Joins complete parts; returns null for an incomplete or malformed set. */
    fun join(parts: List<JsonObject>): JsonObject? {
        if (parts.isEmpty()) return null
        val total = (parts.first()["total"] as? JsonPrimitive)?.intOrNull ?: return null
        if (total != parts.size) return null
        val ordered = parts.sortedBy { (it["index"] as? JsonPrimitive)?.intOrNull ?: -1 }
        if (ordered.withIndex().any { (index, part) ->
                (part["index"] as? JsonPrimitive)?.intOrNull != index
            }
        ) {
            return null
        }
        val joined = ordered.joinToString("") {
            (it["data"] as? JsonPrimitive)?.content.orEmpty()
        }
        return runCatching { Json.parseToJsonElement(joined).jsonObject }.getOrNull()
    }

    /** UTF-8 length of one code point (avoids encoding every character). */
    private fun utf8Length(codePoint: Int): Int = when {
        codePoint < 0x80 -> 1
        codePoint < 0x800 -> 2
        codePoint < 0x10000 -> 3
        else -> 4
    }

    private fun splitUtf8(text: String, maxBytes: Int): List<String> {
        val parts = mutableListOf<String>()
        var start = 0
        var bytes = 0
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val size = utf8Length(codePoint)
            if (bytes + size > maxBytes && index > start) {
                parts += text.substring(start, index)
                start = index
                bytes = 0
            }
            bytes += size
            index += Character.charCount(codePoint)
        }
        if (start < text.length) parts += text.substring(start)
        return parts
    }
}
