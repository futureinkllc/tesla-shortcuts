package com.futureink.teslashortcuts.tesla.protocol

import com.google.protobuf.ByteString
import com.tesla.generated.signatures.Signatures
import com.tesla.generated.universalmessage.UniversalMessage
import com.tesla.generated.universalmessage.UniversalMessage.Domain
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class ProtocolException(message: String) : Exception(message)

/**
 * An authenticated session with one vehicle subsystem (VCSEC or infotainment).
 *
 * Port of the client ("Signer") side of github.com/teslamotors/vehicle-command
 * internal/authentication, restricted to what Fleet API needs: HMAC-personalized command
 * authorization (what tesla-http-proxy uses) and AES-GCM response decryption.
 */
class VehicleSession private constructor(
    val domain: Domain,
    private val vin: ByteArray,
    private val sessionKey: ByteArray,
    private val localPublic: ByteArray,
    private val remotePublic: ByteArray,
    counter: Long,
    epoch: ByteArray,
    /** Local wall-clock time (ms) at which the vehicle's clock read zero. */
    private var timeZeroMillis: Long,
    private var setTime: Long,
) {
    var counter: Long = counter
        private set
    private var epoch: ByteArray = epoch

    /** Authorizes [message] in place and returns the request id used to authenticate the response. */
    fun authorize(message: UniversalMessage.RoutableMessage.Builder, lifetimeMillis: Long, nowMillis: Long = System.currentTimeMillis()): ByteArray {
        if (counter >= 0xFFFFFFFFL) throw ProtocolException("session counter exhausted")
        counter += 1
        val expiresAt = ((nowMillis + lifetimeMillis - timeZeroMillis) / 1000L) and 0xFFFFFFFFL

        val meta = Metadata()
        meta.add(Metadata.Tag.SIGNATURE_TYPE, byteArrayOf(Metadata.SignatureType.HMAC_PERSONALIZED.toByte()))
        meta.add(Metadata.Tag.DOMAIN, byteArrayOf(message.toDestination.domainValue.toByte()))
        meta.add(Metadata.Tag.PERSONALIZATION, vin)
        meta.add(Metadata.Tag.EPOCH, epoch)
        meta.addUInt32(Metadata.Tag.EXPIRES_AT, expiresAt)
        meta.addUInt32(Metadata.Tag.COUNTER, counter)
        if (message.flags != 0) meta.addUInt32(Metadata.Tag.FLAGS, message.flags.toLong() and 0xFFFFFFFFL)

        val payload = message.protobufMessageAsBytes.toByteArray()
        val tag = Hashes.hmacSha256(subkey(LABEL_MESSAGE_AUTH), meta.serialize(payload))

        message.setSignatureData(
            Signatures.SignatureData.newBuilder()
                .setSignerIdentity(Signatures.KeyIdentity.newBuilder().setPublicKey(ByteString.copyFrom(localPublic)))
                .setHMACPersonalizedData(
                    Signatures.HMAC_Personalized_Signature_Data.newBuilder()
                        .setEpoch(ByteString.copyFrom(epoch))
                        .setCounter(counter.toInt())
                        .setExpiresAt(expiresAt.toInt())
                        .setTag(ByteString.copyFrom(tag))
                )
        )
        val idTag = if (domain == Domain.DOMAIN_VEHICLE_SECURITY) tag.copyOf(16) else tag
        return byteArrayOf(Metadata.SignatureType.HMAC_PERSONALIZED.toByte()) + idTag
    }

    /** Decrypts an AES-GCM-protected response in place. No-op for plaintext responses. */
    fun decryptResponse(response: UniversalMessage.RoutableMessage, requestId: ByteArray): UniversalMessage.RoutableMessage {
        if (!response.hasSignatureData() || !response.signatureData.hasAESGCMResponseData()) return response
        val gcm = response.signatureData.aesgcmResponseData
        if (gcm.nonce.size() != 12) throw ProtocolException("invalid AES-GCM nonce length")

        val meta = Metadata()
        meta.add(Metadata.Tag.SIGNATURE_TYPE, byteArrayOf(Metadata.SignatureType.AES_GCM_RESPONSE.toByte()))
        meta.add(Metadata.Tag.DOMAIN, byteArrayOf(response.fromDestination.domainValue.toByte()))
        meta.add(Metadata.Tag.PERSONALIZATION, vin)
        meta.addUInt32(Metadata.Tag.COUNTER, gcm.counter.toLong() and 0xFFFFFFFFL)
        meta.addUInt32(Metadata.Tag.FLAGS, response.flags.toLong() and 0xFFFFFFFFL)
        meta.add(Metadata.Tag.REQUEST_HASH, requestId)
        meta.addUInt32(Metadata.Tag.FAULT, response.signedMessageStatus.signedMessageFaultValue.toLong())
        val aad = Hashes.sha256(meta.serialize())

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(sessionKey, "AES"), GCMParameterSpec(128, gcm.nonce.toByteArray()))
        cipher.updateAAD(aad)
        val plaintext = try {
            cipher.doFinal(response.protobufMessageAsBytes.toByteArray() + gcm.tag.toByteArray())
        } catch (e: Exception) {
            throw ProtocolException("could not authenticate vehicle response")
        }
        return response.toBuilder()
            .setProtobufMessageAsBytes(ByteString.copyFrom(plaintext))
            .clearSignatureData()
            .build()
    }

    /** Resynchronizes with session info the vehicle attaches to some error responses. */
    fun updateSignedSessionInfo(challenge: ByteArray, encodedInfo: ByteArray, tag: ByteArray, nowMillis: Long = System.currentTimeMillis()) {
        val expected = sessionInfoHmac(sessionKey, vin, challenge, encodedInfo)
        if (!java.security.MessageDigest.isEqual(expected, tag)) throw ProtocolException("session info HMAC invalid")
        val info = Signatures.SessionInfo.parseFrom(encodedInfo)
        if (!info.publicKey.toByteArray().contentEquals(remotePublic)) throw ProtocolException("vehicle public key changed")
        val clock = info.clockTime.toLong() and 0xFFFFFFFFL
        val infoEpoch = info.epoch.toByteArray()
        if (!epoch.contentEquals(infoEpoch) || setTime <= clock) {
            val infoCounter = info.counter.toLong() and 0xFFFFFFFFL
            if (counter < infoCounter) counter = infoCounter
            epoch = infoEpoch
            setTime = clock
            timeZeroMillis = nowMillis - clock * 1000L
        }
    }

    /** Serializable state, so the next shortcut run can skip the handshake. */
    fun export(nowMillis: Long = System.currentTimeMillis()): ByteArray =
        Signatures.SessionInfo.newBuilder()
            .setCounter(counter.toInt())
            .setPublicKey(ByteString.copyFrom(remotePublic))
            .setEpoch(ByteString.copyFrom(epoch))
            .setClockTime(((nowMillis - timeZeroMillis) / 1000L).toInt())
            .build().toByteArray()

    private fun subkey(label: String) = Hashes.hmacSha256(sessionKey, label.toByteArray())

    companion object {
        private const val LABEL_SESSION_INFO = "session info"
        private const val LABEL_MESSAGE_AUTH = "authenticated command"

        private fun sessionInfoHmac(sessionKey: ByteArray, vin: ByteArray, challenge: ByteArray, encodedInfo: ByteArray): ByteArray {
            val meta = Metadata()
            meta.add(Metadata.Tag.SIGNATURE_TYPE, byteArrayOf(Metadata.SignatureType.HMAC.toByte()))
            meta.add(Metadata.Tag.PERSONALIZATION, vin)
            meta.add(Metadata.Tag.CHALLENGE, challenge)
            val subkey = Hashes.hmacSha256(sessionKey, LABEL_SESSION_INFO.toByteArray())
            return Hashes.hmacSha256(subkey, meta.serialize(encodedInfo))
        }

        /** Creates a session from a handshake response, verifying its HMAC tag. */
        fun fromHandshake(
            key: LocalKey, vin: String, domain: Domain,
            challenge: ByteArray, encodedInfo: ByteArray, tag: ByteArray,
            nowMillis: Long = System.currentTimeMillis(),
        ): VehicleSession {
            val info = Signatures.SessionInfo.parseFrom(encodedInfo)
            if (info.status == Signatures.Session_Info_Status.SESSION_INFO_STATUS_KEY_NOT_ON_WHITELIST) {
                throw KeyNotPairedException()
            }
            val remote = info.publicKey.toByteArray()
            val sessionKey = key.sessionKey(remote)
            val vinBytes = vin.toByteArray()
            val expected = sessionInfoHmac(sessionKey, vinBytes, challenge, encodedInfo)
            if (!java.security.MessageDigest.isEqual(expected, tag)) throw ProtocolException("session info HMAC invalid")
            return fromInfo(key, vinBytes, domain, sessionKey, info, nowMillis)
        }

        /** Restores a session exported with [export]. */
        fun restore(key: LocalKey, vin: String, domain: Domain, exported: ByteArray, exportedAtMillis: Long): VehicleSession {
            val info = Signatures.SessionInfo.parseFrom(exported)
            val sessionKey = key.sessionKey(info.publicKey.toByteArray())
            return fromInfo(key, vin.toByteArray(), domain, sessionKey, info, exportedAtMillis)
        }

        private fun fromInfo(key: LocalKey, vin: ByteArray, domain: Domain, sessionKey: ByteArray, info: Signatures.SessionInfo, nowMillis: Long): VehicleSession {
            val clock = info.clockTime.toLong() and 0xFFFFFFFFL
            return VehicleSession(
                domain = domain,
                vin = vin,
                sessionKey = sessionKey,
                localPublic = key.publicRaw,
                remotePublic = info.publicKey.toByteArray(),
                counter = info.counter.toLong() and 0xFFFFFFFFL,
                epoch = info.epoch.toByteArray(),
                timeZeroMillis = nowMillis - clock * 1000L,
                setTime = clock,
            )
        }
    }
}

class KeyNotPairedException : Exception(
    "The car doesn't recognize this app's key yet. Open the pairing link and approve the key in the Tesla app."
)
