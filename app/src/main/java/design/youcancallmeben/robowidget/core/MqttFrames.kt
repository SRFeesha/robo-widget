package design.youcancallmeben.robowidget.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * Roborock MQTT frame codec, ported from python-roborock's protocol.py
 * (Apache-2.0). Frame layout (all integers big-endian):
 *
 *   version(3 bytes, "1.0") | seq u32 | random u32 | timestamp u32
 *   | protocol u16 | payload length u16 | AES-128-ECB payload | crc32 u32
 *
 * The crc32 covers every byte before it. The AES key is
 * md5(scrambledTimestamp + localKey + SALT).
 */
object MqttFrames {
    const val PROTOCOL_RPC_REQUEST = 101
    const val PROTOCOL_RPC_RESPONSE = 102
    private const val SALT = "TXdfu\$jyZ#TZHsg4"
    private const val VERSION = "1.0"

    /** python Utils.encode_timestamp: hex of the timestamp, chars reordered. */
    fun encodeTimestamp(timestamp: Long): String {
        val hex = timestamp.toString(16).padStart(8, '0')
        return intArrayOf(5, 6, 3, 7, 1, 2, 0, 4).joinToString("") { hex[it].toString() }
    }

    fun token(localKey: String, timestamp: Long): ByteArray =
        Digests.md5((encodeTimestamp(timestamp) + localKey + SALT).toByteArray(Charsets.UTF_8))

    fun buildFrame(
        localKey: String,
        seq: Int,
        random: Int,
        timestamp: Long,
        protocol: Int,
        payload: ByteArray,
    ): ByteArray {
        val body = ByteBuffer.allocate(17)
        body.put(VERSION.toByteArray(Charsets.US_ASCII))
        body.putInt(seq)
        body.putInt(random)
        body.putInt(timestamp.toInt())
        body.putShort(protocol.toShort())
        val bodyBytes = body.array()

        val encrypted = aesEcb(token(localKey, timestamp), payload, encrypt = true)
        val frame = ByteBuffer.allocate(bodyBytes.size + 2 + encrypted.size + 4)
        frame.put(bodyBytes)
        frame.putShort(encrypted.size.toShort())
        frame.put(encrypted)
        frame.putInt(crc32(frame.array(), 0, bodyBytes.size + 2 + encrypted.size).toInt())
        return frame.array()
    }

    class Frame(
        val seq: Int,
        val random: Int,
        val timestamp: Long,
        val protocol: Int,
        val payload: ByteArray,
    )

    /** Parse and decrypt one frame. Throws on bad checksum or bad padding. */
    fun parseFrame(localKey: String, data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Frame {
        require(length >= 23) { "frame too short" }
        val version = String(data, offset, 3, Charsets.US_ASCII)
        require(version == VERSION) { "unsupported version $version" }
        val buf = ByteBuffer.wrap(data, offset, length).slice()
        buf.position(3)
        val seq = buf.int
        val random = buf.int
        val timestamp = buf.int.toLong() and 0xFFFFFFFFL
        val protocol = buf.short.toInt() and 0xFFFF
        val payloadLen = buf.short.toInt() and 0xFFFF
        require(19 + payloadLen + 4 <= length) { "frame length mismatch" }
        val payload = ByteArray(payloadLen)
        buf.get(payload)
        val crcRead = buf.int
        val crcCalc = crc32(data, offset, 19 + payloadLen).toInt()
        require(crcRead == crcCalc) { "bad checksum" }
        val plain = aesEcb(token(localKey, timestamp), payload, encrypt = false)
        return Frame(seq, random, timestamp, protocol, plain)
    }

    private fun crc32(data: ByteArray, offset: Int, length: Int): Long {
        val crc = CRC32()
        crc.update(data, offset, length)
        return crc.value
    }

    private fun aesEcb(key: ByteArray, data: ByteArray, encrypt: Boolean): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
        return if (encrypt) {
            cipher.doFinal(pkcs7Pad(data))
        } else {
            pkcs7Unpad(cipher.doFinal(data))
        }
    }

    private fun pkcs7Pad(data: ByteArray): ByteArray {
        val pad = 16 - (data.size % 16)
        return data + ByteArray(pad) { pad.toByte() }
    }

    private fun pkcs7Unpad(data: ByteArray): ByteArray {
        require(data.isNotEmpty()) { "empty payload" }
        val pad = data.last().toInt() and 0xFF
        require(pad in 1..16 && pad <= data.size) { "bad padding" }
        for (i in data.size - pad until data.size) {
            require(data[i].toInt() and 0xFF == pad) { "bad padding" }
        }
        return data.copyOfRange(0, data.size - pad)
    }
}
