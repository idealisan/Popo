package com.popo.chat.mqtt

import com.popo.chat.data.CardRequest
import com.popo.chat.identity.Crypto
import com.popo.chat.identity.IdentityManager
import org.json.JSONObject
import java.util.Base64
import java.util.UUID

/**
 * Mirrors web card-exchange.js: CARD_REQUEST -> CARD_ACCEPT (32-byte seed encrypted
 * with the requester's RSA-OAEP public key) -> CARD_ACK on chat/pair/{sha256(seed)}.
 * Requests without fromPubKey are silently dropped.
 */
sealed class CardExchangeEvent {
    data class RequestReceived(val request: CardRequest) : CardExchangeEvent()
    data class RequestSent(val targetCardUuid: String, val targetName: String, val targetTag: String) : CardExchangeEvent()
    data class Accepted(val contactName: String, val contactTag: String, val inboxUuid: String) : CardExchangeEvent()
    data class AcceptReceived(val fromName: String) : CardExchangeEvent()
    data class Rejected(val fromName: String) : CardExchangeEvent()
    data class AckReceived(val senderName: String, val senderTag: String) : CardExchangeEvent()
    data class ContactToAdd(val mutation: ContactMutation) : CardExchangeEvent()
    data class Error(val message: String) : CardExchangeEvent()
}

