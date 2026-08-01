package com.popo.chat.identity

import android.content.Context
import com.popo.chat.data.Prefs
import com.popo.chat.data.Profile
import com.popo.chat.data.ProfileStore
import org.json.JSONObject
import java.util.UUID

/**
 * Mirrors web identity.js: profile generation, fingerprint, RSA keys,
 * nickname validation, import/export/reset.
 */
class IdentityManager(private val context: Context) {

    var profile: Profile? = null
        private set

    fun init(): Profile {
        val loaded = ProfileStore.load(context)
        profile = loaded ?: generateNewProfile()
        ProfileStore.save(context, profile!!)
        return profile!!
    }

    fun generateNewProfile(): Profile {
        val inboxUuid = "inbox_" + UUID.randomUUID()
        val cardUuid = "card_" + UUID.randomUUID()
        val clientId = "client_" + UUID.randomUUID()
        val nickname = "User" + (1000..9999).random()
        val tag = Crypto.fingerprint(inboxUuid)
        val keyPair = Crypto.generateKeyPair()
        val pub = Crypto.exportPublicKeyPem(keyPair.public)
        val priv = Crypto.exportPrivateKeyPem(keyPair.private)
        return Profile(
            nickname = nickname,
            tag = tag,
            inboxUuid = inboxUuid,
            cardUuid = cardUuid,
            clientId = clientId,
            publicKey = pub,
            privateKey = priv
        )
    }

    fun validateNickname(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return "Nickname cannot be empty"
        if (trimmed.length < 2) return "Nickname must be at least 2 characters"
        if (trimmed.length > 20) return "Nickname must be 20 characters or less"
        if (Regex("[<>&\"'/\\\\]").containsMatchIn(trimmed)) return "Nickname contains invalid characters"
        return null
    }

    /** Returns error message or null on success. */
    fun updateNickname(newNickname: String): String? {
        val p = profile ?: return "No profile"
        val error = validateNickname(newNickname)
        if (error != null) return error
        p.copy(nickname = newNickname.trim()).let { profile = it }
        ProfileStore.save(context, profile!!)
        return null
    }

    fun getDisplayName(): String {
        val p = profile ?: return "Unknown"
        return "${p.nickname} [#${p.tag}]"
    }

    fun exportJson(): String {
        val p = profile ?: return "{}"
        return JSONObject()
            .put("version", p.version)
            .put("nickname", p.nickname)
            .put("tag", p.tag)
            .put("inboxUuid", p.inboxUuid)
            .put("cardUuid", p.cardUuid)
            .put("clientId", p.clientId)
            .put("publicKey", p.publicKey)
            .put("privateKey", p.privateKey)
            .put("createdAt", p.createdAt)
            .toString()
    }

    @Throws(Exception::class)
    fun importJson(json: String): Profile {
        val o = JSONObject(json)
        val inboxUuid = o.optString("inboxUuid", "")
        val cardUuid = o.optString("cardUuid", "")
        val clientId = o.optString("clientId", "")
        if (inboxUuid.isBlank() || cardUuid.isBlank() || clientId.isBlank()) {
            throw IllegalArgumentException("Invalid identity data: missing required fields")
        }
        var pub = o.optString("publicKey", "")
        var priv = o.optString("privateKey", "")
        if (pub.isBlank() || priv.isBlank()) {
            // Mirror web: regenerate keys if missing.
            val keyPair = Crypto.generateKeyPair()
            pub = Crypto.exportPublicKeyPem(keyPair.public)
            priv = Crypto.exportPrivateKeyPem(keyPair.private)
        }
        val p = Profile(
            version = o.optString("version", "1.0"),
            nickname = o.optString("nickname", "ImportedUser"),
            tag = Crypto.fingerprint(inboxUuid),
            inboxUuid = inboxUuid,
            cardUuid = cardUuid,
            clientId = clientId,
            publicKey = pub,
            privateKey = priv,
            createdAt = o.optLong("createdAt", System.currentTimeMillis())
        )
        profile = p
        ProfileStore.save(context, p)
        return p
    }

    /** Mirrors web resetIdentity(): wipes profile + all popo_* keys. */
    fun resetAll() {
        Prefs.remove(context, Prefs.KEY_PROFILE)
        Prefs.remove(context, Prefs.KEY_CONTACTS)
        Prefs.remove(context, Prefs.KEY_ROOMS)
        Prefs.remove(context, Prefs.KEY_UNREAD)
        Prefs.remove(context, Prefs.KEY_PEOPLE_CACHE)
        Prefs.remove(context, Prefs.KEY_SERVERS)
        profile = null
    }
}
