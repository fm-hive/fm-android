package lan.fmnode.android.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientSyncPartsTest {
    @Test
    fun `small op is not split`() {
        val op = buildJsonObject {
            put("op", "message")
            put("data", "hello")
        }
        assertEquals(listOf(op), ClientSyncParts.split(op, 1024))
    }

    @Test
    fun `part budget follows the policy maximum`() {
        assertEquals(16 * 1024, ClientSyncParts.partDataBudget(32_768))
        assertEquals(471_859, ClientSyncParts.partDataBudget(1_048_576))
    }

    @Test
    fun `large op is split and reassembled`() {
        val op = buildJsonObject {
            put("op", "message")
            put("data", "Привет ".repeat(5000))
        }

        val parts = ClientSyncParts.split(op, 512)

        assertTrue(parts.size > 1)
        assertTrue(parts.all { it["op"]?.toString()?.contains("part") == true })
        assertEquals(op, ClientSyncParts.join(parts))
    }

    @Test
    fun `incomplete parts cannot be joined`() {
        val op = buildJsonObject {
            put("op", "message")
            put("data", "x".repeat(2000))
        }
        val parts = ClientSyncParts.split(op, 256)
        assertNull(ClientSyncParts.join(parts.dropLast(1)))
    }

    @Test
    fun `part json remains valid`() {
        val op = Json.parseToJsonElement("""{"op":"refillChunk","entries":[{"text":"${"Привет ".repeat(5000)}"}]}""").jsonObject
        val parts = ClientSyncParts.split(op, 512)
        parts.forEach { part ->
            assertTrue(part["data"].toString().isNotEmpty())
        }
        assertEquals(op, ClientSyncParts.join(parts))
    }
}
