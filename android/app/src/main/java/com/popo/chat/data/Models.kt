package com.popo.chat.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Profile - mirrors web identity.js profile object. */
data class Profile(
    val version: String = "1.0",
    val nickname: String,
    val tag: String,
    val inboxUuid: String,
    val cardUuid: String,
    val clientId: String,
    val publicKey: String,
    val privateKey: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** Contact - mirrors web contacts.js contact object. */
data class Contact(
    val inboxUuid: String,
    val cardUuid: String = "",
    val tag: String = "",
    val defaultName: String = "Unknown",
    val remark: String = "",
    val pairTopic: String = "",
    val publicKey: String = "",
    val addedAt: Long = System.currentTimeMillis(),
    val isBlocked: Boolean = false,
    val lastMessage: String? = null,
    val lastMessageTime: Long = 0
) {
    val displayName: String
        get() {
            val name = if (remark.isNotBlank()) remark else defaultName
            return if (tag.isNotBlank()) "$name [#$tag]" else name
        }

    val shortName: String
        get() = if (remark.isNotBlank()) remark else defaultName
}

/** MQTT server config - mirrors mqtt-manager.js servers list. */
data class MqttServer(
    val id: String,
    val name: String,
    val url: String,
    val active: Boolean = false
)

/** A pending friend request from CARD_REQUEST. */
data class CardRequest(
    val msgId: String,
    val fromName: String,
    val fromTag: String,
    val fromCardUuid: String,
    val fromInboxUuid: String,
    val fromPubKey: String,
    val timestamp: Long
)

/** Toast message for the UI overlay. */
data class ToastMsg(
    val id: Long,
    val message: String,
    val type: String = "info" // info | success | warning | error
)

@Entity(
    tableName = "messages",
    indices = [Index("conversation"), Index("timestamp")]
)
data class MessageEntity(
    @PrimaryKey val msgId: String,
    val conversation: String,
    val senderCard: String = "",
    val senderInbox: String = "",
    val senderName: String = "",
    val senderTag: String = "",
    val type: String = "text",
    val content: String,
    val timestamp: Long
)

@Entity(tableName = "pendingMessages")
data class PendingMessageEntity(
    @PrimaryKey val msgId: String,
    val targetView: String,        // "public" | "private" | "pair"
    val targetRoom: String = "",   // for public
    val targetInbox: String = "",  // for private
    val pairTopic: String = "",    // for pair
    val content: String,
    val type: String = "text",
    val timestamp: Long
)
