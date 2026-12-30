package com.x8bit.bitwarden.data.platform.manager.liveupdates

import com.bitwarden.core.data.manager.dispatcher.DispatcherManager
import com.bitwarden.data.manager.appstate.AppStateManager
import com.bitwarden.data.manager.appstate.model.AppForegroundState
import com.bitwarden.data.repository.util.baseNotificationsUrlOrNull
import com.bitwarden.data.repository.util.toEnvironmentUrlsOrDefault
import com.bitwarden.network.model.NotificationHubEvent
import com.bitwarden.network.service.NotificationHubService
import com.x8bit.bitwarden.data.auth.datasource.disk.AuthDiskSource
import com.x8bit.bitwarden.data.platform.manager.PushManager
import com.x8bit.bitwarden.data.platform.manager.network.NetworkConnectionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import timber.log.Timber
import java.io.IOException
import java.time.Clock
import java.time.DateTimeException
import java.time.Instant
import kotlin.random.Random
import kotlin.random.nextLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/**
 * How long to stay connected after the user leaves the app, so that a quick look at another app
 * doesn't cause a new connection and sync.
 */
private val BACKGROUND_DELAY: Duration = 1.minutes

/**
 * How long a connection has to last before the next one is tried soon after it ends.
 */
private val STABLE_CONNECTION_DURATION: Duration = 1.minutes

private val MIN_RECONNECT_DELAY: Duration = 5.seconds
private val MAX_RECONNECT_DELAY: Duration = 5.minutes
private const val MAX_RECONNECT_DOUBLINGS: Int = 5

private const val USER_ID_KEY: String = "UserId"

/**
 * The number for a notification that something in the vault changed.
 */
private const val TYPE_SYNC_VAULT: Int = 5

/**
 * The number for a notification that an item's folder, or whether it's a favorite or archived,
 * changed. Bitwarden's push notifications don't have it, so [PushManager] doesn't know it.
 */
private const val TYPE_SYNC_CIPHER_USER_FIELDS: Int = 30

