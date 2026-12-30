package com.bitwarden.network.service

import com.bitwarden.network.model.NetworkCookie
import com.bitwarden.network.model.NotificationHubEvent
import com.bitwarden.network.provider.CookieProvider
import com.bitwarden.network.provider.TokenProvider
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val USER_ID: String = "user-1"
private const val HANDSHAKE_REQUEST: String = "{\"protocol\":\"messagepack\",\"version\":1}\u001e"
private val HANDSHAKE_RESPONSE: ByteString = "{}\u001e".encodeUtf8()
private val PING: ByteString = "029106".decodeHex()
private val CLOSE: ByteString = "039207c0".decodeHex()

class NotificationHubServiceTest {
    private val server = MockWebServer()
    private val okHttpClient = OkHttpClient
        .Builder()
        .followRedirects(followRedirects = false)
        .build()
    private val tokenProvider: TokenProvider = mockk {
        every { getAccessToken(userId = USER_ID) } returns "token"
    }
    private val cookieProvider: CookieProvider = mockk {
        every { getCookies(hostname = any()) } returns emptyList()
    }

    /**
     * What the app sent to the server.
     */
    private val received = LinkedBlockingQueue<ByteString>()

    @BeforeEach
    fun setUp() {
        server.start()
    }

    @AfterEach
    fun tearDown() {
        okHttpClient.dispatcher.cancelAll()
        server.shutdown()
        okHttpClient.dispatcher.executorService.shutdown()
    }

    @Test
    fun `connect should send the token in a header and emit what the server sends`() {
        enqueueWebSocket(
            onHandshake = {
                it.send(HANDSHAKE_RESPONSE)
                it.send(notificationMessage(type = 0, id = "cipher-1"))
                it.send(CLOSE)
            },
        )

        val events = connect()

        assertEquals(
            listOf(
                NotificationHubEvent.Connected,
                notification(type = 0, id = "cipher-1"),
            ),
            events,
        )
        val request = server.takeRequest()
        assertEquals("/notifications/hub", request.path)
        assertEquals("Bearer token", request.getHeader("Authorization"))
        assertNull(request.getHeader("Cookie"))
        assertEquals(HANDSHAKE_REQUEST.encodeUtf8(), received.poll(5, TimeUnit.SECONDS))
    }

    @Test
    fun `connect should send the cookies for the server`() {
        every { cookieProvider.getCookies(hostname = server.hostName) } returns listOf(
            NetworkCookie(name = "a", value = "1"),
            NetworkCookie(name = "b", value = "2"),
        )
        enqueueWebSocket(
            onHandshake = {
                it.send(HANDSHAKE_RESPONSE)
                it.send(CLOSE)
            },
        )

        connect()

        assertEquals("a=1; b=2", server.takeRequest().getHeader("Cookie"))
    }

    @Test
    fun `connect should read several messages from one frame, including the handshake's`() {
        val frame = Buffer()
            .write(HANDSHAKE_RESPONSE)
            .write(notificationMessage(type = 0, id = "cipher-1"))
            .write(PING)
            .write(notificationMessage(type = 9, id = "cipher-2"))
            .readByteString()
        enqueueWebSocket(
            onHandshake = {
                it.send(frame)
                it.send(CLOSE)
            },
        )

        assertEquals(
            listOf(
                NotificationHubEvent.Connected,
                notification(type = 0, id = "cipher-1"),
                notification(type = 9, id = "cipher-2"),
            ),
            connect(),
        )
    }

    @Test
    fun `connect should skip messages that it can't use`() {
        enqueueWebSocket(
            onHandshake = {
                it.send(HANDSHAKE_RESPONSE)
                // Not valid MessagePack.
                it.send("01c1".decodeHex())
                // Another target.
                it.send(
                    message(
                        "9601" + "80" + "c0" + "Heartbeat".toHex() + "90" + "90",
                    ),
                )
                // No payload.
                it.send(
                    message(
                        "9601" + "80" + "c0" + "ReceiveMessage".toHex() + "91" +
                            "82" + "Type".toHex() + "05" + "Payload".toHex() + "c0" + "90",
                    ),
                )
                it.send(notificationMessage(type = 0, id = "cipher-1"))
                it.send(CLOSE)
            },
        )

        assertEquals(
            listOf(
                NotificationHubEvent.Connected,
                notification(type = 0, id = "cipher-1"),
            ),
            connect(),
        )
    }

