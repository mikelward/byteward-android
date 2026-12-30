package com.bitwarden.network.service

import com.bitwarden.network.model.NotificationHubEvent
import com.bitwarden.network.provider.CookieProvider
import com.bitwarden.network.provider.TokenProvider
import com.bitwarden.network.util.HEADER_KEY_AUTHORIZATION
import com.bitwarden.network.util.HEADER_VALUE_BEARER_PREFIX
import com.bitwarden.network.util.readMessagePack
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import timber.log.Timber
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val HEADER_KEY_COOKIE: String = "Cookie"
private const val WEB_SOCKET_NORMAL_CLOSURE: Int = 1000

/**
 * Ends each part of the handshake.
 */
private const val RECORD_SEPARATOR: Byte = 0x1e

/**
 * Bitwarden's server also takes JSON, but Vaultwarden takes only MessagePack.
 */
private const val HANDSHAKE_REQUEST: String = "{\"protocol\":\"messagepack\",\"version\":1}\u001e"

private const val MESSAGE_TYPE_INVOCATION: Int = 1
private const val MESSAGE_TYPE_PING: Int = 6
private const val MESSAGE_TYPE_CLOSE: Int = 7
private const val INVOCATION_TARGET_INDEX: Int = 3
private const val INVOCATION_ARGUMENTS_INDEX: Int = 4
private const val RECEIVE_MESSAGE_TARGET: String = "ReceiveMessage"

private const val LENGTH_PREFIX_MAX_BYTES: Int = 5
private const val LENGTH_PREFIX_VALUE_BITS: Int = 7
private const val LENGTH_PREFIX_VALUE_MASK: Long = 0x7f
private const val LENGTH_PREFIX_MORE_FLAG: Int = 0x80

/**
 * An array holding only [MESSAGE_TYPE_PING], after its length.
 */
@Suppress("MagicNumber")
private val PING_MESSAGE: ByteString =
    byteArrayOf(0x02, 0x91.toByte(), MESSAGE_TYPE_PING.toByte()).toByteString()

/**
 * The default [NotificationHubService].
 *
 * The server uses SignalR. This implements the small part of its
 * [protocol](https://github.com/dotnet/aspnetcore/blob/main/src/SignalR/docs/specs/HubProtocol.md)
 * needed to receive notifications, because the official Java client would add several large
 * libraries.
 *
 * @property pingInterval How often to tell the server that the app is still connected. The server
 * disconnects apps it hasn't heard from for 30 seconds.
 * @property serverTimeout How long the server can be silent before the connection counts as lost.
 * The server sends something at least every 15 seconds.
 */
internal class NotificationHubServiceImpl(
    private val okHttpClient: OkHttpClient,
    private val tokenProvider: TokenProvider,
    private val cookieProvider: CookieProvider,
    private val pingInterval: Duration = 15.seconds,
    private val serverTimeout: Duration = 30.seconds,
) : NotificationHubService {
    override fun connect(
        userId: String,
        notificationsUrl: String,
    ): Flow<NotificationHubEvent> = flow {
        val request = createRequest(userId = userId, notificationsUrl = notificationsUrl)
        val listener = FrameListener()
        val webSocket = okHttpClient.newWebSocket(request = request, listener = listener)
        try {
            webSocket.send(HANDSHAKE_REQUEST)
            var data = listener.receive() ?: throw IOException("Closed during the handshake")
            // Messages can follow the handshake in the same frame.
            data = data.requireHandshakeResponse()
            emit(NotificationHubEvent.Connected)
            coroutineScope {
                val pingJob = launch {
                    while (isActive) {
                        delay(pingInterval)
                        webSocket.send(PING_MESSAGE)
                    }
                }
                var isOpen = true
                while (isOpen) {
                    data.splitMessages().forEach { message ->
                        if (isOpen) {
                            isOpen = message.typeOrNull != MESSAGE_TYPE_CLOSE
                            message.toNotificationOrNull()?.let { emit(it) }
                        }
                    }
                    if (isOpen) data = listener.receive() ?: break
                }
                pingJob.cancel()
            }
        } finally {
            webSocket.cancel()
        }
    }

    private fun createRequest(userId: String, notificationsUrl: String): Request {
        val url = "$notificationsUrl/hub".toHttpUrlOrNull()
            ?: throw IOException("Invalid address for live notifications")
        val accessToken = tokenProvider.getAccessToken(userId = userId)
            ?: throw IOException("No access token for live notifications")
        val cookies = cookieProvider
            .getCookies(hostname = url.host)
            .joinToString(separator = "; ") { "${it.name}=${it.value}" }
        return Request
            .Builder()
            .url(url)
            // The header keeps the token out of the address, which servers often log.
            .header(HEADER_KEY_AUTHORIZATION, "$HEADER_VALUE_BEARER_PREFIX$accessToken")
            .apply { if (cookies.isNotEmpty()) header(HEADER_KEY_COOKIE, cookies) }
            .build()
    }

    /**
     * Returns the next frame, or `null` if the server ended the connection.
     */
    private suspend fun FrameListener.receive(): ByteString? {
        val result = withTimeoutOrNull(serverTimeout) { frames.receiveCatching() }
            ?: throw IOException("The server stopped responding")
        result.exceptionOrNull()?.let { throw it }
        return result.getOrNull()
    }
}

