package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress

class PahoLoopbackTest {
    @Test fun realPahoConnectsSubscribesAndConfirmsPublish() = runBlocking {
        val cert = HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").build()
        val serverTls = HandshakeCertificates.Builder().heldCertificate(cert).build()
        val clientTls = HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        serverTls.sslContext().serverSocketFactory.createServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 5_000
            val session = fixtureSession().copy(mqttUrl = "ssl://localhost:${server.localPort}")
            supervisorScope {
                val broker = async(Dispatchers.IO) {
                    server.accept().use { socket ->
                        socket.soTimeout = 5_000
                        val input = DataInputStream(socket.getInputStream())
                        val output = DataOutputStream(socket.getOutputStream())
                        assertEquals(0x10, input.packet().first)
                        output.packet(0x20, byteArrayOf(0, 0, 0))
                        val (type, subscription) = input.packet()
                        assertEquals(0x82, type)
                        val sub = DataInputStream(subscription.inputStream())
                        val packetId = sub.readUnsignedShort()
                        assertEquals(0, sub.readUnsignedByte()) // No MQTT properties.
                        assertEquals("rr/m/o/testUser/2657fcd1/fixture", sub.readUTF())
                        output.packet(0x90, byteArrayOf((packetId shr 8).toByte(), packetId.toByte(), 0, 0))
                        val (publishedType, published) = input.packet()
                        assertEquals(0x30, publishedType)
                        val payload = DataInputStream(published.inputStream())
                        assertEquals("rr/m/i/testUser/2657fcd1/fixture", payload.readUTF())
                        assertEquals(0, payload.readUnsignedByte())
                        val frame = MqttFrames.parseFrame(session.localKey, payload.readBytes())
                        val request = Json.parseToJsonElement(frame.payload.decodeToString()).jsonObject
                        val rpc = Json.parseToJsonElement(request.getValue("dps").jsonObject.getValue("101").jsonPrimitive.content).jsonObject
                        assertEquals("app_pause", rpc.getValue("method").jsonPrimitive.content)
                        val reply = buildJsonObject { put("dps", buildJsonObject { put("102", okReply(rpc.getValue("id").jsonPrimitive.int).toString()) }) }
                        val bytes = MqttFrames.buildFrame(session.localKey, 123456, 12345, 1700000000, 102, reply.toString().toByteArray())
                        val response = java.io.ByteArrayOutputStream().apply {
                            DataOutputStream(this).apply {
                                writeUTF("rr/m/o/testUser/2657fcd1/fixture")
                                writeByte(0)
                                write(bytes)
                            }
                        }
                        output.packet(0x30, response.toByteArray())
                        // Stay connected until the client hangs up, or Paho may drop the reply unread.
                        runCatching { while (input.read() >= 0) Unit }
                        Unit
                    }
                }
                assertEquals(Outcome.Confirmed, MqttTransport(session, clientTls.sslSocketFactory()).exchange("app_pause"))
                broker.await()
            }
        }
    }
}

internal fun DataInputStream.packet(): Pair<Int, ByteArray> {
    val type = readUnsignedByte()
    var size = 0
    for (shift in 0..21 step 7) {
        val value = readUnsignedByte()
        size += (value and 127) shl shift
        if (value < 128) return type to ByteArray(size).also { readFully(it) }
    }
    error("Invalid loopback packet length")
}

internal fun DataOutputStream.packet(type: Int, bytes: ByteArray) {
    writeByte(type)
    var size = bytes.size
    do {
        val digit = size and 127
        size = size ushr 7
        writeByte(if (size == 0) digit else digit or 128)
    } while (size != 0)
    write(bytes)
    flush()
}
