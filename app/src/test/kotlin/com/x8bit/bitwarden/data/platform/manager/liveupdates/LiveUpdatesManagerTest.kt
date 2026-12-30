package com.x8bit.bitwarden.data.platform.manager.liveupdates

import com.bitwarden.core.data.manager.dispatcher.FakeDispatcherManager
import com.bitwarden.core.data.repository.util.bufferedMutableSharedFlow
import com.bitwarden.data.datasource.disk.model.EnvironmentUrlDataJson
import com.bitwarden.data.manager.appstate.FakeAppStateManager
import com.bitwarden.data.manager.appstate.model.AppForegroundState
import com.bitwarden.network.model.NotificationHubEvent
import com.bitwarden.network.service.NotificationHubService
import com.x8bit.bitwarden.data.auth.datasource.disk.model.AccountTokensJson
import com.x8bit.bitwarden.data.auth.datasource.disk.model.UserStateJson
import com.x8bit.bitwarden.data.auth.datasource.disk.util.FakeAuthDiskSource
import com.x8bit.bitwarden.data.platform.manager.PushManager
import com.x8bit.bitwarden.data.platform.manager.model.NetworkConnection
import com.x8bit.bitwarden.data.platform.manager.util.FakeNetworkConnectionManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Clock
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private const val USER_ID_1: String = "user-1"
private const val USER_ID_2: String = "user-2"

class LiveUpdatesManagerTest {
    private val scheduler = TestCoroutineScheduler()
    private val dispatcherManager = FakeDispatcherManager(
        io = StandardTestDispatcher(scheduler = scheduler),
    )
    private val clock: Clock = mockk {
        every { instant() } answers { Instant.ofEpochMilli(scheduler.currentTime) }
    }
    private val appStateManager = FakeAppStateManager()
    private val authDiskSource = FakeAuthDiskSource()
    private val networkConnectionManager = FakeNetworkConnectionManager(
        isNetworkConnected = true,
        networkConnection = NetworkConnection.Cellular,
    )
    private val hub = FakeNotificationHubService()

    private val messages = mutableListOf<Map<String, String>>()
    private val pushManager: PushManager = mockk {
        every { onMessageReceived(data = capture(messages)) } returns Unit
    }

    @AfterEach
    fun tearDown() {
        // Ends the connection, so that nothing is left running.
        authDiskSource.userState = null
        scheduler.advanceUntilIdle()
    }

    @Test
    fun `should connect only while the app is open, online and logged in`() {
        createManager()
        run()
        assertEquals(emptyList<String>(), hub.openConnections)

        appStateManager.appForegroundState = AppForegroundState.FOREGROUNDED
        run()
        assertEquals(emptyList<String>(), hub.openConnections)

        logIn()
        run()
        assertEquals(
            listOf("$USER_ID_1 https://notifications.bitwarden.com"),
            hub.openConnections,
        )

        networkConnectionManager.fakeIsNetworkConnected = false
        run()
        assertEquals(emptyList<String>(), hub.openConnections)

        networkConnectionManager.fakeIsNetworkConnected = true
        run()
        assertEquals(1, hub.openConnections.size)

        authDiskSource.storeAccountTokens(userId = USER_ID_1, accountTokens = null)
        run()
        assertEquals(emptyList<String>(), hub.openConnections)
    }

    @Test
    fun `should disconnect a minute after the user leaves the app`() {
        open()

        appStateManager.appForegroundState = AppForegroundState.BACKGROUNDED
        run(59.seconds)
        assertEquals(1, hub.openConnections.size)

        run(2.seconds)
        assertEquals(emptyList<String>(), hub.openConnections)
    }

    @Test
    fun `should keep the same connection when the user leaves the app only briefly`() {
        open()

        appStateManager.appForegroundState = AppForegroundState.BACKGROUNDED
        run(30.seconds)
        appStateManager.appForegroundState = AppForegroundState.FOREGROUNDED
        run(5.minutes)

        assertEquals(1, hub.openConnections.size)
        assertEquals(1, hub.connectionCount)
    }

    @Test
    fun `should connect as the new account when the user switches accounts`() {
        open()

        logIn(
            userId = USER_ID_2,
            environmentUrlData = EnvironmentUrlDataJson(base = "https://vault.example.com"),
        )
        run()

        assertEquals(
            listOf("$USER_ID_2 https://vault.example.com/notifications"),
            hub.openConnections,
        )
    }

    @Test
    fun `should keep the same connection when the access token is refreshed`() {
        open()

        authDiskSource.storeAccountTokens(
            userId = USER_ID_1,
            accountTokens = AccountTokensJson(accessToken = "new", refreshToken = "new"),
        )
        run()

        assertEquals(1, hub.connectionCount)
    }

    @Test
    fun `should not connect to a server without https`() {
        createManager()
        appStateManager.appForegroundState = AppForegroundState.FOREGROUNDED
        logIn(environmentUrlData = EnvironmentUrlDataJson(base = "http://vault.example.com"))
        run(10.minutes)

        assertEquals(0, hub.connectionCount)
    }

    @Test
    fun `should not connect when the user's own server has no address for live updates`() {
        createManager()
        appStateManager.appForegroundState = AppForegroundState.FOREGROUNDED
        logIn(
            environmentUrlData = EnvironmentUrlDataJson(
                base = "",
                api = "https://api.example.com",
                identity = "https://identity.example.com",
            ),
        )
        run(10.minutes)

        assertEquals(0, hub.connectionCount)
    }

