package com.futureink.teslashortcuts.tesla.protocol

import com.google.protobuf.ByteString
import com.tesla.generated.universalmessage.UniversalMessage
import com.tesla.generated.universalmessage.UniversalMessage.Domain
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.PrintWriter
import java.security.SecureRandom

/**
 * Runs the Kotlin signer against Tesla's reference Go verifier (a simulated vehicle built from
 * github.com/teslamotors/vehicle-command). Set TESLA_INTEROP_VEHICLE to the harness binary.
 */
class InteropTest {
    private val vin = "5YJ3E1EA0TF000001"
    private val random = SecureRandom()

    private fun bytes(n: Int) = ByteArray(n).also { random.nextBytes(it) }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    private fun runAgainstVehicle(domain: Domain, flags: Int) {
        val path = System.getenv("TESLA_INTEROP_VEHICLE")
        assumeTrue("TESLA_INTEROP_VEHICLE not set", path != null && File(path).canExecute())
        val proc = ProcessBuilder(path).redirectErrorStream(true).start()
        val out = PrintWriter(proc.outputStream, true)
        val input: BufferedReader = proc.inputStream.bufferedReader()
        try {
            val key = LocalKey.generate()
            val challenge = bytes(16)
            out.println("HELLO ${hex(key.publicRaw)} $vin ${domain.number} ${hex(challenge)}")
            val (info, tag) = input.readLine().split(" ").map(::unhex)
            val session = VehicleSession.fromHandshake(key, vin, domain, challenge, info, tag)

            repeat(3) { i ->
                val payload = "command-$i".toByteArray()
                val builder = UniversalMessage.RoutableMessage.newBuilder()
                    .setToDestination(UniversalMessage.Destination.newBuilder().setDomain(domain))
                    .setFromDestination(UniversalMessage.Destination.newBuilder().setRoutingAddress(ByteString.copyFrom(bytes(16))))
                    .setProtobufMessageAsBytes(ByteString.copyFrom(payload))
                    .setUuid(ByteString.copyFrom(bytes(16)))
                    .setFlags(flags)
                val requestId = session.authorize(builder, 10_000)
                out.println("CMD ${hex(builder.build().toByteArray())}")
                val line = input.readLine()
                assert(!line.startsWith("VERIFYFAIL")) { line }
                val parts = line.split(" ")
                assertArrayEquals(payload, unhex(parts[0]))
                val response = UniversalMessage.RoutableMessage.parseFrom(unhex(parts[1]))
                val decrypted = session.decryptResponse(response, requestId)
                assertEquals("reply:command-$i", decrypted.protobufMessageAsBytes.toStringUtf8())
            }
        } finally {
            proc.destroy()
        }
    }

    @Test fun infotainmentWithEncryptedResponseFlag() = runAgainstVehicle(Domain.DOMAIN_INFOTAINMENT, 2)
    @Test fun infotainmentNoFlags() = runAgainstVehicle(Domain.DOMAIN_INFOTAINMENT, 0)
    @Test fun vehicleSecurity() = runAgainstVehicle(Domain.DOMAIN_VEHICLE_SECURITY, 2)

    @Test fun privateKeyPemRoundTrip() {
        val key = LocalKey.generate()
        val restored = LocalKey.fromPrivatePem(LocalKey.pem("PRIVATE KEY", key.privatePkcs8()))
        assertArrayEquals(key.publicRaw, restored.publicRaw)
    }
}