/**
 * Passes on what arrives over a [WebSocket]. The channel fails if the connection does.
 */
private class FrameListener : WebSocketListener() {
    val frames: Channel<ByteString> = Channel(capacity = Channel.UNLIMITED)

    override fun onMessage(webSocket: WebSocket, text: String) {
        frames.trySend(text.encodeUtf8())
    }

    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        frames.trySend(bytes)
    }

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        webSocket.close(code = WEB_SOCKET_NORMAL_CLOSURE, reason = null)
        frames.close()
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        frames.close(cause = t as? IOException ?: IOException(t))
    }
}

/**
 * Checks that the server accepted the handshake, and returns what came after it.
 */
@Suppress("ThrowsCount")
private fun ByteString.requireHandshakeResponse(): ByteString {
    val end = indexOf(byteArrayOf(RECORD_SEPARATOR))
    if (end < 0) throw IOException("The server didn't answer the handshake")
    val response = try {
        Json.parseToJsonElement(substring(endIndex = end).utf8())
    } catch (e: SerializationException) {
        throw IOException("The server's answer to the handshake isn't valid", e)
    }
    if (response !is JsonObject || "error" in response) {
        throw IOException("The server refused the handshake")
    }
    return substring(beginIndex = end + 1)
}

/**
 * Splits a frame into its messages, each of which follows its length. A message that can't be read
 * is left out.
 */
private fun ByteString.splitMessages(): List<JsonArray> {
    val buffer = Buffer().write(this)
    return buildList {
        while (!buffer.exhausted()) {
            val message = buffer.readByteString(byteCount = buffer.readLengthPrefix())
            try {
                (message.readMessagePack() as? JsonArray)?.let { add(it) }
            } catch (e: IOException) {
                Timber.w(e, "Skipped a live notification that can't be read")
            }
        }
    }
}

private fun Buffer.readLengthPrefix(): Long {
    var length = 0L
    repeat(times = LENGTH_PREFIX_MAX_BYTES) { index ->
        val byte = readByte().toInt()
        length = length or
            ((byte.toLong() and LENGTH_PREFIX_VALUE_MASK) shl (index * LENGTH_PREFIX_VALUE_BITS))
        if (byte and LENGTH_PREFIX_MORE_FLAG == 0) return length
    }
    throw IOException("The length of a live notification isn't valid")
}

private val JsonArray.typeOrNull: Int?
    get() = (firstOrNull() as? JsonPrimitive)?.intOrNull

private fun JsonArray.toNotificationOrNull(): NotificationHubEvent.Notification? {
    if (typeOrNull != MESSAGE_TYPE_INVOCATION) return null
    val target = (getOrNull(INVOCATION_TARGET_INDEX) as? JsonPrimitive)?.contentOrNull
    if (target != RECEIVE_MESSAGE_TARGET) return null
    val notification = (getOrNull(INVOCATION_ARGUMENTS_INDEX) as? JsonArray)
        ?.firstOrNull() as? JsonObject
        ?: return null
    return NotificationHubEvent.Notification(
        type = (notification.getIgnoringCase("type") as? JsonPrimitive)?.intOrNull ?: return null,
        payload = notification.getIgnoringCase("payload") as? JsonObject ?: return null,
        contextId = (notification.getIgnoringCase("contextId") as? JsonPrimitive)?.contentOrNull,
    )
}

/**
 * Servers differ in whether names start with a capital letter.
 */
private fun JsonObject.getIgnoringCase(name: String): JsonElement? =
    entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
