package lan.fmnode.android.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import lan.fmnode.android.crypto.CryptoService
import lan.fmnode.android.crypto.Encoding
import lan.fmnode.android.storage.ProfileEntity

class InviteUrlTest {
    @Test
    fun `parses a prefixed invite with pubkey, voucher and address`() {
        val seed = CryptoService.generateSeed()
        val pubkey = CryptoService.publicKeyFromSeed(seed)
        val invite = InviteParser.parse(
            "https://fm.example.com/pre/app?pubkey=${Encoding.base64UrlEncode(pubkey)}&voucher=abc&address=:0:1:0"
        )!!
        assertEquals("https://fm.example.com/pre/app", invite.appUrl)
        assertEquals("https://fm.example.com/pre/api", invite.apiUrl)
        assertTrue(invite.nodePublicKey!!.contentEquals(pubkey))
        assertEquals("abc", invite.voucher)
        assertEquals(":0:1:0", invite.address)
    }

    @Test
    fun `accepts an api url and a bare node url`() {
        val api = InviteParser.parse("https://fm.example.com/pre/api")!!
        assertEquals("https://fm.example.com/pre/api", api.apiUrl)

        val root = InviteParser.parse("https://fm.example.com")!!
        assertEquals("https://fm.example.com/api", root.apiUrl)
    }

    @Test
    fun `app url to api url conversion matches fm-app`() {
        val cases = mapOf(
            "https://h/app" to "https://h/api",
            "https://h/pre/app" to "https://h/pre/api",
            "https://h/pre/app/" to "https://h/pre/api",
            "https://h/pre/api" to "https://h/pre/api",
            "https://h" to "https://h/api",
            "https://h/pre/" to "https://h/pre/api",
        )
        for ((input, expected) in cases) {
            assertEquals(input, expected, InviteParser.appUrlToApiUrl(input))
        }
    }

    @Test
    fun `invite builder uses the node key and node address`() {
        val nodeSeed = CryptoService.generateSeed()
        val userSeed = CryptoService.generateSeed()
        val nodePub = CryptoService.publicKeyFromSeed(nodeSeed)
        val userPub = CryptoService.publicKeyFromSeed(userSeed)
        val kem = ByteArray(CryptoService.MLKEM_PUBLIC_KEY_SIZE) { (it % 251).toByte() }
        val profile = ProfileEntity(
            id = "p1",
            title = "test",
            appUrl = "https://fm.example.com/pre/app",
            apiUrl = "https://fm.example.com/pre/api",
            nodePublicKeyB64 = Encoding.base64Encode(nodePub),
            address = ":0:1:2",
            displayName = "",
            isAdmin = false,
            isModerator = false,
            publicKeyB64 = Encoding.base64Encode(userPub),
            encryptedSeedB64 = "",
            seedSaltB64 = "",
            seedIvB64 = "",
            seedIterations = 1,
            policyJson = "{\"kem_public_key\":\"${Encoding.base64Encode(kem)}\"}",
            createdAt = 0,
            lastSyncAt = null,
        )
        val invite = InviteParser.parse(buildInviteUrl(profile))!!
        assertTrue(invite.nodePublicKey!!.contentEquals(nodePub))
        assertTrue(invite.nodeKEMPublicKey!!.contentEquals(kem))
        assertEquals(":0:1:0", invite.address)
        // Regression: the scanner must not receive the user's Ed25519 key.
        assertTrue(
            !CryptoService.x25519PublicKeyFromEd25519(invite.nodePublicKey!!)
                .contentEquals(CryptoService.x25519PublicKeyFromEd25519(userPub)),
        )
    }

    @Test
    fun `invite builder puts a voucher into the query`() {
        val profile = ProfileEntity(
            id = "p1",
            title = "test",
            appUrl = "https://fm.example.com/app",
            apiUrl = "https://fm.example.com/api",
            nodePublicKeyB64 = Encoding.base64Encode(CryptoService.publicKeyFromSeed(ByteArray(32) { 7 })),
            address = ":0:1",
            displayName = "",
            isAdmin = false,
            isModerator = false,
            publicKeyB64 = Encoding.base64Encode(CryptoService.publicKeyFromSeed(ByteArray(32) { 9 })),
            encryptedSeedB64 = "",
            seedSaltB64 = "",
            seedIvB64 = "",
            seedIterations = 1,
            policyJson = "{}",
            createdAt = 0,
            lastSyncAt = null,
        )
        val invite = InviteParser.parse(buildInviteUrl(profile, "voucher-123"))!!
        assertEquals("voucher-123", invite.voucher)
        assertEquals(":0:0", invite.address)
    }

    @Test
    fun `node address is derived from the last user id segment`() {
        assertEquals(":0:0", nodeAddressFromUser(":0:1"))
        assertEquals(":0:1:0", nodeAddressFromUser(":0:1:2"))
        assertEquals("", nodeAddressFromUser(""))
    }

    @Test
    fun `rejects invalid invites`() {
        for (raw in listOf("", "/", "not a URL", "fm.example.com", "://bad")) {
            assertNull("expected null for \"$raw\"", InviteParser.parse(raw))
        }
    }
}
