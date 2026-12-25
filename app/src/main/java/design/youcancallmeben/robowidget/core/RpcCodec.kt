package design.youcancallmeben.robowidget.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * RPC request/response payloads for protocol-1.0 vacuums over MQTT, ported from
 * python-roborock's protocols/v1_protocol.py (Apache-2.0).
 *
 * Request payload:  {"dps":{"101":"{\"id\":N,\"method\":\"m\",\"params\":[]}"},"t":T}
 * Response payload: {"dps":{"102":"{\"id\":N,\"result\":...}"}} (decrypted frame body)
 */
object RpcCodec {
    val json = Json { ignoreUnknownKeys = true }

    fun buildRequestPayload(method: String, requestId: Int, timestamp: Long): String {
        val inner = buildJsonObject {
            put("id", requestId)
            put("method", method)
            put("params", JsonArray(emptyList()))
        }
        return buildJsonObject {
            put("dps", buildJsonObject { put("101", json.encodeToString(JsonObject.serializer(), inner)) })
            put("t", timestamp)
        }.toString()
    }

    sealed interface Reply {
        val requestId: Int?

        /** The vacuum answered ok with our request id. */
        data class Ok(override val requestId: Int) : Reply

        /** A data reply (e.g. get_status). */
        data class Data(override val requestId: Int, val result: JsonObject) : Reply

        /** A device-side refusal with an error code. */
        data class DeviceError(override val requestId: Int?, val code: Int, val message: String) : Reply

        /** Anything we cannot make sense of (unknown_method, odd shapes). */
        data class Unclear(override val requestId: Int?) : Reply
        data class Unsupported(override val requestId: Int?) : Reply
    }

    /** Decode the decrypted payload of a protocol-102 frame. */
    fun decodeReply(payload: ByteArray): Reply {
        val root = runCatching { json.parseToJsonElement(payload.toString(Charsets.UTF_8)).jsonObject }
            .getOrElse { return Reply.Unclear(null) }
        val dps = root["dps"]?.let { runCatching { it.jsonObject }.getOrNull() } ?: return Reply.Unclear(null)
        val raw = (dps["102"] as? JsonPrimitive)?.contentOrNull ?: return Reply.Unclear(null)
        val inner = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrElse { return Reply.Unclear(null) }
        val id = inner["id"]?.let { runCatching { it.jsonPrimitive.int }.getOrNull() }
        val error = inner["error"]?.let { runCatching { it.jsonObject }.getOrNull() }
        if (error != null) {
            val code = error["code"]?.let { runCatching { it.jsonPrimitive.int }.getOrNull() } ?: 0
            val message = error["message"]?.jsonPrimitive?.content ?: ""
            return Reply.DeviceError(id, code, message)
        }
        val result = inner["result"]
        return when (val resultEl = if (result is JsonArray) result.singleOrNull() else result) {
            null -> Reply.Unclear(id)
            is JsonObject -> Reply.Data(id ?: return Reply.Unclear(null), resultEl)
            is JsonPrimitive -> when (resultEl.contentOrNull) {
                "ok" -> Reply.Ok(id ?: return Reply.Unclear(null))
                "unknown_method" -> Reply.Unsupported(id)
                else -> Reply.Unclear(id)
            }
            else -> Reply.Unclear(id)
        }
    }
}
