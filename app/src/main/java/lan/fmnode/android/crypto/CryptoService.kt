package lan.fmnode.android.crypto

import java.math.BigInteger
import java.security.SecureRandom
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.kems.MLKEMExtractor
import org.bouncycastle.crypto.kems.MLKEMGenerator
import org.bouncycastle.crypto.modes.ChaCha20Poly1305
import org.bouncycastle.crypto.params.AEADParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.MLKEMParameters
import org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters
import org.bouncycastle.crypto.params.MLKEMPublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.bouncycastle.math.ec.rfc7748.X25519

/**
 * Cryptographic primitives compatible with fm-app (@noble) and fm-go:
 * Ed25519 signatures/JWS, X25519 ECDH (with the Ed25519 -> X25519
 * conversions), ChaCha20-Poly1305 and the custom "JWE" container.
 *
 * Implemented on BouncyCastle (pure JVM) so the same code runs on the device
 * and in unit tests without native libraries.
 */
object CryptoService {
    private val json = Json { ignoreUnknownKeys = true }
    private val random = SecureRandom()

    @Serializable
    private data class JweContainer(
        @SerialName("ephemeral_public") val ephemeralPublic: String,
        val nonce: String,
        val ciphertext: String,
    )

    @Serializable
    private data class JweV2Container(
        val v: Int,
        val alg: String,
        @SerialName("ephemeral_public") val ephemeralPublic: String,
        @SerialName("mlkem_ciphertext") val mlkemCiphertext: String,
        val nonce: String,
        val ciphertext: String,
    )

    /** FM-JWE-v2 hybrid container (X25519 + ML-KEM-768 + ChaCha20-Poly1305). */
    private data class JweV2Parts(
        val ephemeralPublic: ByteArray,
        val mlkemCiphertext: ByteArray,
        val nonce: ByteArray,
        val ciphertext: ByteArray,
    )

    private data class Encapsulated(val ciphertext: ByteArray, val sharedSecret: ByteArray)

    // ---------------------------------------------------------------- ML-KEM

    /**
     * Derives the 64-byte ML-KEM-768 seed (`d || z`) from the Ed25519 seed.
     * This is the exact HKDF-SHA256 construction used by fm-go and fm-app, so
     * restoring an Ed25519 key restores the post-quantum key as well.
     */
    fun deriveMlkemSeed(seed: ByteArray): ByteArray {
        require(seed.size >= 32) { "Ed25519 seed must be at least 32 bytes" }
        return hkdfSha256(
            ikm = seed.copyOfRange(0, 32),
            salt = null,
            info = MLKEM_SEED_INFO.toByteArray(Charsets.UTF_8),
            length = 64,
        )
    }

    /** ML-KEM-768 public key derived from the Ed25519 seed (1184 bytes). */
    fun mlkemPublicKeyFromSeed(seed: ByteArray): ByteArray =
        mlkemPrivateKey(seed).publicKey

    private fun mlkemPrivateKey(seed: ByteArray): MLKEMPrivateKeyParameters =
        MLKEMPrivateKeyParameters(MLKEMParameters.ml_kem_768, deriveMlkemSeed(seed))

