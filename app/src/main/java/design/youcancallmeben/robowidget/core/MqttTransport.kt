package design.youcancallmeben.robowidget.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.eclipse.paho.mqttv5.client.IMqttToken
import org.eclipse.paho.mqttv5.client.MqttActionListener
import org.eclipse.paho.mqttv5.client.MqttAsyncClient
import org.eclipse.paho.mqttv5.client.MqttConnectionOptions
import org.eclipse.paho.mqttv5.client.MqttCallback
import org.eclipse.paho.mqttv5.client.MqttDisconnectResponse
import org.eclipse.paho.mqttv5.common.MqttMessage
import org.eclipse.paho.mqttv5.common.packet.MqttProperties
import org.eclipse.paho.mqttv5.client.persist.MemoryPersistence
import org.eclipse.paho.mqttv5.common.MqttException
import java.security.SecureRandom
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import javax.net.ssl.SSLSocketFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A final preflight refusal, before the actuation command reaches the wire. */
internal class SendRefused(val reason: String) : java.io.IOException(reason)

/** Runs the final check before the actuation command. */
fun interface PublishGuard {
    suspend fun publish(action: () -> Unit): Boolean

    companion object {
        val Allow = PublishGuard { action -> action(); true }
    }
}

internal interface MqttConnection {
    suspend fun connect()
    suspend fun subscribe(topic: String, onMessage: (ByteArray) -> Unit)
    fun publish(topic: String, bytes: ByteArray)
    fun abort()
}

