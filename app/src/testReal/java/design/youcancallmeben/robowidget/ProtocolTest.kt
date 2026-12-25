package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.*
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

internal fun fixtureSession() = Session(
    "", "fixture", "testUser", "testSession", "testHmacKey", "testK",
    "https://fixture.invalid", "ssl://mqtt.example.com:8883",
    duid = "fixture", localKey = "0123456789abcdef", deviceName = "Fixture"
)

class ProtocolTest {
    private val vectors = Json.parseToJsonElement(
        checkNotNull(javaClass.getResourceAsStream("/mqtt_vectors.json")).bufferedReader().use { it.readText() }
    ).jsonObject

    @Test fun hawkVectors() {
        val expected = mapOf(
            "/user/scene/78/execute" to "7cWcW6WyIYgMpTtwb3UGONC+KS/DPB7mV6fNq4dNwnQ=",
            "/user/scene/device/d1" to "b0l7SkLpAJm2f+7Fnq1BFyNDweY4SfglnzAz3gz1CX4=",
            "/v3/user/homes/1" to "1cAbR9rZrwHOYS9DsAujEnbdfkhn8dxU1iMEC6d3kCU=",
        )
        expected.forEach { (path, mac) ->
            assertEquals(mac, Hawk.mac("testUser", "testSession", "testHmacKey", 1700000000, "abcdEFGH", path))
        }
    }

    @Test fun installClientIdVector() {
        assertEquals("h2lxej8U/wdFS80mEweypg==", ClientId.headerClientId("test" + "@" + "example.com", "fixedDeviceId"))
    }

    @Test fun mqttCredentials() {
        val mqtt = vectors.getValue("mqtt").jsonObject
        val session = fixtureSession().copy(mqttUrl = mqtt.string("url"))
        assertEquals(Triple(mqtt.string("host"), mqtt.number("port"), "ssl"), MqttTransport.mqttParams(session))
        assertEquals(mqtt.string("username"), MqttTransport.hashedUsername(session))
        assertEquals(mqtt.string("password"), MqttTransport.hashedPassword(session))
    }

    @Test fun requestFramesMatchByteForByte() {
        vectors.getValue("requests").jsonArray.forEach {
            val vector = it.jsonObject
            val ts = vector.number("timestamp").toLong()
            val payload = RpcCodec.buildRequestPayload(vector.string("method"), vector.number("requestId"), ts)
            assertEquals(vector.string("payload"), payload)
            assertArrayEquals(vector.string("frameHex").hexToByteArray(), MqttFrames.buildFrame(
                vectors.string("localKey"), vector.number("seq"), vector.number("random"), ts,
                vector.number("protocol"), payload.toByteArray(),
            ))
        }
    }

    @Test fun replyFramesDecode() {
        val replies = vectors.getValue("responses").jsonArray.associate { value ->
            val vector = value.jsonObject
            val frame = MqttFrames.parseFrame(vectors.string("localKey"), vector.string("frameHex").hexToByteArray())
            assertEquals(102, frame.protocol)
            vector.string("name") to RpcCodec.decodeReply(frame.payload)
        }
        assertEquals(RpcCodec.Reply.Ok(12345), replies["ok"])
        assertEquals(10, (replies["status"] as RpcCodec.Reply.Data).result.number("state"))
        assertEquals(-10007, (replies["error"] as RpcCodec.Reply.DeviceError).code)
        assertEquals(RpcCodec.Reply.Unsupported(12345), replies["unknown_method"])
    }

    @Test fun badChecksumRejected() {
        val frame = vectors.getValue("responses").jsonArray.first().jsonObject.string("frameHex").hexToByteArray()
        frame[frame.lastIndex] = (frame.last().toInt() xor 1).toByte()
        val failure = assertThrows(IllegalArgumentException::class.java) {
            MqttFrames.parseFrame(vectors.string("localKey"), frame)
        }
        assertEquals("bad checksum", failure.message)
    }

    @Test fun resumeOnlyContinuesACertainPausedJob() {
        val cases = listOf(
            Triple(2, 3, 0) to PlayPause.Choice.Resume("resume_segment_clean"),
            Triple(3, 2, 0) to PlayPause.Choice.Resume("resume_zoned_clean"),
            Triple(10, 1, 0) to PlayPause.Choice.Resume("app_start"),
            Triple(10, 0, 1) to PlayPause.Choice.Resume("app_charge"),
            Triple(8, 3, 0) to PlayPause.Choice.Pause,
            Triple(100, 1, 1) to PlayPause.Choice.Pause,
            Triple(5, 1, 0) to PlayPause.Choice.Pause,
            Triple(6, 3, 1) to PlayPause.Choice.Pause,
            Triple(10, 0, 0) to PlayPause.Choice.NothingRunning,
            Triple(2, 4, 0) to PlayPause.Choice.Pause,
        )
        for ((status, expected) in cases) {
            val fields = mapOf("state" to status.first, "in_cleaning" to status.second, "in_returning" to status.third)
            assertEquals("$status", expected, PlayPause.choose(fields))
        }
        assertEquals(PlayPause.Choice.Pause, PlayPause.choose(emptyMap()))
    }
}

private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content
private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.int
