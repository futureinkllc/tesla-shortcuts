package com.futureink.teslashortcuts.tesla.protocol

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal object Hashes {
    fun sha256(vararg parts: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").run { parts.forEach { update(it) }; digest() }

    fun sha1(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-1").digest(data)

    fun hmacSha256(key: ByteArray, vararg parts: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            parts.forEach { update(it) }
            doFinal()
        }
}

/** Big-endian encoding of an unsigned 32-bit value held in a Long. */
internal fun uint32Bytes(value: Long): ByteArray = byteArrayOf(
    (value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte()
)

/**
 * The NIST P-256 key that identifies this app to the car (the "virtual key").
 *
 * The public half is hosted on the developer domain and paired with the car; the private half
 * never leaves the phone.
 */
class LocalKey(val keyPair: KeyPair) {
    private val publicKey = keyPair.public as ECPublicKey

    /** Uncompressed SEC1 encoding: 0x04 || X || Y (65 bytes). */
    val publicRaw: ByteArray = encodePoint(publicKey)

    /** PEM in SubjectPublicKeyInfo form, as Tesla expects at /.well-known/appspecific/com.tesla.3p.public-key.pem */
    fun publicPem(): String = pem("PUBLIC KEY", keyPair.public.encoded)

    fun privatePkcs8(): ByteArray = keyPair.private.encoded

    /**
     * ECDH with the vehicle's public key, then SHA-1 of the shared X coordinate truncated to
     * 16 bytes: the AES/HMAC session key used by Tesla's vehicle command protocol.
     */
    fun sessionKey(remotePublicRaw: ByteArray): ByteArray {
        val remote = decodePoint(remotePublicRaw, publicKey.params)
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(keyPair.private)
        agreement.doPhase(remote, true)
        val shared = leftPad(agreement.generateSecret(), 32)
        return Hashes.sha1(shared).copyOf(16)
    }

    companion object {
        fun generate(): LocalKey {
            val gen = KeyPairGenerator.getInstance("EC")
            gen.initialize(ECGenParameterSpec("secp256r1"))
            return LocalKey(gen.generateKeyPair())
        }

        fun fromEncoded(pkcs8Private: ByteArray, x509Public: ByteArray): LocalKey {
            val kf = KeyFactory.getInstance("EC")
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(pkcs8Private)) as ECPrivateKey
            val pub = kf.generatePublic(X509EncodedKeySpec(x509Public)) as ECPublicKey
            return LocalKey(KeyPair(pub, priv))
        }

        /** Parses a PKCS#8 "PRIVATE KEY" PEM (e.g. from a backup) and derives the public key. */
        fun fromPrivatePem(pemText: String): LocalKey {
            val der = pemBody(pemText)
            val kf = KeyFactory.getInstance("EC")
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(der)) as ECPrivateKey
            val pubPoint = P256.multiplyBase(priv.s)
            val pub = kf.generatePublic(ECPublicKeySpec(pubPoint, priv.params)) as ECPublicKey
            return LocalKey(KeyPair(pub, priv))
        }

        fun encodePoint(key: ECPublicKey): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(0x04)
            out.write(leftPad(key.w.affineX.toByteArray(), 32))
            out.write(leftPad(key.w.affineY.toByteArray(), 32))
            return out.toByteArray()
        }

        fun decodePoint(raw: ByteArray, params: ECParameterSpec): ECPublicKey {
            require(raw.size == 65 && raw[0] == 0x04.toByte()) { "Vehicle public key is not an uncompressed P-256 point" }
            val x = BigInteger(1, raw.copyOfRange(1, 33))
            val y = BigInteger(1, raw.copyOfRange(33, 65))
            return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), params)) as ECPublicKey
        }

        fun pem(type: String, der: ByteArray): String {
            val b64 = Base64.getEncoder().encodeToString(der).chunked(64).joinToString("\n")
            return "-----BEGIN $type-----\n$b64\n-----END $type-----\n"
        }

        fun pemBody(pemText: String): ByteArray = Base64.getDecoder().decode(
            pemText.lines().filterNot { it.startsWith("-----") }.joinToString("").trim()
        )

        /** Strips sign bytes / left-pads a big-endian integer to exactly [size] bytes. */
        internal fun leftPad(bytes: ByteArray, size: Int): ByteArray = when {
            bytes.size == size -> bytes
            bytes.size > size -> bytes.copyOfRange(bytes.size - size, bytes.size)
            else -> ByteArray(size - bytes.size) + bytes
        }
    }
}

/** Minimal P-256 scalar multiplication, used only to recover a public key from an imported private key. */
internal object P256 {
    private val p = BigInteger("ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16)
    private val a = p.subtract(BigInteger.valueOf(3))
    private val gx = BigInteger("6b17d1f2e12c4247f8bce6e563a440f277037d812deb33a0f4a13945d898c296", 16)
    private val gy = BigInteger("4fe342e2fe1a7f9b8ee7eb4a7c0f9e162bce33576b315ececbb6406837bf51f5", 16)

    fun multiplyBase(k: BigInteger): ECPoint {
        var result: Pair<BigInteger, BigInteger>? = null
        var addend: Pair<BigInteger, BigInteger>? = gx to gy
        for (i in 0 until k.bitLength()) {
            if (k.testBit(i)) result = add(result, addend)
            addend = add(addend, addend)
        }
        val r = result ?: error("invalid scalar")
        return ECPoint(r.first, r.second)
    }

    private fun add(p1: Pair<BigInteger, BigInteger>?, p2: Pair<BigInteger, BigInteger>?): Pair<BigInteger, BigInteger>? {
        if (p1 == null) return p2
        if (p2 == null) return p1
        val (x1, y1) = p1
        val (x2, y2) = p2
        val lambda = if (x1 == x2) {
            if (y1.add(y2).mod(p) == BigInteger.ZERO) return null
            x1.pow(2).multiply(BigInteger.valueOf(3)).add(a).multiply(y1.shiftLeft(1).modInverse(p)).mod(p)
        } else {
            y2.subtract(y1).multiply(x2.subtract(x1).modInverse(p)).mod(p)
        }
        val x3 = lambda.pow(2).subtract(x1).subtract(x2).mod(p)
        val y3 = lambda.multiply(x1.subtract(x3)).subtract(y1).mod(p)
        return x3 to y3
    }
}
