package com.popo.chat.mqtt

import android.content.Context
import com.popo.chat.data.Profile
import org.eclipse.paho.mqttv5.client.IMqttToken
import org.eclipse.paho.mqttv5.client.MqttAsyncClient
import org.eclipse.paho.mqttv5.client.MqttCallback
import org.eclipse.paho.mqttv5.client.MqttConnectionOptions
import org.eclipse.paho.mqttv5.client.MqttDisconnectResponse
import org.eclipse.paho.mqttv5.client.persist.MqttDefaultFilePersistence
import org.eclipse.paho.mqttv5.common.MqttException
import org.eclipse.paho.mqttv5.common.MqttMessage
import org.eclipse.paho.mqttv5.common.packet.MqttProperties
import org.json.JSONObject
import java.util.UUID

/**
 * Mirrors web mqtt-manager.js: MQTT 5.0 persistent-session connection, topic routing,
 * presence via LWT, QoS conventions (public 0, private/pair/sys 1).
 */
sealed class MqttEvent {
    data class Connected(val reconnect: Boolean) : MqttEvent()
    data class Disconnected(val reason: String?) : MqttEvent()
    data class Reconnecting(val message: String) : MqttEvent()
    data class PublicMessage(val roomId: String, val data: JSONObject) : MqttEvent()
    data class PrivateMessage(val topic: String, val data: JSONObject) : MqttEvent()
    data class PairMessage(val topic: String, val data: JSONObject) : MqttEvent()
    data class CardMessage(val data: JSONObject) : MqttEvent()
    data class Presence(val data: JSONObject) : MqttEvent()
    data class Error(val message: String) : MqttEvent()
}

class MqttManager(private val context: Context) {

    companion object {
        const val DEFAULT_ROOM = "default"
        const val SESSION_EXPIRY = 2592000L
        const val MESSAGE_EXPIRY = 604800L
        const val CONNECT_TIMEOUT = 5
        const val KEEP_ALIVE = 60
    }

    var profile: Profile? = null
        private set

    // Paho callbacks run on Paho worker threads while connect/disconnect/publish
    // are driven from the Main thread, so these must be volatile.
    @Volatile
    private var client: MqttAsyncClient? = null
    @Volatile
    private var connected = false
    // Written on Main, read from Paho callback threads (subscribePersonalTopics).
    private val subscribedRooms = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val subscribedPairTopics = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var serverUrl: String = "tcp://broker.emqx.io:1883"

    /** Called on Paho threads; the ViewModel must hop to its own coroutine scope. */
    var listener: ((MqttEvent) -> Unit)? = null

    fun setProfile(profile: Profile) {
        this.profile = profile
    }

    fun setServerUrl(url: String) {
        this.serverUrl = url
    }

    fun isConnected(): Boolean = connected && client?.isConnected == true

    fun connect() {
        val profile = profile ?: return
        if (client != null) disconnect()
        try {
            // MqttDefaultFilePersistence with the default (null) directory resolves
            // to System.getProperty("user.dir"), which is not writable on Android,
            // so the MqttAsyncClient constructor throws. Use the app files dir.
            val persistence = MqttDefaultFilePersistence(context.filesDir.absolutePath)
            val newClient = MqttAsyncClient(serverUrl, profile.clientId, persistence)
            val opts = MqttConnectionOptions()
            opts.isCleanStart = false
            opts.sessionExpiryInterval = SESSION_EXPIRY
            opts.isAutomaticReconnect = true
            opts.connectionTimeout = CONNECT_TIMEOUT
            opts.keepAliveInterval = KEEP_ALIVE

            val will = MqttMessage(
                JSONObject().put("status", "offline").put("timestamp", System.currentTimeMillis()).toString().toByteArray(Charsets.UTF_8)
            )
            will.qos = 0
            will.isRetained = false
            opts.setWill("chat/presence/${profile.inboxUuid}", will)

            newClient.setCallback(object : MqttCallback {
                override fun connectComplete(reconnect: Boolean, serverURI: String) {
                    connected = true
                    listener?.invoke(MqttEvent.Connected(reconnect))
                    publishPresence("online")
                    subscribePersonalTopics()
                }

                override fun disconnected(disconnectResponse: MqttDisconnectResponse) {
                    connected = false
                    listener?.invoke(MqttEvent.Disconnected(disconnectResponse.reasonString))
                }

                override fun mqttErrorOccurred(exception: MqttException) {
                    listener?.invoke(MqttEvent.Error(exception.message ?: "MQTT error"))
                }

                override fun messageArrived(topic: String, message: MqttMessage) {
                    handleMessage(topic, message.payload.toString(Charsets.UTF_8))
                }

                override fun deliveryComplete(token: IMqttToken) {}

                override fun authPacketArrived(reasonCode: Int, properties: MqttProperties) {}
            })

            client = newClient
            newClient.connect(opts)
        } catch (e: Exception) {
            connected = false
            listener?.invoke(MqttEvent.Error(e.message ?: "Connect failed"))
        }
    }