/** One TLS session per action, including both requests of Play/Pause. */
class MqttTransport internal constructor(
    private val session: Session,
    private val open: () -> MqttConnection,
) {
    constructor(session: Session) : this(session, { PahoConnection(session) })

    internal constructor(session: Session, tls: SSLSocketFactory) : this(session, { PahoConnection(session, tls) })

    companion object {
        const val CONNECT_TIMEOUT_S = 10
        const val REPLY_TIMEOUT_MS = 10_000L
        const val STATUS_TIMEOUT_MS = 3_000L
        private val random = SecureRandom()

        fun mqttParams(session: Session): Triple<String, Int, String> {
            val uri = java.net.URI(session.mqttUrl)
            return Triple(requireNotNull(uri.host), if (uri.port == -1) 8883 else uri.port, "ssl")
        }

        fun hashedUsername(session: Session): String =
            Digests.md5Hex("${session.rriotU}:${session.rriotK}").substring(2, 10)

        fun hashedPassword(session: Session): String =
            Digests.md5Hex("${session.rriotS}:${session.rriotK}").substring(16)
    }

    private val username = hashedUsername(session)

    private fun interface Rpc {
        /** Null when the guard cancelled it, or no reply arrived in time. */
        suspend fun call(method: String, guard: PublishGuard, timeoutMs: Long, command: Boolean): Answer
    }

    private class Answer(val sent: Boolean, val reply: RpcCodec.Reply?)

    /** Send one command. */
    suspend fun exchange(method: String, guard: PublishGuard = PublishGuard.Allow): Outcome =
        session { rpc -> command(rpc, method, guard) }

    /** Play/Pause: one status read, then at most one command. */
    suspend fun playPause(guards: PlayPauseGuards = PlayPauseGuards()): Outcome = session { rpc ->
        // No reply, or one we cannot read, leaves the fields empty: that pauses.
        val status = try {
            (rpc.call("get_status", PublishGuard.Allow, STATUS_TIMEOUT_MS, false).reply as? RpcCodec.Reply.Data)?.result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val fields = status.orEmpty().mapNotNull { (key, value) ->
            (value as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()?.let { key to it }
        }.toMap()
        val justSent = guards.justSent()
        when (val choice = PlayPause.choose(fields, justSent)) {
            PlayPause.Choice.NothingRunning -> Outcome.Refused(UserMessages.NOTHING_RUNNING)
            PlayPause.Choice.Pause -> {
                guards.chose(Toggle.PAUSE)
                PlayPause.afterPause(command(rpc, "app_pause", guards.pause), fields, justSent)
            }
            is PlayPause.Choice.Resume -> if (guards.justPaused()) {
                guards.chose(Toggle.PAUSE)
                Outcome.Confirmed
            } else {
                guards.chose(Toggle.RESUME)
                command(rpc, choice.command, guards.resume)
            }
        }
    }

    private suspend fun command(rpc: Rpc, method: String, guard: PublishGuard): Outcome {
        val answer = rpc.call(method, guard, REPLY_TIMEOUT_MS, true)
        if (!answer.sent) return Outcome.Refused(UserMessages.NOT_SENT)
        return when (answer.reply) {
            is RpcCodec.Reply.Ok -> Outcome.Confirmed
            is RpcCodec.Reply.DeviceError, is RpcCodec.Reply.Unsupported -> Outcome.Refused(UserMessages.FAILED)
            else -> Outcome.Unconfirmed
        }
    }

    private suspend fun session(block: suspend (Rpc) -> Outcome): Outcome {
        val connection = try {
            open()
        } catch (_: Exception) {
            return Outcome.Refused(UserMessages.FAILED)
        }
        var pending: Pending? = null
        var commandStarted = false
        val scope = currentCoroutineContext()
        try {
            // Reserve room for the worker's outer 20 second deadline.
            return withTimeoutOrNull(19_000) {
                val ready = withTimeoutOrNull(CONNECT_TIMEOUT_S * 1_000L) {
                    connection.connect()
                    connection.subscribe("rr/m/o/${session.rriotU}/$username/${session.duid}") { bytes ->
                        val request = synchronized(connection) { pending } ?: return@subscribe
                        runCatching {
                            val frame = MqttFrames.parseFrame(session.localKey, bytes)
                            if (frame.protocol == MqttFrames.PROTOCOL_RPC_RESPONSE) {
                                val reply = RpcCodec.decodeReply(frame.payload)
                                if (reply.requestId == request.id) request.reply.complete(reply)
                            }
                        }
                    }
                    true
                }
                if (ready != true) return@withTimeoutOrNull Outcome.Refused(UserMessages.NO_INTERNET)

                block(Rpc { name, guard, timeoutMs, command ->
                    val request = Pending(10000 + random.nextInt(22768))
                    synchronized(connection) { pending = request }
                    val timestamp = System.currentTimeMillis() / 1000
                    val payload = RpcCodec.buildRequestPayload(name, request.id, timestamp)
                    val frame = MqttFrames.buildFrame(
                        session.localKey, 100000 + random.nextInt(900000), 10000 + random.nextInt(90000),
                        timestamp, MqttFrames.PROTOCOL_RPC_REQUEST, payload.toByteArray(),
                    )
                    val rpcScope = currentCoroutineContext()
                    val sent = guard.publish {
                        scope.ensureActive()
                        rpcScope.ensureActive()
                        connection.publish("rr/m/i/${session.rriotU}/$username/${session.duid}", frame)
                        if (command) commandStarted = true
                    }
                    Answer(sent, if (sent) withTimeoutOrNull(timeoutMs) { request.reply.await() } else null)
                })
            } ?: if (commandStarted) Outcome.Unconfirmed else Outcome.Refused(UserMessages.FAILED)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SendRefused) {
            return Outcome.Refused(e.reason)
        } catch (e: Exception) {
            return when {
                commandStarted -> Outcome.Unconfirmed
                generateSequence<Throwable>(e) { it.cause }.any {
                    it is MqttException && it.reasonCode in setOf(0x86, 0x87, 0x8c, 4, 5)
                } -> Outcome.Refused(UserMessages.LOG_IN)
                generateSequence<Throwable>(e) { it.cause }.any {
                    it is java.net.UnknownHostException || it is SocketException ||
                        it is java.net.SocketTimeoutException || it is java.io.EOFException ||
                        it is MqttException && it.reasonCode in setOf(32000, 32103, 32104, 32109)
                } -> Outcome.Refused(UserMessages.NO_INTERNET)
                else -> Outcome.Refused(UserMessages.FAILED)
            }
        } finally {
            connection.abort()
        }
    }

    private class Pending(val id: Int, val reply: CompletableDeferred<RpcCodec.Reply> = CompletableDeferred())
}

private class PahoConnection(session: Session, tls: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory) : MqttConnection {
    private val address = MqttTransport.mqttParams(session)
    private val client = MqttAsyncClient("ssl://${address.first}:${address.second}", "rw" + Digests.randomAlnum(8), MemoryPersistence())
    private val sockets = AbortableTlsSockets(tls)
    private val options = MqttConnectionOptions().apply {
        socketFactory = sockets
        isCleanStart = true
        isAutomaticReconnect = false
        isHttpsHostnameVerificationEnabled = true
        connectionTimeout = MqttTransport.CONNECT_TIMEOUT_S
        userName = MqttTransport.hashedUsername(session)
        password = MqttTransport.hashedPassword(session).toByteArray()
    }

    @Volatile private var receive: ((ByteArray) -> Unit)? = null

    init {
        client.setCallback(object : MqttCallback {
            override fun messageArrived(topic: String, message: MqttMessage) { receive?.invoke(message.payload) }
            override fun disconnected(response: MqttDisconnectResponse?) = Unit
            override fun mqttErrorOccurred(error: MqttException?) = Unit
            override fun deliveryComplete(token: IMqttToken?) = Unit
            override fun connectComplete(reconnect: Boolean, serverURI: String?) = Unit
            override fun authPacketArrived(reasonCode: Int, properties: MqttProperties?) = Unit
        })
    }

    override suspend fun connect() = awaitAck { client.connect(options, null, it) }

    override suspend fun subscribe(topic: String, onMessage: (ByteArray) -> Unit) {
        receive = onMessage
        // Paho 1.2.5's per-subscription listener overload dereferences subscription properties.
        awaitAck { client.subscribe(topic, 0, null, it) }
    }

    override fun publish(topic: String, bytes: ByteArray) {
        client.publish(topic, MqttMessage(bytes).apply { qos = 0; isRetained = false })
    }

    override fun abort() {
        sockets.abort()
        runCatching { client.disconnectForcibly(0, 0, false) }
        runCatching { client.close(true) }
    }

    private suspend fun awaitAck(start: (MqttActionListener) -> IMqttToken): Unit =
        suspendCancellableCoroutine { continuation ->
            start(object : MqttActionListener {
                override fun onSuccess(token: IMqttToken) {
                    val error = token.reasonCodes?.firstOrNull { it >= 0x80 }
                    if (error == null) continuation.resume(Unit)
                    else continuation.resumeWithException(MqttException(error))
                }
                override fun onFailure(token: IMqttToken?, failure: Throwable) {
                    continuation.resumeWithException(failure)
                }
            })
        }
}


// Paho owns the network thread. Closing its socket also interrupts a TLS handshake
// that is still in progress when the coroutine times out or is cancelled.
private class AbortableTlsSockets(private val factory: SSLSocketFactory) : SSLSocketFactory() {
    private var socket: Socket? = null
    private var closed = false

    @Synchronized
    override fun createSocket(): Socket {
        if (closed) throw SocketException("Connection already cancelled")
        return factory.createSocket().also { socket = it }
    }

    @Synchronized
    fun abort() {
        closed = true
        runCatching { socket?.close() }
    }

    override fun getDefaultCipherSuites(): Array<String> = factory.defaultCipherSuites
    override fun getSupportedCipherSuites(): Array<String> = factory.supportedCipherSuites

    // Paho opens an unconnected socket and applies its own connect timeout.
    override fun createSocket(host: String, port: Int): Socket = unsupported()
    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket = unsupported()
    override fun createSocket(host: InetAddress, port: Int): Socket = unsupported()
    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket = unsupported()
    override fun createSocket(socket: Socket, host: String, port: Int, autoClose: Boolean): Socket = unsupported()

    private fun unsupported(): Nothing = throw SocketException("Expected unconnected TLS socket")
}
