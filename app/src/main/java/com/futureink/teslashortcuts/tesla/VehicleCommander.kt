package com.futureink.teslashortcuts.tesla

import com.futureink.teslashortcuts.data.AppSettings
import com.futureink.teslashortcuts.tesla.protocol.KeyNotPairedException
import com.futureink.teslashortcuts.tesla.protocol.LocalKey
import com.futureink.teslashortcuts.tesla.protocol.ProtocolException
import com.futureink.teslashortcuts.tesla.protocol.VehicleSession
import com.google.protobuf.ByteString
import com.tesla.generated.carserver.server.CarServer
import com.tesla.generated.universalmessage.UniversalMessage
import com.tesla.generated.universalmessage.UniversalMessage.Domain
import com.tesla.generated.universalmessage.UniversalMessage.MessageFault_E
import com.tesla.generated.vcsec.Vcsec
import kotlinx.coroutines.delay
import java.security.SecureRandom

class CommandFailedException(message: String) : Exception(message)

/**
 * Sends signed commands to one vehicle through Fleet API's signed_command endpoint,
 * handling the session handshake, resynchronization and transient vehicle errors.
 */
class VehicleCommander(
    private val client: TeslaClient,
    private val settings: AppSettings,
    private val vin: String,
    private val key: LocalKey,
) {
    private val sessions = mutableMapOf<Domain, VehicleSession>()
    private val random = SecureRandom()

    suspend fun execute(command: VehicleCommand) {
        val reply = send(command.domain, command.payload)
        when (command.domain) {
            Domain.DOMAIN_INFOTAINMENT -> {
                if (reply.isEmpty()) return
                val response = CarServer.Response.parseFrom(reply)
                if (response.actionStatus.result == CarServer.OperationStatus_E.OPERATIONSTATUS_ERROR) {
                    val reason = response.actionStatus.resultReason.plainText.ifBlank { "unspecified error" }
                    throw CommandFailedException("Car could not do it: ${reason.replace('_', ' ')}")
                }
            }
            Domain.DOMAIN_VEHICLE_SECURITY -> {
                if (reply.isEmpty()) return
                val response = Vcsec.FromVCSECMessage.parseFrom(reply)
                if (response.hasNominalError()) {
                    val reason = response.nominalError.genericError.name.removePrefix("GENERICERROR_").replace('_', ' ').lowercase()
                    throw CommandFailedException("Car could not do it: $reason")
                }
                if (response.hasCommandStatus() && response.commandStatus.operationStatus == Vcsec.OperationStatus_E.OPERATIONSTATUS_ERROR) {
                    throw CommandFailedException("Car rejected the command")
                }
            }
            else -> Unit
        }
    }

    /** Returns the decrypted application-layer reply. */
    private suspend fun send(domain: Domain, payload: ByteArray): ByteArray {
        var lastError: Exception? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(RETRY_DELAY_MS * attempt)
            val session = sessions[domain] ?: restoreOrHandshake(domain)
            val uuid = bytes(16)
            val builder = UniversalMessage.RoutableMessage.newBuilder()
                .setToDestination(UniversalMessage.Destination.newBuilder().setDomain(domain))
                .setFromDestination(UniversalMessage.Destination.newBuilder().setRoutingAddress(ByteString.copyFrom(bytes(16))))
                .setProtobufMessageAsBytes(ByteString.copyFrom(payload))
                .setUuid(ByteString.copyFrom(uuid))
                .setFlags(FLAG_ENCRYPT_RESPONSE)
            val requestId = session.authorize(builder, COMMAND_LIFETIME_MS)
            val raw = client.signedCommand(vin, builder.build().toByteArray())
            val response = UniversalMessage.RoutableMessage.parseFrom(raw)

            // The car attaches fresh session info when it thinks we are out of sync.
            if (response.hasSessionInfo() && response.signatureData.hasSessionInfoTag()) {
                runCatching {
                    session.updateSignedSessionInfo(uuid, response.sessionInfo.toByteArray(), response.signatureData.sessionInfoTag.tag.toByteArray())
                }
            }

            val fault = response.signedMessageStatus.signedMessageFault
            when (fault) {
                MessageFault_E.MESSAGEFAULT_ERROR_NONE, null -> Unit
                MessageFault_E.MESSAGEFAULT_ERROR_UNKNOWN_KEY_ID,
                MessageFault_E.MESSAGEFAULT_ERROR_INACTIVE_KEY -> throw KeyNotPairedException()
                MessageFault_E.MESSAGEFAULT_ERROR_REMOTE_ACCESS_DISABLED ->
                    throw CommandFailedException("Mobile access is turned off in the car (Controls > Safety > Allow Mobile Access)")
                MessageFault_E.MESSAGEFAULT_ERROR_INVALID_SIGNATURE,
                MessageFault_E.MESSAGEFAULT_ERROR_INVALID_TOKEN_OR_COUNTER,
                MessageFault_E.MESSAGEFAULT_ERROR_INCORRECT_EPOCH,
                MessageFault_E.MESSAGEFAULT_ERROR_TIME_EXPIRED,
                MessageFault_E.MESSAGEFAULT_ERROR_REPEATED_COUNTER -> {
                    if (!response.hasSessionInfo()) forget(domain)
                    lastError = CommandFailedException("Session out of sync (${fault.name})")
                    return@repeat
                }
                MessageFault_E.MESSAGEFAULT_ERROR_BUSY,
                MessageFault_E.MESSAGEFAULT_ERROR_TIMEOUT,
                MessageFault_E.MESSAGEFAULT_ERROR_INTERNAL -> {
                    lastError = CommandFailedException("Car is busy (${fault.name})")
                    return@repeat
                }
                else -> throw CommandFailedException("Car rejected the command: ${fault.name.removePrefix("MESSAGEFAULT_ERROR_")}")
            }
            if (response.signedMessageStatus.operationStatus == UniversalMessage.OperationStatus_E.OPERATIONSTATUS_WAIT) {
                lastError = CommandFailedException("Car asked us to wait")
                return@repeat
            }

            val decrypted = try {
                session.decryptResponse(response, requestId)
            } catch (e: ProtocolException) {
                throw CommandFailedException("Could not verify the car's reply: ${e.message}")
            }
            settings.saveSession(vin, domain.number, session.export(), System.currentTimeMillis())
            return decrypted.protobufMessageAsBytes.toByteArray()
        }
        throw lastError ?: CommandFailedException("Command failed")
    }

    private suspend fun restoreOrHandshake(domain: Domain): VehicleSession {
        settings.loadSession(vin, domain.number)?.let { (data, at) ->
            runCatching { VehicleSession.restore(key, vin, domain, data, at) }.getOrNull()?.let {
                sessions[domain] = it
                return it
            }
        }
        return handshake(domain)
    }

    private suspend fun handshake(domain: Domain): VehicleSession {
        var lastError: Exception? = null
        repeat(MAX_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(RETRY_DELAY_MS * attempt)
            val uuid = bytes(16)
            val request = UniversalMessage.RoutableMessage.newBuilder()
                .setToDestination(UniversalMessage.Destination.newBuilder().setDomain(domain))
                .setFromDestination(UniversalMessage.Destination.newBuilder().setRoutingAddress(ByteString.copyFrom(bytes(16))))
                .setSessionInfoRequest(UniversalMessage.SessionInfoRequest.newBuilder().setPublicKey(ByteString.copyFrom(key.publicRaw)))
                .setUuid(ByteString.copyFrom(uuid))
                .build()
            val response = UniversalMessage.RoutableMessage.parseFrom(client.signedCommand(vin, request.toByteArray()))
            when (val fault = response.signedMessageStatus.signedMessageFault) {
                MessageFault_E.MESSAGEFAULT_ERROR_NONE, null -> Unit
                MessageFault_E.MESSAGEFAULT_ERROR_UNKNOWN_KEY_ID,
                MessageFault_E.MESSAGEFAULT_ERROR_INACTIVE_KEY -> throw KeyNotPairedException()
                MessageFault_E.MESSAGEFAULT_ERROR_BUSY,
                MessageFault_E.MESSAGEFAULT_ERROR_TIMEOUT,
                MessageFault_E.MESSAGEFAULT_ERROR_INTERNAL -> {
                    lastError = CommandFailedException("Car is still starting up (${fault.name})")
                    return@repeat
                }
                else -> throw CommandFailedException("Car refused the connection: ${fault.name.removePrefix("MESSAGEFAULT_ERROR_")}")
            }
            if (!response.hasSessionInfo() || !response.signatureData.hasSessionInfoTag()) {
                lastError = CommandFailedException("Car did not return session info")
                return@repeat
            }
            val session = VehicleSession.fromHandshake(
                key, vin, domain, uuid,
                response.sessionInfo.toByteArray(),
                response.signatureData.sessionInfoTag.tag.toByteArray(),
            )
            sessions[domain] = session
            return session
        }
        throw lastError ?: CommandFailedException("Could not connect to the car")
    }

    private fun forget(domain: Domain) {
        sessions.remove(domain)
        settings.clearSessionCache()
    }

    private fun bytes(n: Int) = ByteArray(n).also { random.nextBytes(it) }

    private companion object {
        const val MAX_ATTEMPTS = 5
        const val RETRY_DELAY_MS = 1500L
        const val COMMAND_LIFETIME_MS = 15_000L
        const val FLAG_ENCRYPT_RESPONSE = 1 shl 1
    }
}
