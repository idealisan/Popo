package com.popo.chat.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * SharedPreferences-backed stores. Keys mirror the web app's localStorage keys
 * (popo_profile, popo_contacts, popo_rooms, popo_unread, popo_people_cache, popo_mqtt_servers).
 */
object Prefs {
    private const val NAME = "popo_prefs"
    const val KEY_PROFILE = "popo_profile"
    const val KEY_CONTACTS = "popo_contacts"
    const val KEY_ROOMS = "popo_rooms"
    const val KEY_UNREAD = "popo_unread"
    const val KEY_PEOPLE_CACHE = "popo_people_cache"
    const val KEY_SERVERS = "popo_mqtt_servers"

    private fun sp(context: Context) =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getString(context: Context, key: String, def: String = ""): String =
        sp(context).getString(key, def) ?: def

    fun putString(context: Context, key: String, value: String) {
        sp(context).edit().putString(key, value).apply()
    }

    fun remove(context: Context, key: String) {
        sp(context).edit().remove(key).apply()
    }

    fun clearAll(context: Context) {
        sp(context).edit().clear().apply()
    }
}

object ProfileStore {
    fun load(context: Context): Profile? {
        val raw = Prefs.getString(context, Prefs.KEY_PROFILE)
        if (raw.isBlank()) return null
        return try {
            val o = JSONObject(raw)
            Profile(
                version = o.optString("version", "1.0"),
                nickname = o.getString("nickname"),
                tag = o.getString("tag"),
                inboxUuid = o.getString("inboxUuid"),
                cardUuid = o.getString("cardUuid"),
                clientId = o.getString("clientId"),
                publicKey = o.optString("publicKey", ""),
                privateKey = o.optString("privateKey", ""),
                createdAt = o.optLong("createdAt", System.currentTimeMillis())
            )
        } catch (e: Exception) {
            null
        }
    }

    fun save(context: Context, profile: Profile) {
        val o = JSONObject()
        o.put("version", profile.version)
        o.put("nickname", profile.nickname)
        o.put("tag", profile.tag)
        o.put("inboxUuid", profile.inboxUuid)
        o.put("cardUuid", profile.cardUuid)
        o.put("clientId", profile.clientId)
        o.put("publicKey", profile.publicKey)
        o.put("privateKey", profile.privateKey)
        o.put("createdAt", profile.createdAt)
        Prefs.putString(context, Prefs.KEY_PROFILE, o.toString())
    }
}

object ContactStore {
    fun load(context: Context): List<Contact> {
        val raw = Prefs.getString(context, Prefs.KEY_CONTACTS)
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONObject(raw).optJSONArray("contacts") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        Contact(
                            inboxUuid = o.getString("inboxUuid"),
                            cardUuid = o.optString("cardUuid", ""),
                            tag = o.optString("tag", ""),
                            defaultName = o.optString("defaultName", "Unknown"),
                            remark = o.optString("remark", ""),
                            pairTopic = o.optString("pairTopic", ""),
                            publicKey = o.optString("publicKey", ""),
                            addedAt = o.optLong("addedAt", System.currentTimeMillis()),
                            isBlocked = o.optBoolean("isBlocked", false),
                            lastMessage = if (o.has("lastMessage")) o.optString("lastMessage") else null,
                            lastMessageTime = o.optLong("lastMessageTime", 0)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, contacts: List<Contact>) {
        val arr = JSONArray()
        contacts.forEach { c ->
            val o = JSONObject()
            o.put("inboxUuid", c.inboxUuid)
            o.put("cardUuid", c.cardUuid)
            o.put("tag", c.tag)
            o.put("defaultName", c.defaultName)
            o.put("remark", c.remark)
            o.put("pairTopic", c.pairTopic)
            o.put("publicKey", c.publicKey)
            o.put("addedAt", c.addedAt)
            o.put("isBlocked", c.isBlocked)
            if (c.lastMessage != null) o.put("lastMessage", c.lastMessage)
            o.put("lastMessageTime", c.lastMessageTime)
            arr.put(o)
        }
        Prefs.putString(context, Prefs.KEY_CONTACTS, JSONObject().put("contacts", arr).toString())
    }
}

object RoomStore {
    fun load(context: Context): List<String> {
        val raw = Prefs.getString(context, Prefs.KEY_ROOMS)
        if (raw.isBlank()) return listOf("default")
        return try {
            val arr = JSONArray(raw)
            if (arr.length() == 0) listOf("default") else (0 until arr.length()).map { arr.getString(it) }
        } catch (e: Exception) {
            listOf("default")
        }
    }

