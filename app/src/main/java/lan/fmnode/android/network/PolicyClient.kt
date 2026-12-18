package lan.fmnode.android.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import lan.fmnode.android.crypto.CryptoService
import lan.fmnode.android.crypto.Encoding

/** Phase 1 result: the node-signed policy and its payload. */
data class PolicyInfo(
    val policyJws: String,
    val nodeSigPkey: String,
    val payload: JsonElement,
    /** Node ML-KEM-768 public key (null for legacy nodes). */
    val nodeKEMPublicKey: ByteArray? = null,
)

/** Phase 2 result: the address assigned by the node. */
data class Registration(
    val address: String,
    val isAdmin: Boolean = false,
    val isModerator: Boolean = false,
    val name: String = "",
)

/**
 * Two-phase policy flow (docs/api/policy.md), matching fm-app's usePolicy():
 * phase 1 fetches the node-signed policy, phase 2 signs the same policy
 * payload with the user's key and receives the network address.
 */
class PolicyClient(private val api: FmApiClient) {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Phase 1. When [userPublicKey] is given, the request carries it (the node
     * encrypts its response for the user) and the response key must match the
     * invite key when it is already known.
     */
    suspend fun fetchPolicy(
        userPublicKey: ByteArray? = null,
        userKEMPublicKey: ByteArray? = null,
    ): PolicyInfo {
        val data = userPublicKey?.let {
            buildJsonObject {
                put("pubkey", Encoding.base64Encode(it))
                if (userKEMPublicKey != null && userKEMPublicKey.isNotEmpty()) {
                    put("kem_pubkey", Encoding.base64Encode(userKEMPublicKey))
                }
            }.toString()
        }
        val response = api.post("policy", data, auth = null)
        val obj = response as? JsonObject
            ?: throw FmApiException(0, "invalid policy response")
        val policyJws = obj.string("policy")
            ?: throw FmApiException(0, "invalid policy response: no policy")
        val sigPkey = obj.string("sig_pkey")
            ?: throw FmApiException(0, "invalid policy response: no sig_pkey")

        val nodeKey = try {
            Encoding.base64Decode(sigPkey)
        } catch (e: Exception) {
            throw FmApiException(0, "invalid node public key: ${e.message}")
        }
        val invited = api.nodeEd25519PublicKey
        if (invited != null && !invited.contentEquals(nodeKey)) {
            throw FmApiException(0, "node public key does not match the invite")
        }
        api.setNodeEd25519PublicKey(nodeKey)

        if (!CryptoService.verifyJws(policyJws, nodeKey)) {
            throw FmApiException(0, "node policy signature is invalid")
        }
        val payloadString = CryptoService.jwsPayload(policyJws)
            ?: throw FmApiException(0, "invalid policy JWS payload")
        val payload = json.parseToJsonElement(payloadString)

        // The signed payload is authoritative; the response field is a hint
        // for nodes that only add it there.
        val responseKEM = obj.string("kem_pkey")?.let { decodeKEMKey(it) }
        val signedKEM = (payload as? JsonObject)?.string("kem_public_key")?.let { decodeKEMKey(it) }
        val nodeKEM = signedKEM ?: responseKEM
        // The policy response is authoritative: a legacy node without a KEM
        // key must clear a stale key from a previously used network.
        api.setNodeKEMPublicKey(nodeKEM)

        return PolicyInfo(
            policyJws = policyJws,
            nodeSigPkey = sigPkey,
            payload = payload,
            nodeKEMPublicKey = nodeKEM,
        )
    }

    private fun decodeKEMKey(b64: String): ByteArray? =
        runCatching { Encoding.base64Decode(b64) }
            .getOrNull()
            ?.takeIf { it.size == CryptoService.MLKEM_PUBLIC_KEY_SIZE }

    /**
     * Phase 2: signs the same policy payload with the user's Ed25519 key and
     * submits it (plus the display name and an optional voucher) to receive
     * the address.
     */
    suspend fun acceptPolicy(
        policy: PolicyInfo,
        seed: ByteArray,
        publicKey: ByteArray,
        name: String,
        voucher: String? = null,
    ): Registration {
        // fm-app re-serializes the parsed policy payload (compact JSON, the
        // same field order as the node's JWS payload).
        val canonicalPolicy = policy.payload.toString()
        val userJws = CryptoService.createJws(seed, canonicalPolicy, publicKey)

        val userKEM = CryptoService.mlkemPublicKeyFromSeed(seed)
        val data = buildJsonObject {
            put("policy", userJws)
            put("sig_pkey", Encoding.base64Encode(publicKey))
            put("kem_pubkey", Encoding.base64Encode(userKEM))
            put("name", name.trim())
            if (voucher != null) put("voucher", voucher)
        }.toString()

        // Registration can create a user and consume a single-use voucher:
        // never replay it automatically on a 502/503/504.
        val response = api.post("policy", data, auth = null, retryable = false)
        return when (response) {
            is JsonPrimitive -> Registration(address = response.content, name = name.trim())
            is JsonObject -> {
                val address = response.string("address")
                    ?: throw FmApiException(0, "invalid policy response: no address")
                Registration(
                    address = address,
                    isAdmin = response.boolean("is_admin"),
                    isModerator = response.boolean("is_moderator"),
                    name = response.string("name") ?: name.trim(),
                )
            }
            else -> throw FmApiException(0, "invalid policy response")
        }
    }

    private fun JsonObject.string(name: String): String? =
        (this[name] as? JsonPrimitive)?.content

    private fun JsonObject.boolean(name: String): Boolean =
        (this[name] as? JsonPrimitive)?.booleanOrNull ?: false
}

/** Reads the node ML-KEM-768 key from a cached (signed) policy payload. */
fun nodeKEMPublicKeyFromPolicyJson(policyJson: String): ByteArray? {
    val json = Json { ignoreUnknownKeys = true }
    val root = runCatching { json.parseToJsonElement(policyJson).jsonObject }.getOrNull() ?: return null
    val raw = (root["kem_public_key"] as? JsonPrimitive)?.content ?: return null
    return runCatching { Encoding.base64Decode(raw) }
        .getOrNull()
        ?.takeIf { it.size == CryptoService.MLKEM_PUBLIC_KEY_SIZE }
}
