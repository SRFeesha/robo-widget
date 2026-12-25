package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.*
import org.eclipse.paho.mqttv5.common.MqttException
import org.junit.Assert.*
import org.junit.Test

internal fun okReply(id: Int) = buildJsonObject {
    put("id", id)
    put("result", "ok")
}

internal class FakeMqtt(private val reply: (String, Int) -> JsonObject? = { _, id -> okReply(id) }) : MqttConnection {
    val commands = mutableListOf<String>()
    val events = mutableListOf<String>()
    var connection: suspend () -> Unit = {}
    var subscription: suspend () -> Unit = {}
    var replyWithWrongId = false
    private lateinit var listener: (ByteArray) -> Unit

    override suspend fun connect() {
        events += "connect"
        connection()
    }

    override suspend fun subscribe(topic: String, onMessage: (ByteArray) -> Unit) {
        events += topic
        subscription()
        listener = onMessage
    }

    override fun publish(topic: String, bytes: ByteArray) {
        events += topic
        val session = fixtureSession()
        val frame = MqttFrames.parseFrame(session.localKey, bytes)
        assertTrue(frame.seq in 100000..999999)
        assertTrue(frame.random in 10000..99999)
        val outer = Json.parseToJsonElement(frame.payload.decodeToString()).jsonObject
        val rpc = Json.parseToJsonElement(outer.getValue("dps").jsonObject.getValue("101").jsonPrimitive.content).jsonObject
        val method = rpc.getValue("method").jsonPrimitive.content
        val id = rpc.getValue("id").jsonPrimitive.int
        commands += method
        val response = if (replyWithWrongId) okReply(id + 1) else reply(method, id)
        if (response != null) {
            val payload = buildJsonObject { put("dps", buildJsonObject { put("102", response.toString()) }) }
            listener(MqttFrames.buildFrame(session.localKey, 123456, 12345, 1700000000, 102, payload.toString().toByteArray()))
        }
    }

    override fun abort() { events += "abort" }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MqttExchangeTest {
    @Test fun subscribesBeforePublishingToCorrectTopics() = runTest {
        val broker = FakeMqtt()
        assertEquals(Outcome.Confirmed, MqttTransport(fixtureSession()) { broker }.exchange("app_pause"))
        assertEquals(listOf("connect", "rr/m/o/testUser/2657fcd1/fixture", "rr/m/i/testUser/2657fcd1/fixture", "abort"), broker.events)
    }

    @Test fun ignoresOtherIdsAndReportsReplyTimeout() = runTest {
        val broker = FakeMqtt().apply { replyWithWrongId = true }
        assertEquals(Outcome.Unconfirmed, MqttTransport(fixtureSession()) { broker }.exchange("app_charge"))
        assertEquals(10_000L, currentTime)
        assertEquals(listOf("app_charge"), broker.commands)
    }

    @Test fun stalledConnectRefusesAndAbortsWithinLimit() = runTest {
        val broker = FakeMqtt().apply { connection = { awaitCancellation() } }
        assertEquals(Outcome.Refused("No internet"), MqttTransport(fixtureSession()) { broker }.exchange("app_pause"))
        assertEquals(10_000L, currentTime)
        assertTrue(broker.commands.isEmpty())
        assertEquals("abort", broker.events.last())
    }

    @Test fun authRefusalAsksForLogin() = runTest {
        val broker = FakeMqtt().apply { connection = { throw MqttException(0x87) } }
        assertEquals(Outcome.Refused("Log in"), MqttTransport(fixtureSession()) { broker }.exchange("app_pause"))
        assertTrue(broker.commands.isEmpty())
    }

    @Test fun subscribeFailureDoesNotPublish() = runTest {
        val broker = FakeMqtt().apply { subscription = { throw java.net.SocketException() } }
        assertEquals(Outcome.Refused("No internet"), MqttTransport(fixtureSession()) { broker }.exchange("app_charge"))
        assertTrue(broker.commands.isEmpty())
    }

    @Test fun unexpectedPrePublishExceptionIsNotANetworkFailure() = runTest {
        val broker = FakeMqtt().apply { subscription = { error("fixture bug") } }
        assertEquals(Outcome.Refused("Failed"), MqttTransport(fixtureSession()) { broker }.exchange("app_charge"))
        assertTrue(broker.commands.isEmpty())
    }

    @Test fun cancellationAbortsBeforePublish() = runTest {
        val subscribed = CompletableDeferred<Unit>()
        val broker = FakeMqtt().apply { subscription = { subscribed.complete(Unit); awaitCancellation() } }
        val job = launch { MqttTransport(fixtureSession()) { broker }.exchange("app_pause") }
        subscribed.await()
        job.cancelAndJoin()
        assertEquals("abort", broker.events.last())
        assertTrue(broker.commands.isEmpty())
    }

    @Test fun cancelsTheRealPahoSocketDuringStalledTlsHandshake() = runBlocking {
        java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { server ->
            server.soTimeout = 5_000
            val target = fixtureSession().copy(mqttUrl = "ssl://localhost:${server.localPort}")
            val send = launch { MqttTransport(target).exchange("app_pause") }
            withContext(Dispatchers.IO) { server.accept() }.use { socket ->
                socket.soTimeout = 4_000
                // The client is inside the TLS handshake. The local fixture never replies.
                assertEquals(22, withContext(Dispatchers.IO) { socket.getInputStream().read() })
                withTimeout(3_000) { send.cancelAndJoin() }
                val drained = withContext(Dispatchers.IO) { socket.getInputStream().readBytes() }
                assertTrue(drained.isNotEmpty())
            }
            assertTrue(send.isCancelled)
        }
    }

    @Test fun silentStatusReadStillPausesWithOneCommand() = runTest {
        val broker = FakeMqtt { method, id -> if (method == "get_status") null else okReply(id) }
        assertEquals(Outcome.Confirmed, MqttTransport(fixtureSession()) { broker }.playPause())
        assertEquals(3_000L, currentTime)
        assertEquals(listOf("get_status", "app_pause"), broker.commands)
    }

    @Test fun unclearCurrentIdIsUnconfirmedButUnknownMethodIsRefused() = runTest {
        for ((reply, outcome) in listOf("other" to Outcome.Unconfirmed, "unknown_method" to Outcome.Refused("Failed"))) {
            val broker = FakeMqtt { _, id -> buildJsonObject { put("id", id); put("result", reply) } }
            assertEquals(outcome, MqttTransport(fixtureSession()) { broker }.exchange("app_pause"))
        }
    }
}