    @Test
    fun `connect should complete when the server closes the connection`() {
        enqueueWebSocket(
            onHandshake = {
                it.send(HANDSHAKE_RESPONSE)
                it.close(1000, null)
            },
        )

        assertEquals(listOf(NotificationHubEvent.Connected), connect())
    }

    @Test
    fun `connect should fail when the server refuses the connection`() {
        server.enqueue(MockResponse().setResponseCode(401))

        assertThrows<IOException> { connect() }
    }

    @Test
    fun `connect should not follow a redirect`() {
        server.enqueue(
            MockResponse()
                .setResponseCode(302)
                .setHeader("Location", server.url("/elsewhere")),
        )

        assertThrows<IOException> { connect() }

        assertEquals(1, server.requestCount)
    }

    @Test
    fun `connect should fail when the server refuses the handshake`() {
        enqueueWebSocket(
            onHandshake = { it.send("{\"error\":\"no\"}\u001e") },
        )

        assertThrows<IOException> { connect() }
    }

    @Test
    fun `connect should fail without asking the server when there is no token`() {
        every { tokenProvider.getAccessToken(userId = USER_ID) } returns null

        assertThrows<IOException> { connect() }

        assertEquals(0, server.requestCount)
    }

    @Test
    fun `connect should fail when the server goes silent`() {
        enqueueWebSocket(onHandshake = { it.send(HANDSHAKE_RESPONSE) })

        assertThrows<IOException> { connect(serverTimeout = 200.milliseconds) }
    }

    @Test
    fun `connect should tell the server that it's still there`() {
        enqueueWebSocket(
            onHandshake = { it.send(HANDSHAKE_RESPONSE) },
            onPing = { it.send(CLOSE) },
        )

        assertEquals(
            listOf(NotificationHubEvent.Connected),
            connect(pingInterval = 10.milliseconds),
        )
        received.poll(5, TimeUnit.SECONDS)
        assertEquals(PING, received.poll(5, TimeUnit.SECONDS))
    }

    @Test
    fun `connect should disconnect when collection stops`() {
        val disconnected = LinkedBlockingQueue<Unit>()
        enqueueWebSocket(
            onHandshake = { it.send(HANDSHAKE_RESPONSE) },
            onEnd = { disconnected.put(Unit) },
        )

        runBlocking {
            createService().connect(USER_ID, server.url("/notifications").toString()).first()
        }

        assertTrue(disconnected.poll(5, TimeUnit.SECONDS) != null)
    }

    private fun connect(
        pingInterval: Duration = 15.seconds,
        serverTimeout: Duration = 5.seconds,
    ): List<NotificationHubEvent> = runBlocking {
        createService(pingInterval = pingInterval, serverTimeout = serverTimeout)
            .connect(
                userId = USER_ID,
                notificationsUrl = server.url("/notifications").toString(),
            )
            .toList()
    }

    private fun createService(
        pingInterval: Duration = 15.seconds,
        serverTimeout: Duration = 5.seconds,
    ): NotificationHubService = NotificationHubServiceImpl(
        okHttpClient = okHttpClient,
        tokenProvider = tokenProvider,
        cookieProvider = cookieProvider,
        pingInterval = pingInterval,
        serverTimeout = serverTimeout,
    )

    private fun enqueueWebSocket(
        onHandshake: (WebSocket) -> Unit,
        onPing: (WebSocket) -> Unit = {},
        onEnd: () -> Unit = {},
    ) {
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        received.put(text.encodeUtf8())
                        onHandshake(webSocket)
                    }

                    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                        received.put(bytes)
                        onPing(webSocket)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(code = 1000, reason = null)
                        onEnd()
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        onEnd()
                    }
                },
            ),
        )
    }
}

private fun notification(type: Int, id: String): NotificationHubEvent.Notification =
    NotificationHubEvent.Notification(
        type = type,
        payload = buildJsonObject { put("Id", JsonPrimitive(id)) },
        contextId = "app-2",
    )

private fun notificationMessage(type: Int, id: String): ByteString = message(
    "9601" + "80" + "c0" + "ReceiveMessage".toHex() + "91" +
        "83" +
        "Type".toHex() + "%02x".format(type) +
        "Payload".toHex() + "81" + "Id".toHex() + id.toHex() +
        "ContextId".toHex() + "app-2".toHex() +
        "90",
)

/**
 * This short text as MessagePack.
 */
private fun String.toHex(): String = "%02x".format(0xa0 or length) + encodeUtf8().hex()

/**
 * The value with its length in front, as SignalR sends it.
 */
private fun message(hex: String): ByteString = ("%02x".format(hex.length / 2) + hex).decodeHex()
