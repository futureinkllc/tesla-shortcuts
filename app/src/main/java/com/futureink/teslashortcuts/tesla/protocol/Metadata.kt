package com.futureink.teslashortcuts.tesla.protocol

import java.io.ByteArrayOutputStream

/**
 * Tag-length-value serialization of authenticated metadata, a port of
 * internal/authentication/metadata.go from github.com/teslamotors/vehicle-command.
 */
internal class Metadata {
    private val out = ByteArrayOutputStream()
    private var last = -1

    fun add(tag: Int, value: ByteArray?) {
        require(tag >= last) { "metadata items must be added in increasing tag order" }
        if (value == null) return
        require(value.size <= 255) { "metadata field too long" }
        last = tag
        out.write(tag)
        out.write(value.size)
        out.write(value)
    }

    fun addUInt32(tag: Int, value: Long) = add(tag, uint32Bytes(value))

    /** Bytes that are fed to the hash/HMAC: the TLV items, TAG_END, then the message. */
    fun serialize(message: ByteArray = ByteArray(0)): ByteArray =
        out.toByteArray() + byteArrayOf(Tag.END.toByte()) + message

    object Tag {
        const val SIGNATURE_TYPE = 0
        const val DOMAIN = 1
        const val PERSONALIZATION = 2
        const val EPOCH = 3
        const val EXPIRES_AT = 4
        const val COUNTER = 5
        const val CHALLENGE = 6
        const val FLAGS = 7
        const val REQUEST_HASH = 8
        const val FAULT = 9
        const val END = 255
    }

    object SignatureType {
        const val HMAC = 6
        const val HMAC_PERSONALIZED = 8
        const val AES_GCM_RESPONSE = 9
    }
}
