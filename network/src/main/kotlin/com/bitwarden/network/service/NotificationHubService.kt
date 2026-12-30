package com.bitwarden.network.service

import com.bitwarden.network.model.NotificationHubEvent
import kotlinx.coroutines.flow.Flow

/**
 * Receives notifications from the server over a live connection.
 */
interface NotificationHubService {
    /**
     * Returns a [Flow] that connects as the user with the given [userId] when it is collected, and
     * disconnects when collection stops.
     *
     * The flow completes when the server ends the connection, and fails with an
     * [java.io.IOException] when it can't connect or the connection is lost. It doesn't reconnect.
     *
     * Collect this on a background thread, because it may have to refresh the access token.
     */
    fun connect(userId: String, notificationsUrl: String): Flow<NotificationHubEvent>
}