/**
 * The default [LiveUpdatesManager].
 *
 * Only the active account is connected. Switching accounts syncs the new one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("LongParameterList")
internal class LiveUpdatesManagerImpl(
    appStateManager: AppStateManager,
    private val authDiskSource: AuthDiskSource,
    networkConnectionManager: NetworkConnectionManager,
    private val notificationHubService: NotificationHubService,
    private val pushManager: PushManager,
    private val clock: Clock,
    private val random: Random = Random.Default,
    dispatcherManager: DispatcherManager,
) : LiveUpdatesManager {
    private val ioScope = CoroutineScope(dispatcherManager.io)

    private val isAppOpenFlow: Flow<Boolean> = appStateManager
        .appForegroundStateFlow
        .transformLatest { state ->
            if (state == AppForegroundState.BACKGROUNDED) delay(BACKGROUND_DELAY)
            emit(state == AppForegroundState.FOREGROUNDED)
        }

    private val serverFlow: Flow<Server?> = authDiskSource
        .userStateFlow
        .flatMapLatest { userState ->
            val userId = userState?.activeUserId ?: return@flatMapLatest flowOf(null)
            val server = Server(
                userId = userId,
                notificationsUrl = userState
                    .activeAccount
                    .settings
                    .environmentUrlData
                    .toEnvironmentUrlsOrDefault()
                    .baseNotificationsUrlOrNull,
            )
            authDiskSource
                .getAccountTokensFlow(userId = userId)
                .map { tokens -> server.takeIf { tokens?.isLoggedIn == true } }
        }

    init {
        ioScope.launch {
            combine(
                isAppOpenFlow,
                networkConnectionManager.isNetworkConnectedFlow,
                serverFlow,
            ) { isAppOpen, isNetworkConnected, server ->
                server.takeIf { isAppOpen && isNetworkConnected }
            }
                .distinctUntilChanged()
                .collectLatest { server -> server?.let { stayConnected(server = it) } }
        }
    }

    private suspend fun stayConnected(server: Server) {
        val notificationsUrl = server
            .notificationsUrl
            // The access token must not be sent without encryption.
            ?.takeIf { it.startsWith(prefix = "https://", ignoreCase = true) }
        if (notificationsUrl == null) {
            Timber.w("Live updates are off, because the server has no https address for them")
            return
        }
        var failures = 0
        while (true) {
            val connectedAt = connect(
                userId = server.userId,
                notificationsUrl = notificationsUrl,
            )
            val isStable = connectedAt != null &&
                connectedAt
                    .plus(STABLE_CONNECTION_DURATION.toJavaDuration())
                    .isBefore(clock.instant())
            if (isStable) failures = 0
            val reconnectDelay = getReconnectDelay(failures = failures)
            failures++
            Timber.d("Live updates will reconnect in $reconnectDelay")
            delay(reconnectDelay)
        }
    }

    /**
     * Connects and handles notifications until the connection ends. Returns when it connected, or
     * `null` if it couldn't.
     */
    private suspend fun connect(userId: String, notificationsUrl: String): Instant? {
        var connectedAt: Instant? = null
        try {
            notificationHubService
                .connect(userId = userId, notificationsUrl = notificationsUrl)
                .collect { event ->
                    when (event) {
                        NotificationHubEvent.Connected -> {
                            Timber.d("Live updates connected")
                            connectedAt = clock.instant()
                            // Catch up on what changed while there was no connection.
                            deliver(
                                userId = userId,
                                notification = NotificationHubEvent.Notification(
                                    type = TYPE_SYNC_VAULT,
                                    payload = JsonObject(content = emptyMap()),
                                    contextId = null,
                                ),
                            )
                        }

                        is NotificationHubEvent.Notification -> {
                            deliver(userId = userId, notification = event)
                        }
                    }
                }
            Timber.d("Live updates ended by the server")
        } catch (e: IOException) {
            Timber.w(e, "Live updates disconnected")
        }
        return connectedAt
    }

    /**
     * Hands the [notification] to [PushManager] as if it had come as a push notification.
     */
    private fun deliver(userId: String, notification: NotificationHubEvent.Notification) {
        val (userIdEntries, otherEntries) = notification
            .payload
            .entries
            .partition { it.key.equals(USER_ID_KEY, ignoreCase = true) }
        val payloadUserId = userIdEntries
            .firstNotNullOfOrNull { (it.value as? JsonPrimitive)?.contentOrNull }
        if (payloadUserId != null && !payloadUserId.equals(userId, ignoreCase = true)) {
            Timber.w("Skipped a live update for another account")
            return
        }
        // Changes to an organization's items don't name a user, but [PushManager] needs one.
        val payload = JsonObject(
            otherEntries.associate { it.key to it.value } + (USER_ID_KEY to JsonPrimitive(userId)),
        )
        val type = notification
            .type
            .takeUnless { it == TYPE_SYNC_CIPHER_USER_FIELDS }
            ?: TYPE_SYNC_VAULT
        try {
            pushManager.onMessageReceived(
                buildMap {
                    put("type", type.toString())
                    put("payload", payload.toString())
                    notification.contextId?.let { put("contextId", it) }
                },
            )
        } catch (e: IllegalArgumentException) {
            logUnreadable(type = type, error = e)
        } catch (e: DateTimeException) {
            logUnreadable(type = type, error = e)
        }
    }

    /**
     * Leaves out the message of the [error], which quotes the notification.
     */
    private fun logUnreadable(type: Int, error: Exception) {
        Timber.w("Skipped a live update of type $type: ${error.javaClass.simpleName}")
    }

    /**
     * Doubles with each failure. Part of it is random, so that apps don't all reconnect at once
     * when a server restarts.
     */
    private fun getReconnectDelay(failures: Int): Duration {
        val longest = (MIN_RECONNECT_DELAY * (2 shl failures.coerceAtMost(MAX_RECONNECT_DOUBLINGS)))
            .coerceAtMost(MAX_RECONNECT_DELAY)
            .inWholeMilliseconds
        return random.nextLong(range = longest / 2..longest).milliseconds
    }

    private data class Server(
        val userId: String,
        val notificationsUrl: String?,
    )
}