    @Test
    fun `should sync each time it connects`() {
        open()

        hub.send(NotificationHubEvent.Connected)

        assertEquals(
            listOf(mapOf("type" to "5", "payload" to "{\"UserId\":\"user-1\"}")),
            messages,
        )
    }

    @Test
    fun `should pass notifications on, with the user that they're for`() {
        open()

        // An organization's items don't name a user.
        hub.send(
            notification(
                type = 0,
                payload = "{\"Id\":\"1\",\"UserId\":null,\"OrganizationId\":\"2\"}",
            ),
        )
        hub.send(notification(type = 9, payload = "{\"id\":\"1\",\"userId\":\"USER-1\"}"))

        assertEquals(
            listOf(
                mapOf(
                    "type" to "0",
                    "payload" to "{\"Id\":\"1\",\"OrganizationId\":\"2\",\"UserId\":\"user-1\"}",
                    "contextId" to "app-2",
                ),
                mapOf(
                    "type" to "9",
                    "payload" to "{\"id\":\"1\",\"UserId\":\"user-1\"}",
                    "contextId" to "app-2",
                ),
            ),
            messages,
        )
    }

    @Test
    fun `should sync when an item's folder or favorite changes`() {
        open()

        hub.send(notification(type = 30, payload = "{\"Id\":\"1\",\"UserId\":\"user-1\"}"))

        assertEquals("5", messages.single()["type"])
    }

    @Test
    fun `should skip notifications for another account`() {
        open()

        hub.send(notification(type = 11, payload = "{\"UserId\":\"user-2\"}"))

        assertEquals(emptyList<Map<String, String>>(), messages)
    }

    @Test
    fun `should stay connected after a notification that can't be read`() {
        every { pushManager.onMessageReceived(data = any()) } throws SerializationException()
        open()

        hub.send(notification(type = 0, payload = "{}"))
        run(10.minutes)

        assertEquals(1, hub.openConnections.size)
        assertEquals(1, hub.connectionCount)
    }

    @Test
    fun `should wait longer after each failure to connect, up to five minutes`() {
        hub.isReachable = false
        open()
        assertEquals(1, hub.connectionCount)

        run(4.seconds)
        assertEquals(1, hub.connectionCount)
        run(7.seconds)
        assertEquals(2, hub.connectionCount)

        run(60.minutes)
        val count = hub.connectionCount
        assertTrue(count in 14..32, "$count")
        run(5.minutes + 1.seconds)
        assertTrue(hub.connectionCount > count)
    }

    @Test
    fun `should reconnect soon after losing a connection that had lasted`() {
        hub.isReachable = false
        open()
        run(30.minutes)
        hub.isReachable = true
        run(5.minutes)
        hub.send(NotificationHubEvent.Connected)
        run(2.minutes)
        val count = hub.connectionCount

        hub.end()
        run(11.seconds)

        assertEquals(count + 1, hub.connectionCount)
    }

    private fun createManager(): LiveUpdatesManager = LiveUpdatesManagerImpl(
        appStateManager = appStateManager,
        authDiskSource = authDiskSource,
        networkConnectionManager = networkConnectionManager,
        notificationHubService = hub,
        pushManager = pushManager,
        clock = clock,
        dispatcherManager = dispatcherManager,
    )

    /**
     * Opens the app with an account that is logged in.
     */
    private fun open() {
        logIn()
        appStateManager.appForegroundState = AppForegroundState.FOREGROUNDED
        createManager()
        run()
    }

    private fun logIn(
        userId: String = USER_ID_1,
        environmentUrlData: EnvironmentUrlDataJson = EnvironmentUrlDataJson.DEFAULT_US,
    ) {
        authDiskSource.storeAccountTokens(
            userId = userId,
            accountTokens = AccountTokensJson(accessToken = "token", refreshToken = "token"),
        )
        authDiskSource.userState = UserStateJson(
            activeUserId = userId,
            accounts = mapOf(
                userId to mockk {
                    every { settings.environmentUrlData } returns environmentUrlData
                },
            ),
        )
    }

    private fun run(duration: Duration = Duration.ZERO) {
        scheduler.advanceTimeBy(duration)
        scheduler.runCurrent()
    }

    private fun FakeNotificationHubService.send(event: NotificationHubEvent) {
        events.tryEmit(event)
        run()
    }

    private fun FakeNotificationHubService.end() {
        events.tryEmit(null)
        run()
    }
}

private fun notification(type: Int, payload: String): NotificationHubEvent.Notification =
    NotificationHubEvent.Notification(
        type = type,
        payload = Json.parseToJsonElement(payload) as JsonObject,
        contextId = "app-2",
    )

private class FakeNotificationHubService : NotificationHubService {
    var isReachable: Boolean = true
    var connectionCount: Int = 0
    val openConnections: MutableList<String> = mutableListOf()

    /**
     * What the server sends, where `null` ends the connection.
     */
    val events: MutableSharedFlow<NotificationHubEvent?> = bufferedMutableSharedFlow()

    override fun connect(userId: String, notificationsUrl: String): Flow<NotificationHubEvent> {
        val connection = "$userId $notificationsUrl"
        connectionCount++
        if (!isReachable) return flow { throw IOException() }
        return events
            .transformWhile { event ->
                event?.let { emit(it) }
                event != null
            }
            .onStart { openConnections += connection }
            .onCompletion { openConnections -= connection }
    }
}
