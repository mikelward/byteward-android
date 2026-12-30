package com.bitwarden.network.model

import kotlinx.serialization.json.JsonObject

/**
 * Something that happened on a live connection to the server's notifications.
 */
sealed class NotificationHubEvent {
    /**
     * The server accepted the connection. Anything it sent before this was missed.
     */
    data object Connected : NotificationHubEvent()

    /**
     * The server sent a notification.
     *
     * @property type The number of the notification type.
     * @property payload What the notification is about.
     * @property contextId The ID of the app that caused the notification, if known.
     */
    data class Notification(
        val type: Int,
        val payload: JsonObject,
        val contextId: String?,
    ) : NotificationHubEvent()
}