class CardExchange(
    private val identity: IdentityManager,
    private val mqtt: MqttManager
) {
    private val incoming = mutableMapOf<String, CardRequest>()
    private val outgoing = mutableMapOf<String, CardRequest>() // key "out_<cardUuid>"

    var listener: ((CardExchangeEvent) -> Unit)? = null

    fun handleCardMessage(data: JSONObject) {
        when (data.optString("type")) {
            "CARD_REQUEST" -> handleCardRequest(data)
            "CARD_ACCEPT" -> handleCardAccept(data)
            "CARD_REJECT" -> handleCardReject(data)
        }
    }

    fun handlePairMessage(topic: String, data: JSONObject) {
        if (data.optString("type") == "CARD_ACK") handleCardAck(topic, data)
    }

    private fun handleCardReject(data: JSONObject) {
        val fromCardUuid = data.optString("fromCardUuid", "")
        val sent = outgoing.remove("out_$fromCardUuid")
        if (sent != null) {
            listener?.invoke(CardExchangeEvent.Rejected(data.optString("fromName", "Unknown")))
        }
    }

    private fun handleCardRequest(data: JSONObject) {
        val profile = identity.profile ?: return
        val fromInboxUuid = data.optString("fromInboxUuid", "")
        val msgId = data.optString("msgId", "")
        if (fromInboxUuid == profile.inboxUuid) return
        if (incoming.containsKey(msgId)) return
        // Requests without fromPubKey are silently dropped.
        if (data.optString("fromPubKey", "").isBlank()) return
        val request = CardRequest(
            msgId = msgId,
            fromName = data.optString("fromName", "Unknown"),
            fromTag = data.optString("fromTag", ""),
            fromCardUuid = data.optString("fromCardUuid", ""),
            fromInboxUuid = fromInboxUuid,
            fromPubKey = data.optString("fromPubKey", ""),
            timestamp = data.optLong("timestamp", System.currentTimeMillis())
        )
        incoming[msgId] = request
        listener?.invoke(CardExchangeEvent.RequestReceived(request))
    }

    private fun handleCardAccept(data: JSONObject) {
        val encryptedSeed = data.optString("encryptedSeed", "")
        if (encryptedSeed.isBlank()) return
        val profile = identity.profile ?: return
        try {
            val privKey = Crypto.importPrivateKey(profile.privateKey)
            val decrypted = Crypto.decryptWithPrivateKey(
                privKey,
                Base64.getDecoder().decode(encryptedSeed)
            )
            val pairTopic = computePairTopic(decrypted)
            mqtt.subscribePairTopic(pairTopic)
            // Requester adds the accepter as a contact.
            val myInbox = data.optString("myInboxUuid", "")
            listener?.invoke(CardExchangeEvent.AcceptReceived(data.optString("fromName", "Unknown")))
            mqtt.sendCardAckOnPair(pairTopic)
            outgoing.remove("out_" + data.optString("fromCardUuid", ""))
            val added = ContactMutation(
                inboxUuid = myInbox,
                cardUuid = data.optString("fromCardUuid", ""),
                tag = data.optString("fromTag", ""),
                defaultName = data.optString("fromName", "Unknown"),
                pairTopic = pairTopic,
                remark = ""
            )
            listener?.invoke(CardExchangeEvent.ContactToAdd(added))
        } catch (e: Exception) {
            listener?.invoke(CardExchangeEvent.Error("Failed to decrypt card accept: ${e.message}"))
        }
    }

    private fun handleCardAck(topic: String, data: JSONObject) {
        listener?.invoke(
            CardExchangeEvent.AckReceived(
                data.optString("senderName", "Unknown"),
                data.optString("senderTag", "")
            )
        )
    }

    /** The requester wants to add a target user as a friend. */
    fun sendRequest(targetCardUuid: String, targetName: String, targetTag: String): Boolean {
        val profile = identity.profile ?: return false
        if (targetCardUuid.isBlank() || targetCardUuid == profile.cardUuid) return false
        if (hasPendingRequest(targetCardUuid)) return false
        mqtt.sendCardRequest(targetCardUuid)
        outgoing["out_$targetCardUuid"] = CardRequest(
            msgId = "",
            fromName = targetName,
            fromTag = targetTag,
            fromCardUuid = targetCardUuid,
            fromInboxUuid = "",
            fromPubKey = "",
            timestamp = System.currentTimeMillis()
        )
        listener?.invoke(CardExchangeEvent.RequestSent(targetCardUuid, targetName, targetTag))
        return true
    }

    /** Accept an incoming request. */
    fun acceptRequest(msgId: String): Boolean {
        val request = incoming[msgId] ?: return false
        val profile = identity.profile ?: return false
        if (request.fromPubKey.isBlank()) return false
        return try {
            val pubKey = Crypto.importPublicKey(request.fromPubKey)
            val seed = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            val encrypted = Crypto.encryptWithPublicKey(pubKey, seed)
            val encryptedSeed = Base64.getEncoder().encodeToString(encrypted)
            val pairTopic = computePairTopic(seed)
            mqtt.subscribePairTopic(pairTopic)
            mqtt.sendCardAccept(request.fromCardUuid, encryptedSeed, profile.nickname, profile.tag, profile.cardUuid)
            incoming.remove(msgId)
            mqtt.sendCardAckOnPair(pairTopic)
            val accepted = CardRequest(
                msgId = "",
                fromName = request.fromName,
                fromTag = request.fromTag,
                fromCardUuid = request.fromCardUuid,
                fromInboxUuid = request.fromInboxUuid,
                fromPubKey = request.fromPubKey,
                timestamp = request.timestamp
            )
            listener?.invoke(CardExchangeEvent.Accepted(request.fromName, request.fromTag, request.fromInboxUuid))
            listener?.invoke(CardExchangeEvent.ContactToAdd(
                ContactMutation(
                    inboxUuid = request.fromInboxUuid,
                    cardUuid = request.fromCardUuid,
                    tag = request.fromTag,
                    defaultName = request.fromName,
                    pairTopic = pairTopic,
                    publicKey = request.fromPubKey,
                    remark = ""
                )
            ))
            true
        } catch (e: Exception) {
            listener?.invoke(CardExchangeEvent.Error("Failed to accept request: ${e.message}"))
            false
        }
    }

    fun rejectRequest(msgId: String) {
        val request = incoming.remove(msgId) ?: return
        val profile = identity.profile ?: return
        val reject = JSONObject()
            .put("type", "CARD_REJECT")
            .put("msgId", "rej_" + UUID.randomUUID())
            .put("fromName", profile.nickname)
            .put("fromTag", profile.tag)
            .put("fromCardUuid", profile.cardUuid)
            .put("timestamp", System.currentTimeMillis())
        val message = org.eclipse.paho.mqttv5.common.MqttMessage(reject.toString().toByteArray(Charsets.UTF_8))
        message.qos = 1
        mqtt.publishRaw("sys/cards/${request.fromCardUuid}", message)
    }

    fun hasPendingRequest(cardUuid: String): Boolean =
        incoming.values.any { it.fromCardUuid == cardUuid } || outgoing.containsKey("out_$cardUuid")

    fun cancelRequest(cardUuid: String) {
        outgoing.remove("out_$cardUuid")
    }

    fun getIncomingRequests(): List<CardRequest> = incoming.values.toList()

    fun computePairTopic(seed: ByteArray): String =
        "chat/pair/" + Crypto.sha256Hex(seed)
}

/** Carries a contact to add (from card accept flow) out to the ViewModel. */
data class ContactMutation(
    val inboxUuid: String,
    val cardUuid: String,
    val tag: String,
    val defaultName: String,
    val pairTopic: String = "",
    val publicKey: String = "",
    val remark: String = ""
)