    fun disconnect() {
        val profile = profile ?: return
        try {
            if (connected) publishPresence("offline")
            client?.disconnect()
        } catch (_: Exception) {
        }
        try {
            client?.close()
        } catch (_: Exception) {
        }
        client = null
        connected = false
    }

    // ---- Subscriptions ----

    fun subscribePersonalTopics() {
        val profile = profile ?: return
        val c = client ?: return
        if (!c.isConnected) return
        subscribe("chat/private/${profile.inboxUuid}", 1)
        subscribe("sys/cards/${profile.cardUuid}", 1)
        subscribe("chat/public/$DEFAULT_ROOM", 0)
        subscribedRooms.add(DEFAULT_ROOM)
        subscribedPairTopics.forEach { subscribe(it, 1) }
    }

    fun subscribeRoom(roomId: String) {
        val c = client ?: return
        if (!c.isConnected) return
        if (subscribedRooms.contains(roomId)) return
        // Room topics must always be prefixed with chat/public/ (historical web bug).
        subscribe("chat/public/$roomId", 0)
        subscribedRooms.add(roomId)
    }

    fun unsubscribeRoom(roomId: String) {
        val c = client ?: return
        if (c.isConnected) {
            try { c.unsubscribe("chat/public/$roomId") } catch (_: Exception) {}
        }
        subscribedRooms.remove(roomId)
    }

    fun subscribePairTopic(pairTopic: String) {
        if (pairTopic.isBlank()) return
        subscribedPairTopics.add(pairTopic)
        val c = client ?: return
        if (c.isConnected) subscribe(pairTopic, 1)
    }

    fun unsubscribePairTopic(pairTopic: String) {
        subscribedPairTopics.remove(pairTopic)
        val c = client ?: return
        if (c.isConnected) {
            try { c.unsubscribe(pairTopic) } catch (_: Exception) {}
        }
    }

    private fun subscribe(topic: String, qos: Int) {
        val c = client ?: return
        if (!c.isConnected) return
        try {
            c.subscribe(topic, qos)
        } catch (e: Exception) {
            listener?.invoke(MqttEvent.Error("Subscribe failed: $topic"))
        }
    }

    // ---- Publishing ----