    fun save(context: Context, rooms: List<String>) {
        val arr = JSONArray()
        rooms.forEach { arr.put(it) }
        Prefs.putString(context, Prefs.KEY_ROOMS, arr.toString())
    }
}

object UnreadStore {
    fun load(context: Context): Map<String, Int> {
        val raw = Prefs.getString(context, Prefs.KEY_UNREAD)
        if (raw.isBlank()) return emptyMap()
        return try {
            val o = JSONObject(raw)
            val result = HashMap<String, Int>()
            o.keys().forEach { k -> result[k] = o.optInt(k, 0) }
            result
        } catch (e: Exception) {
            emptyMap()
        }
    }

    fun save(context: Context, unread: Map<String, Int>) {
        val o = JSONObject()
        unread.forEach { (k, v) -> o.put(k, v) }
        Prefs.putString(context, Prefs.KEY_UNREAD, o.toString())
    }
}

/** Distributed people info cache - mirrors web PeopleCache (keyed by cardUuid and inboxUuid). */
object PeopleCacheStore {
    data class Entry(val name: String, val tag: String, val inboxUuid: String, val cardUuid: String)

    private fun parse(arr: JSONArray?): HashMap<String, Entry> {
        val result = HashMap<String, Entry>()
        if (arr == null) return result
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("key", "")
            if (key.isBlank()) continue
            result[key] = Entry(
                name = o.optString("name", "Unknown"),
                tag = o.optString("tag", ""),
                inboxUuid = o.optString("inboxUuid", ""),
                cardUuid = o.optString("cardUuid", "")
            )
        }
        return result
    }

    fun load(context: Context): Pair<HashMap<String, Entry>, HashMap<String, Entry>> {
        val raw = Prefs.getString(context, Prefs.KEY_PEOPLE_CACHE)
        if (raw.isBlank()) return Pair(HashMap(), HashMap())
        return try {
            val o = JSONObject(raw)
            Pair(parse(o.optJSONArray("byCard")), parse(o.optJSONArray("byInbox")))
        } catch (e: Exception) {
            Pair(HashMap(), HashMap())
        }
    }

    fun save(
        context: Context,
        byCard: Map<String, Entry>,
        byInbox: Map<String, Entry>
    ) {
        fun toArr(m: Map<String, Entry>): JSONArray {
            val arr = JSONArray()
            m.forEach { (key, e) ->
                arr.put(
                    JSONObject()
                        .put("key", key)
                        .put("name", e.name)
                        .put("tag", e.tag)
                        .put("inboxUuid", e.inboxUuid)
                        .put("cardUuid", e.cardUuid)
                )
            }
            return arr
        }
        val o = JSONObject()
        o.put("byCard", toArr(byCard))
        o.put("byInbox", toArr(byInbox))
        Prefs.putString(context, Prefs.KEY_PEOPLE_CACHE, o.toString())
    }
}

object ServerStore {
    private val DEFAULT_SERVERS = listOf(
        MqttServer(id = "emqx", name = "EMQX Public", url = "tcp://broker.emqx.io:1883", active = true)
    )

    fun load(context: Context): List<MqttServer> {
        val raw = Prefs.getString(context, Prefs.KEY_SERVERS)
        if (raw.isBlank()) return DEFAULT_SERVERS
        return try {
            val arr = JSONArray(raw)
            if (arr.length() == 0) DEFAULT_SERVERS else (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                MqttServer(
                    id = o.getString("id"),
                    name = o.optString("name", "Server"),
                    url = o.getString("url"),
                    active = o.optBoolean("active", false)
                )
            }
        } catch (e: Exception) {
            DEFAULT_SERVERS
        }
    }

    fun save(context: Context, servers: List<MqttServer>) {
        val arr = JSONArray()
        servers.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("name", s.name).put("url", s.url).put("active", s.active))
        }
        Prefs.putString(context, Prefs.KEY_SERVERS, arr.toString())
    }
}