    /**
     * HKDF-SHA256 (RFC 5869) implemented with BouncyCastle's pure-Java
     * generator. Java's JCA Mac provider differs on old Android releases
     * (BlackBerry Key2 / Android 8.1), which broke JWE v2 key derivation.
     * A null/empty salt means HashLen zero bytes, matching Go and @noble.
     */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray?, info: ByteArray, length: Int): ByteArray {
        require(length > 0 && length <= 255 * 32) { "invalid HKDF length: $length" }
        val actualSalt = if (salt == null || salt.isEmpty()) ByteArray(32) else salt
        val generator = HKDFBytesGenerator(SHA256Digest())
        generator.init(HKDFParameters(ikm, actualSalt, info))
        val out = ByteArray(length)
        generator.generateBytes(out, 0, length)
        return out
    }

    private fun encapsulateMlkem(publicKey: ByteArray, randomness: ByteArray? = null): Encapsulated {
        val params = MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_768, publicKey)
        val secret = if (randomness != null) {
            MLKEMGenerator.internalGenerateEncapsulated(params, randomness)
        } else {
            MLKEMGenerator(random).generateEncapsulated(params)
        }
        return try {
            Encapsulated(secret.encapsulation, secret.secret)
        } finally {
            secret.destroy()
        }
    }

    private fun decapsulateMlkem(ciphertext: ByteArray, seed: ByteArray): ByteArray =
        MLKEMExtractor(mlkemPrivateKey(seed)).extractSecret(ciphertext)

    // ---------------------------------------------------------------- Ed25519

    fun generateSeed(): ByteArray = ByteArray(32).also { random.nextBytes(it) }

    fun publicKeyFromSeed(seed: ByteArray): ByteArray {
        require(seed.size == 32) { "Ed25519 seed must be 32 bytes" }
        return Ed25519PrivateKeyParameters(seed, 0).generatePublicKey().encoded
    }

    fun sign(seed: ByteArray, message: ByteArray): ByteArray {
        require(seed.size == 32) { "Ed25519 seed must be 32 bytes" }
        val signer = Ed25519Signer()
        signer.init(true, Ed25519PrivateKeyParameters(seed, 0))
        signer.update(message, 0, message.size)
        return signer.generateSignature()
    }

    fun verify(publicKey: ByteArray, signature: ByteArray, message: ByteArray): Boolean {
        if (publicKey.size != 32 || signature.size != 64) return false
        return try {
            val verifier = Ed25519Signer()
            verifier.init(false, Ed25519PublicKeyParameters(publicKey, 0))
            verifier.update(message, 0, message.size)
            verifier.verifySignature(signature)
        } catch (_: Exception) {
            false
        }
    }

    /** kid value: base64url(SHA-256(public key)). */
    fun thumbprint(publicKey: ByteArray): String =
        Encoding.base64UrlEncode(Encoding.sha256(publicKey))

    /**
     * JWS in the fm-app format: header {alg: EdDSA, typ: JWT, kid: thumbprint},
     * payload is the raw payload string; the signature covers
     * `ASCII(base64url(header) + "." + base64url(payload))`.
     */
    fun createJws(seed: ByteArray, payload: String, publicKey: ByteArray): String {
        val header = """{"alg":"EdDSA","typ":"JWT","kid":"${thumbprint(publicKey)}"}"""
        val headerEncoded = Encoding.base64UrlEncode(header.toByteArray(Charsets.UTF_8))
        val payloadEncoded = Encoding.base64UrlEncode(payload.toByteArray(Charsets.UTF_8))
        val signingInput = "$headerEncoded.$payloadEncoded"
        val signature = sign(seed, signingInput.toByteArray(Charsets.US_ASCII))
        return "$signingInput.${Encoding.base64UrlEncode(signature)}"
    }

    fun verifyJws(token: String, publicKey: ByteArray): Boolean {
        val parts = token.split('.')
        if (parts.size != 3) return false
        val signingInput = "${parts[0]}.${parts[1]}"
        val signature = Encoding.base64UrlDecode(parts[2])
        return verify(publicKey, signature, signingInput.toByteArray(Charsets.US_ASCII))
    }

    /** Key thumbprint (kid) from the JWS header, without verifying it. */
    fun jwsKid(token: String): String? {
        val parts = token.split('.')
        if (parts.size != 3) return null
        return try {
            val header = json.parseToJsonElement(
                String(Encoding.base64UrlDecode(parts[0]), Charsets.UTF_8),
            ).jsonObject
            (header["kid"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /** Decodes the payload of a JWS without verifying it. */
    fun jwsPayload(token: String): String? {
        val parts = token.split('.')
        if (parts.size != 3) return null
        return try {
            String(Encoding.base64UrlDecode(parts[1]), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    // ---------------------------------------------------------------- X25519

    /** Ed25519 private key (seed) -> X25519 private key: SHA-512 + clamp. */
    fun x25519PrivateKeyFromSeed(seed: ByteArray): ByteArray {
        require(seed.size == 32) { "Ed25519 seed must be 32 bytes" }
        val scalar = Encoding.sha512(seed).copyOfRange(0, 32)
        clampScalar(scalar)
        return scalar
    }

    /**
     * Ed25519 public key -> X25519 public key: u = (1 + y) / (1 - y) mod p,
     * with the y coordinate taken from the little-endian encoding (sign bit
     * cleared).
     */
    fun x25519PublicKeyFromEd25519(publicKey: ByteArray): ByteArray {
        require(publicKey.size == 32) { "Ed25519 public key must be 32 bytes" }
        val p = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
        val yBytes = publicKey.copyOf()
        yBytes[31] = (yBytes[31].toInt() and 0x7f).toByte()
        val y = leToBigInteger(yBytes)
        val denominator = BigInteger.ONE.subtract(y).mod(p)
        require(denominator.signum() != 0) { "invalid Ed25519 public key" }
        val u = BigInteger.ONE.add(y).multiply(denominator.modInverse(p)).mod(p)
        return bigIntegerToLe(u, 32)
    }

    fun x25519SharedSecret(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray {
        require(privateKey.size == 32 && peerPublicKey.size == 32)
        val scalar = privateKey.copyOf()
        clampScalar(scalar)
        val out = ByteArray(32)
        X25519.scalarMult(scalar, 0, peerPublicKey, 0, out, 0)
        return out
    }

    fun x25519PublicKeyFromPrivate(privateKey: ByteArray): ByteArray {
        val scalar = privateKey.copyOf()
        clampScalar(scalar)
        val out = ByteArray(32)
        X25519.scalarMultBase(scalar, 0, out, 0)
        return out
    }

    // ------------------------------------------------------------------- JWE

    /**
     * Encrypts with a fresh ephemeral key and nonce (fm-app's encryptJWE).
     * With a recipient ML-KEM-768 key the hybrid v2 container is produced;
     * without one the legacy X25519 v1 format is kept for old peers.
     */
    fun encryptJwe(
        plaintext: ByteArray,
        recipientX25519PublicKey: ByteArray,
        recipientKEMPublicKey: ByteArray? = null,
    ): String {
        val ephemeralSeed = ByteArray(32).also { random.nextBytes(it) }
        val nonce = ByteArray(12).also { random.nextBytes(it) }
        return if (recipientKEMPublicKey != null && recipientKEMPublicKey.isNotEmpty()) {
            encryptJweV2Deterministic(
                plaintext = plaintext,
                recipientX25519PublicKey = recipientX25519PublicKey,
                recipientKEMPublicKey = recipientKEMPublicKey,
                ephemeralSeed = ephemeralSeed,
                nonce = nonce,
                kemRandomness = null,
            )
        } else {
            encryptJweDeterministic(plaintext, recipientX25519PublicKey, ephemeralSeed, nonce)
        }
    }

    /** Deterministic legacy v1 variant used by tests (wire format identical). */
    fun encryptJweDeterministic(
        plaintext: ByteArray,
        recipientX25519PublicKey: ByteArray,
        ephemeralSeed: ByteArray,
        nonce: ByteArray,
    ): String {
        require(nonce.size == 12) { "nonce must be 12 bytes" }
        val ephemeralPublic = x25519PublicKeyFromPrivate(ephemeralSeed)
        val shared = x25519SharedSecret(ephemeralSeed, recipientX25519PublicKey)
        val key = shared.copyOfRange(0, 32)
        val ciphertext = chachaEncrypt(key, nonce, plaintext)
        val container = JweContainer(
            ephemeralPublic = Encoding.base64UrlEncode(ephemeralPublic),
            nonce = Encoding.base64UrlEncode(nonce),
            ciphertext = Encoding.base64UrlEncode(ciphertext),
        )
        return Encoding.base64UrlEncode(json.encodeToString(JweContainer.serializer(), container).toByteArray(Charsets.UTF_8))
    }

    /**
     * Deterministic v2 variant. [kemRandomness] (32 bytes) fixes the ML-KEM
     * encapsulation for golden vectors; null uses SecureRandom.
     */
    fun encryptJweV2Deterministic(
        plaintext: ByteArray,
        recipientX25519PublicKey: ByteArray,
        recipientKEMPublicKey: ByteArray,
        ephemeralSeed: ByteArray,
        nonce: ByteArray,
        kemRandomness: ByteArray? = null,
    ): String {
        require(nonce.size == 12) { "nonce must be 12 bytes" }
        require(recipientKEMPublicKey.size == MLKEM_PUBLIC_KEY_SIZE) {
            "ML-KEM-768 public key must be $MLKEM_PUBLIC_KEY_SIZE bytes"
        }
        val ephemeralPublic = x25519PublicKeyFromPrivate(ephemeralSeed)
        val xShared = x25519SharedSecret(ephemeralSeed, recipientX25519PublicKey)
        val encapsulated = encapsulateMlkem(recipientKEMPublicKey, kemRandomness)
        val (key, transcript) = deriveJweV2Key(
            xShared = xShared,
            kemShared = encapsulated.sharedSecret,
            ephemeralPublic = ephemeralPublic,
            recipientX25519Public = recipientX25519PublicKey,
            recipientKEMPublic = recipientKEMPublicKey,
            kemCiphertext = encapsulated.ciphertext,
            nonce = nonce,
        )
        val ciphertext = chachaEncrypt(key, nonce, plaintext, transcript)
        val container = JweV2Container(
            v = 2,
            alg = JWE_V2_ALG,
            ephemeralPublic = Encoding.base64UrlEncode(ephemeralPublic),
            mlkemCiphertext = Encoding.base64UrlEncode(encapsulated.ciphertext),
            nonce = Encoding.base64UrlEncode(nonce),
            ciphertext = Encoding.base64UrlEncode(ciphertext),
        )
        return Encoding.base64UrlEncode(json.encodeToString(JweV2Container.serializer(), container).toByteArray(Charsets.UTF_8))
    }

    /** Version of a JWE token without decrypting it (1 when absent). */
    fun jweVersion(token: String): Int = runCatching {
        val raw = String(Encoding.base64UrlDecode(token), Charsets.UTF_8)
        json.parseToJsonElement(raw).jsonObject["v"]?.jsonPrimitive?.int ?: 1
    }.getOrDefault(0)

    /**
     * Decrypts v1 and v2 containers. v2 needs the Ed25519 seed to reproduce
     * the recipient ML-KEM key; legacy v1 callers can keep passing only the
     * X25519 private key.
     */
    fun decryptJwe(
        token: String,
        recipientX25519PrivateKey: ByteArray,
        recipientEd25519Seed: ByteArray? = null,
    ): ByteArray {
        val raw = String(Encoding.base64UrlDecode(token), Charsets.UTF_8)
        val root = json.parseToJsonElement(raw).jsonObject
        val version = root["v"]?.jsonPrimitive?.int ?: 1
        if (version == 2) {
            val seed = recipientEd25519Seed
                ?: throw IllegalArgumentException("JWE v2 requires the Ed25519 seed")
            val parts = JweV2Parts(
                ephemeralPublic = Encoding.base64UrlDecode(root["ephemeral_public"]!!.jsonPrimitive.content),
                mlkemCiphertext = Encoding.base64UrlDecode(root["mlkem_ciphertext"]!!.jsonPrimitive.content),
                nonce = Encoding.base64UrlDecode(root["nonce"]!!.jsonPrimitive.content),
                ciphertext = Encoding.base64UrlDecode(root["ciphertext"]!!.jsonPrimitive.content),
            )
            return decryptJweV2(parts, recipientX25519PrivateKey, seed)
        }
        if (version != 1) throw IllegalArgumentException("unsupported JWE version $version")
        val container = json.decodeFromString(JweContainer.serializer(), raw)
        val ephemeralPublic = Encoding.base64UrlDecode(container.ephemeralPublic)
        val nonce = Encoding.base64UrlDecode(container.nonce)
        val ciphertext = Encoding.base64UrlDecode(container.ciphertext)
        val shared = x25519SharedSecret(recipientX25519PrivateKey, ephemeralPublic)
        return chachaDecrypt(shared.copyOfRange(0, 32), nonce, ciphertext)
    }

    private fun decryptJweV2(
        parts: JweV2Parts,
        recipientX25519PrivateKey: ByteArray,
        recipientEd25519Seed: ByteArray,
    ): ByteArray {
        val xShared = x25519SharedSecret(recipientX25519PrivateKey, parts.ephemeralPublic)
        val kemShared = decapsulateMlkem(parts.mlkemCiphertext, recipientEd25519Seed)
        val x25519Public = x25519PublicKeyFromPrivate(recipientX25519PrivateKey)
        val kemPublic = mlkemPublicKeyFromSeed(recipientEd25519Seed)
        val (key, transcript) = deriveJweV2Key(
            xShared = xShared,
            kemShared = kemShared,
            ephemeralPublic = parts.ephemeralPublic,
            recipientX25519Public = x25519Public,
            recipientKEMPublic = kemPublic,
            kemCiphertext = parts.mlkemCiphertext,
            nonce = parts.nonce,
        )
        return chachaDecrypt(key, parts.nonce, parts.ciphertext, transcript)
    }

    private fun deriveJweV2Key(
        xShared: ByteArray,
        kemShared: ByteArray,
        ephemeralPublic: ByteArray,
        recipientX25519Public: ByteArray,
        recipientKEMPublic: ByteArray,
        kemCiphertext: ByteArray,
        nonce: ByteArray,
    ): Pair<ByteArray, ByteArray> {
        val transcript = concatBytes(
            JWE_V2_LABEL.toByteArray(Charsets.UTF_8),
            ephemeralPublic,
            recipientX25519Public,
            recipientKEMPublic,
            kemCiphertext,
            nonce,
        )
        val salt = Encoding.sha256(transcript)
        val key = hkdfSha256(
            ikm = concatBytes(xShared, kemShared),
            salt = salt,
            info = JWE_V2_INFO.toByteArray(Charsets.UTF_8),
            length = 32,
        )
        return key to transcript
    }

    // --------------------------------------------------------- Envelope auth

    /**
     * Payload signed by the envelope JWS: the hash of the transmitted carrier
     * ({"jwe_sha256": …} or {"data_sha256": …}), never the request itself.
     */
    fun buildEnvelopeAuthPayload(jwe: String?, dataJson: String?): String = when {
        jwe != null -> """{"jwe_sha256":"${Encoding.base64UrlEncode(Encoding.sha256(jwe.toByteArray(Charsets.UTF_8)))}"}"""
        dataJson != null -> """{"data_sha256":"${Encoding.base64UrlEncode(Encoding.sha256(dataJson.toByteArray(Charsets.UTF_8)))}"}"""
        else -> throw IllegalArgumentException("envelope has neither jwe nor data")
    }

    // ---------------------------------------------------------- ChaCha20-Poly1305

    fun chachaEncrypt(
        key: ByteArray,
        nonce: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray {
        val cipher = ChaCha20Poly1305()
        cipher.init(true, aeadParameters(key, nonce, aad))
        val out = ByteArray(cipher.getOutputSize(plaintext.size))
        var len = cipher.processBytes(plaintext, 0, plaintext.size, out, 0)
        len += cipher.doFinal(out, len)
        return out.copyOf(len)
    }

    fun chachaDecrypt(
        key: ByteArray,
        nonce: ByteArray,
        ciphertext: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray {
        val cipher = ChaCha20Poly1305()
        cipher.init(false, aeadParameters(key, nonce, aad))
        val out = ByteArray(cipher.getOutputSize(ciphertext.size))
        var len = cipher.processBytes(ciphertext, 0, ciphertext.size, out, 0)
        len += cipher.doFinal(out, len)
        return out.copyOf(len)
    }

    private fun aeadParameters(key: ByteArray, nonce: ByteArray, aad: ByteArray?): AEADParameters =
        if (aad == null || aad.isEmpty()) {
            AEADParameters(KeyParameter(key), 128, nonce)
        } else {
            AEADParameters(KeyParameter(key), 128, nonce, aad)
        }

    // ------------------------------------------------------------------ helpers

    private fun concatBytes(vararg chunks: ByteArray): ByteArray {
        val total = chunks.sumOf { it.size }
        val out = ByteArray(total)
        var offset = 0
        for (chunk in chunks) {
            System.arraycopy(chunk, 0, out, offset, chunk.size)
            offset += chunk.size
        }
        return out
    }

    private fun clampScalar(scalar: ByteArray) {
        require(scalar.size == 32)
        scalar[0] = (scalar[0].toInt() and 248).toByte()
        scalar[31] = ((scalar[31].toInt() and 127) or 64).toByte()
    }

    private fun leToBigInteger(bytes: ByteArray): BigInteger {
        val be = ByteArray(bytes.size)
        for (i in bytes.indices) be[i] = bytes[bytes.size - 1 - i]
        return BigInteger(1, be)
    }

    private fun bigIntegerToLe(value: BigInteger, size: Int): ByteArray {
        val be = value.toByteArray()
        val out = ByteArray(size)
        for (i in 0 until minOf(be.size, size)) {
            out[i] = be[be.size - 1 - i]
        }
        return out
    }

    private const val MLKEM_SEED_INFO = "fmnode/mlkem768/v1"
    private const val JWE_V2_INFO = "FM-JWE-v2 key"
    private const val JWE_V2_LABEL = "FM-JWE-v2"
    private const val JWE_V2_ALG = "X25519-MLKEM768-ChaCha20Poly1305"

    /** Serialized ML-KEM-768 encapsulation key length (FIPS 203). */
    const val MLKEM_PUBLIC_KEY_SIZE = 1184
}