    private fun publish(topic: String, message: MqttMessage): Boolean {
        val c = client ?: return false
        if (!c.isConnected) return false
        return try {
            c.publish(topic, message)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Raw publish used by CardExchange for CARD_REJECT. */
    fun publishRaw(topic: String, message: MqttMessage): Boolean = publish(topic, message)

    fun publishPresence(status: String) {
        val profile = profile ?: return
        publish(
            "chat/presence/${profile.inboxUuid}",
            jsonMessage(
                JSONObject()
                    .put("userId", profile.inboxUuid)
                    .put("nickname", profile.nickname)
                    .put("tag", profile.tag)
                    .put("status", status)
                    .put("timestamp", System.currentTimeMillis()),
                0
            )
        )
    }

    fun sendPublicMessage(roomId: String, content: String, type: String = "text"): JSONObject {
        val profile = profile ?: return JSONObject()
        val msg = JSONObject()
            .put("msgId", "msg_" + UUID.randomUUID())
            .put("senderCard", profile.cardUuid)
            .put("senderName", profile.nickname)
            .put("senderTag", profile.tag)
            .put("roomId", roomId)
            .put("type", type)
            .put("content", content)
            .put("timestamp", System.currentTimeMillis())
        // Public messages deliberately omit senderInbox (privacy).
        publish("chat/public/$roomId", jsonMessage(msg, 0))
        return msg
    }

    fun sendPrivateMessage(targetInboxUuid: String, content: String, type: String = "text"): JSONObject {
        val profile = profile ?: return JSONObject()
        val msg = JSONObject()
            .put("msgId", "msg_" + UUID.randomUUID())
            .put("senderInbox", profile.inboxUuid)
            .put("senderCard", profile.cardUuid)
            .put("senderName", profile.nickname)
            .put("senderTag", profile.tag)
            .put("type", type)
            .put("content", content)
            .put("timestamp", System.currentTimeMillis())
        publish("chat/private/$targetInboxUuid", jsonMessage(msg, 1))
        return msg
    }

    fun sendPairMessage(pairTopic: String, content: String, type: String = "text"): JSONObject {
        val profile = profile ?: return JSONObject()
        val msg = JSONObject()
            .put("msgId", "msg_" + UUID.randomUUID())
            .put("senderInbox", profile.inboxUuid)
            .put("senderCard", profile.cardUuid)
            .put("senderName", profile.nickname)
            .put("senderTag", profile.tag)
            .put("type", type)
            .put("content", content)
            .put("timestamp", System.currentTimeMillis())
        publish(pairTopic, jsonMessage(msg, 1))
        return msg
    }

    fun sendCardRequest(targetCardUuid: String): JSONObject {
        val profile = profile ?: return JSONObject()
        val msg = JSONObject()
            .put("type", "CARD_REQUEST")
            .put("msgId", "req_" + UUID.randomUUID())
            .put("fromName", profile.nickname)
            .put("fromTag", profile.tag)
            .put("fromCardUuid", profile.cardUuid)
            .put("fromInboxUuid", profile.inboxUuid)
            .put("fromPubKey", profile.publicKey)
            .put("timestamp", System.currentTimeMillis())
        publish("sys/cards/$targetCardUuid", jsonMessage(msg, 1))
        return msg
    }

    fun sendCardAccept(targetCardUuid: String, encryptedSeed: String, fromName: String, fromTag: String, fromCardUuid: String): JSONObject {
        val profile = profile ?: return JSONObject()
        val msg = JSONObject()
            .put("type", "CARD_ACCEPT")
            .put("msgId", "acc_" + UUID.randomUUID())
            .put("fromName", fromName)
            .put("fromTag", fromTag)
            .put("fromCardUuid", fromCardUuid)
            .put("myInboxUuid", profile.inboxUuid)
            .put("encryptedSeed", encryptedSeed)
            .put("timestamp", System.currentTimeMillis())
        publish("sys/cards/$targetCardUuid", jsonMessage(msg, 1))
        return msg
    }

    fun sendCardAckOnPair(pairTopic: String): JSONObject {
        val profile = profile ?: return JSONObject()
        val msg = JSONObject()
            .put("type", "CARD_ACK")
            .put("msgId", "ack_" + UUID.randomUUID())
            .put("senderInbox", profile.inboxUuid)
            .put("senderCard", profile.cardUuid)
            .put("senderName", profile.nickname)
            .put("senderTag", profile.tag)
            .put("content", "[Friend Request Accepted]")
            .put("timestamp", System.currentTimeMillis())
        publish(pairTopic, jsonMessage(msg, 1))
        return msg
    }

    private fun jsonMessage(json: JSONObject, qos: Int): MqttMessage {
        val message = MqttMessage(json.toString().toByteArray(Charsets.UTF_8))
        message.qos = qos
        message.isRetained = false
        if (qos == 1) {
            // private/pair messages expire like the web version.
            val props = MqttProperties()
            props.messageExpiryInterval = MESSAGE_EXPIRY
            message.properties = props
        }
        return message
    }

    // ---- Routing ----

    private fun handleMessage(topic: String, payload: String) {
        try {
            val data = JSONObject(payload)
            when {
                topic.startsWith("chat/presence/") -> listener?.invoke(MqttEvent.Presence(data))
                topic.startsWith("sys/cards/") -> listener?.invoke(MqttEvent.CardMessage(data))
                topic.startsWith("test/response") -> {} // reserved for server testing
                topic.startsWith("chat/public/") -> {
                    val roomId = topic.substringAfterLast('/')
                    listener?.invoke(MqttEvent.PublicMessage(roomId, data))
                }
                topic.startsWith("chat/pair/") -> listener?.invoke(MqttEvent.PairMessage(topic, data))
                topic.startsWith("chat/private/") -> listener?.invoke(MqttEvent.PrivateMessage(topic, data))
            }
        } catch (e: Exception) {
            listener?.invoke(MqttEvent.Error("Parse error: ${e.message}"))
        }
    }
}
