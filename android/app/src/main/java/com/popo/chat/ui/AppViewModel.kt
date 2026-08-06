package com.popo.chat.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.popo.chat.data.AppDatabase
import com.popo.chat.data.CardRequest
import com.popo.chat.data.Contact
import com.popo.chat.data.ContactStore
import com.popo.chat.data.MessageEntity
import com.popo.chat.data.MqttServer
import com.popo.chat.data.PendingMessageEntity
import com.popo.chat.data.PeopleCache
import com.popo.chat.data.Profile
import com.popo.chat.data.RoomStore
import com.popo.chat.data.ServerStore
import com.popo.chat.data.ToastMsg
import com.popo.chat.data.UnreadStore
import com.popo.chat.identity.IdentityManager
import com.popo.chat.mqtt.CardExchange
import com.popo.chat.mqtt.CardExchangeEvent
import com.popo.chat.mqtt.ContactMutation
import com.popo.chat.mqtt.MqttEvent
import com.popo.chat.mqtt.MqttManager
import com.popo.chat.util.ChatExporter
import com.popo.chat.util.Share
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Bottom navigation tabs. */
enum class View { CHAT, CONTACTS, SETTINGS }

/** Sub-state within the Chat tab. */
enum class ChatView { CHATS, PUBLIC, PRIVATE }

/** iOS-style Settings sub-pages (pushed from the grouped main list). */
enum class SettingsPage { PROFILE, IDENTITY, SERVERS, DATA, ABOUT }

data class PresenceInfo(
    val userId: String,
    val nickname: String,
    val tag: String,
    val status: String,
    val lastSeen: Long
)

data class UiState(
    val profile: Profile? = null,
    val connected: Boolean = false,
    val connecting: Boolean = true,
    val connectionText: String = "Connecting...",
    val view: View = View.CHAT,
    val chatView: ChatView = ChatView.PUBLIC,
    val showStrangers: Boolean = false,
    val currentRoom: String = MqttManager.DEFAULT_ROOM,
    val currentChatTarget: String? = null,
    val rooms: List<String> = listOf(MqttManager.DEFAULT_ROOM),
    val contacts: List<Contact> = emptyList(),
    val unread: Map<String, Int> = emptyMap(),
    val incomingRequests: List<CardRequest> = emptyList(),
    val servers: List<MqttServer> = emptyList(),
    val activeServerId: String = "emqx",
    val strangers: List<MessageEntity> = emptyList(),
    val presence: Map<String, PresenceInfo> = emptyMap(),
    val settingsPage: SettingsPage? = null
)

sealed class AppDialog {
    object None : AppDialog()
    data class CardRequest(val request: com.popo.chat.data.CardRequest) : AppDialog()
    object CreateRoom : AppDialog()
    data class Remark(val contact: Contact) : AppDialog()
    data class DeleteContact(val contact: Contact) : AppDialog()
    object Identity : AppDialog()
    object ExportFormat : AppDialog()
    object AddServer : AppDialog()
    object ImportIdentity : AppDialog()
    object ImportContacts : AppDialog()
    object ResetIdentity : AppDialog()
    object SearchResults : AppDialog()
}

/**
 * Central controller - mirrors web app.js. Owns identity, contacts, people cache,
 * MQTT routing, unread tracking, card exchange, offline queue.
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val db = AppDatabase.get(context)
    private val identity = IdentityManager(context)
    private val peopleCache = PeopleCache(context)
    private val mqtt = MqttManager(context)
    private val cardExchange = CardExchange(identity, mqtt)

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state
    private val _messages = MutableStateFlow<List<MessageEntity>>(emptyList())
    val messages: StateFlow<List<MessageEntity>> = _messages
    private val _toasts = MutableStateFlow<List<ToastMsg>>(emptyList())
    val toasts: StateFlow<List<ToastMsg>> = _toasts
    private val _searchResults = MutableStateFlow<List<MessageEntity>>(emptyList())
    val searchResults: StateFlow<List<MessageEntity>> = _searchResults
    private val _dialog = MutableStateFlow<AppDialog>(AppDialog.None)
    val dialog: StateFlow<AppDialog> = _dialog

    private val contactsStore = mutableListOf<Contact>()
    private var rooms: List<String> = listOf(MqttManager.DEFAULT_ROOM)
    private var unreadMap = HashMap<String, Int>()
    private val strangersStore = mutableListOf<MessageEntity>()

    /** Logs unhandled coroutine exceptions instead of swallowing them silently. */
    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, e ->
        android.util.Log.e("PopoVM", "Unhandled coroutine exception", e)
    }

    init {
        viewModelScope.launch(coroutineExceptionHandler) {
            try {
                // RSA-2048 key generation blocks the calling thread for seconds on
                // first launch; never run it (or the prefs JSON parsing) on Main.
                withContext(Dispatchers.IO) {
                    identity.init()
                    loadStores()
                }
                mqtt.setProfile(identity.profile!!)
                mqtt.setServerUrl(activeServerUrl())
                setupCardExchange()
                mqtt.listener = { event -> onMqttEvent(event) }
                refreshState()
                mqtt.connect()
                refreshMessages()
            } catch (e: Exception) {
                android.util.Log.e("PopoVM", "Startup failed", e)
                addToast("Startup failed: ${e.message}", "error")
            }
        }
    }

    override fun onCleared() {
        mqtt.disconnect()
        super.onCleared()
    }

    private fun loadStores() {
        contactsStore.clear()
        // Drop any corrupt/legacy records with a blank inboxUuid — they break
        // LazyColumn keys and can't route private messages anyway.
        contactsStore.addAll(ContactStore.load(context).filter { it.inboxUuid.isNotBlank() })
        rooms = RoomStore.load(context)
        unreadMap = HashMap(UnreadStore.load(context))
    }

    private fun activeServerUrl(): String {
        val servers = ServerStore.load(context)
        val active = servers.firstOrNull { it.active } ?: servers.first()
        return active.url
    }

    private fun setupCardExchange() {
        cardExchange.listener = { event ->
            viewModelScope.launch { handleCardEvent(event) }
        }
    }

    // ===== MQTT events =====

    private fun onMqttEvent(event: MqttEvent) {
        viewModelScope.launch(coroutineExceptionHandler) {
            try {
                when (event) {
                    is MqttEvent.Connected -> {
                        _state.update {
                            it.copy(connected = true, connecting = false, connectionText = "Online")
                        }
                        subscribeExistingPairTopics()
                        retryPendingMessages()
                        addToast("Connected", "success")
                    }
                    is MqttEvent.Disconnected -> {
                        _state.update { it.copy(connected = false, connecting = false, connectionText = "Offline") }
                    }
                    is MqttEvent.Reconnecting -> {
                        _state.update { it.copy(connected = false, connecting = true, connectionText = "Reconnecting...") }
                    }
                    is MqttEvent.PublicMessage -> onPublicMessage(event.roomId, event.data)
                    is MqttEvent.PrivateMessage -> onPrivateMessage(event.data)
                    is MqttEvent.PairMessage -> onPairMessage(event.topic, event.data)
                    is MqttEvent.CardMessage -> cardExchange.handleCardMessage(event.data)
                    is MqttEvent.Presence -> {
                        val info = PresenceInfo(
                            userId = event.data.optString("userId", ""),
                            nickname = event.data.optString("nickname", ""),
                            tag = event.data.optString("tag", ""),
                            status = event.data.optString("status", ""),
                            lastSeen = event.data.optLong("timestamp", System.currentTimeMillis())
                        )
                        _state.update { st ->
                            val p = HashMap(st.presence)
                            if (info.userId.isBlank()) st else {
                                p[info.userId] = info
                                st.copy(presence = p)
                            }
                        }
                    }
                    is MqttEvent.Error -> addToast(event.message, "error")
                }
            } catch (e: Exception) {
                // One malformed/unhandled message must not kill MQTT handling.
                android.util.Log.e("PopoVM", "Error handling MQTT event ${event.javaClass.simpleName}", e)
            }
        }
    }

    private suspend fun onPublicMessage(roomId: String, data: JSONObject) {
        val profile = identity.profile ?: return
        if (data.optString("senderCard", "") == profile.cardUuid) return
        val msgId = data.optString("msgId", "")
        if (msgId.isBlank() || db.messageDao().getById(msgId) != null) return
        peopleCache.update(
            data.optString("senderCard", ""),
            data.optString("senderInbox", ""),
            data.optString("senderName", ""),
            data.optString("senderTag", "")
        )
        val convKey = conversationKey("public", roomId)
        db.messageDao().insert(toEntity(data, convKey))
        if (_state.value.chatView == ChatView.PUBLIC && _state.value.currentRoom == roomId) {
            refreshMessages()
        } else {
            incrementUnread(convKey)
        }
    }

    private suspend fun onPrivateMessage(data: JSONObject) {
        val senderInbox = data.optString("senderInbox", "")
        if (senderInbox.isBlank()) return
        if (blocked(senderInbox)) return
        peopleCache.update(
            data.optString("senderCard", ""),
            senderInbox,
            data.optString("senderName", ""),
            data.optString("senderTag", "")
        )
        if (data.optString("type", "") == "CARD_ACK") {
            if (getContact(senderInbox) == null) {
                addContact(
                    ContactMutation(
                        inboxUuid = senderInbox,
                        cardUuid = "",
                        tag = data.optString("senderTag", ""),
                        defaultName = data.optString("senderName", "Unknown")
                    )
                )
                addToast("${data.optString("senderName", "")} is now a contact", "success")
            }
            return
        }
        val msgId = data.optString("msgId", "")
        if (msgId.isBlank() || db.messageDao().getById(msgId) != null) return
        val convKey = conversationKey("private", senderInbox)
        db.messageDao().insert(toEntity(data, convKey))
        val contact = getContact(senderInbox)
        if (contact != null) {
            updateLastMessage(contact, data.optString("content", ""), data.optLong("timestamp", System.currentTimeMillis()))
            if (_state.value.chatView == ChatView.PRIVATE && _state.value.currentChatTarget == senderInbox) {
                refreshMessages()
            } else {
                incrementUnread(convKey)
            }
        } else {
            handleStranger(toEntity(data, convKey))
            // A stranger you opened a chat with (via "Reply") should still see
            // the reply arrive in the open conversation.
            if (_state.value.chatView == ChatView.PRIVATE && _state.value.currentChatTarget == senderInbox) {
                refreshMessages()
            }
        }
    }

    private suspend fun onPairMessage(topic: String, data: JSONObject) {
        val msgId = data.optString("msgId", "")
        if (msgId.isBlank() || db.messageDao().getById(msgId) != null) return
        val contact = contactsStore.firstOrNull { it.pairTopic == topic } ?: return
        if (contact.isBlocked) return
        peopleCache.update(
            data.optString("senderCard", ""),
            contact.inboxUuid,
            data.optString("senderName", ""),
            data.optString("senderTag", "")
        )
        if (data.optString("type", "") == "CARD_ACK") return
        val convKey = conversationKey("private", contact.inboxUuid)
        db.messageDao().insert(toEntity(data, convKey))
        updateLastMessage(contact, data.optString("content", ""), data.optLong("timestamp", System.currentTimeMillis()))
        if (_state.value.chatView == ChatView.PRIVATE && _state.value.currentChatTarget == contact.inboxUuid) {
            refreshMessages()
        } else {
            incrementUnread(convKey)
        }
    }

    private suspend fun handleCardEvent(event: CardExchangeEvent) {
        when (event) {
            is CardExchangeEvent.RequestReceived -> {
                _state.update { it.copy(incomingRequests = it.incomingRequests + event.request) }
                _dialog.value = AppDialog.CardRequest(event.request)
            }
            is CardExchangeEvent.RequestSent ->
                addToast("Request sent to ${event.targetName} [#${event.targetTag}]", "success")
            is CardExchangeEvent.AcceptReceived -> {
                addToast("${event.fromName} accepted your request", "success")
            }
            is CardExchangeEvent.Accepted ->
                addToast("You are now friends with ${event.contactName}", "success")
            is CardExchangeEvent.Rejected ->
                addToast("${event.fromName} rejected your friend request", "warning")
            is CardExchangeEvent.AckReceived -> {}
            is CardExchangeEvent.ContactToAdd -> {
                addContact(event.mutation)
            }
            is CardExchangeEvent.Error -> addToast(event.message, "error")
        }
    }

    // ===== Sending =====

    fun sendMessage(content: String) {
        val text = content.trim()
        if (text.isEmpty()) return
        val s = _state.value
        if (!mqtt.isConnected()) {
            queueOfflineMessage(text)
            addToast("Offline - message queued", "warning")
            return
        }
        viewModelScope.launch {
            val profile = identity.profile ?: return@launch
            when (s.chatView) {
                ChatView.PUBLIC -> {
                    val msg = mqtt.sendPublicMessage(s.currentRoom, text)
                    db.messageDao().insert(toEntity(msg, conversationKey("public", s.currentRoom)))
                    if (_state.value.chatView == ChatView.PUBLIC) refreshMessages()
                }
                ChatView.PRIVATE -> {
                    val target = s.currentChatTarget ?: return@launch
                    val contact = getContact(target)
                    val msg = if (contact != null && contact.pairTopic.isNotBlank()) {
                        mqtt.sendPairMessage(contact.pairTopic, text)
                    } else {
                        mqtt.sendPrivateMessage(target, text)
                    }
                    db.messageDao().insert(toEntity(msg, conversationKey("private", target)))
                    if (_state.value.chatView == ChatView.PRIVATE) refreshMessages()
                    contact?.let { updateLastMessage(it, text, System.currentTimeMillis()) }
                }
                ChatView.CHATS -> return@launch
            }
        }
    }

    private fun queueOfflineMessage(content: String) {
        val s = _state.value
        viewModelScope.launch {
            db.pendingMessageDao().insert(
                PendingMessageEntity(
                    msgId = "pending_" + UUID.randomUUID(),
                    targetView = if (s.chatView == ChatView.PRIVATE) "PRIVATE" else "PUBLIC",
                    targetRoom = if (s.chatView == ChatView.PUBLIC) s.currentRoom else "",
                    targetInbox = if (s.chatView == ChatView.PRIVATE) s.currentChatTarget ?: "" else "",
                    pairTopic = contactsStore.firstOrNull { it.inboxUuid == s.currentChatTarget }?.pairTopic ?: "",
                    content = content,
                    type = "offline_queue",
                    timestamp = System.currentTimeMillis()
                )
            )
        }
    }

    private suspend fun retryPendingMessages() {
        val pending = db.pendingMessageDao().getAll()
        for (p in pending) {
            try {
                val profile = identity.profile ?: continue
                if (p.targetView == "PUBLIC") {
                    val msg = mqtt.sendPublicMessage(p.targetRoom.ifBlank { MqttManager.DEFAULT_ROOM }, p.content)
                    db.messageDao().insert(toEntity(msg, conversationKey("public", p.targetRoom.ifBlank { MqttManager.DEFAULT_ROOM })))
                    if (_state.value.chatView == ChatView.PUBLIC && _state.value.currentRoom == p.targetRoom) refreshMessages()
                } else if (p.targetView == "PRIVATE") {
                    val msg = if (p.pairTopic.isNotBlank()) {
                        mqtt.sendPairMessage(p.pairTopic, p.content)
                    } else {
                        mqtt.sendPrivateMessage(p.targetInbox, p.content)
                    }
                    db.messageDao().insert(toEntity(msg, conversationKey("private", p.targetInbox)))
                    if (_state.value.chatView == ChatView.PRIVATE && _state.value.currentChatTarget == p.targetInbox) refreshMessages()
                }
                db.pendingMessageDao().remove(p.msgId)
            } catch (_: Exception) {
            }
        }
    }

    private fun subscribeExistingPairTopics() {
        contactsStore.forEach { c ->
            if (c.pairTopic.isNotBlank()) mqtt.subscribePairTopic(c.pairTopic)
        }
    }

    // ===== Add contact from public message =====

    fun addFromPublicMsg(cardUuid: String, name: String, tag: String) {
        if (cardUuid.isBlank()) {
            addToast("Missing card address", "error")
            return
        }
        if (contactsStore.any { it.cardUuid == cardUuid }) {
            addToast("Already a contact", "info")
            return
        }
        if (cardExchange.hasPendingRequest(cardUuid)) {
            addToast("Request already sent", "info")
            return
        }
        if (cardExchange.sendRequest(cardUuid, name, tag)) {
            // toast emitted via RequestSent event
        }
    }

    // ===== Contacts =====

    private fun getContact(inboxUuid: String): Contact? = contactsStore.firstOrNull { it.inboxUuid == inboxUuid }

    private fun blocked(inboxUuid: String): Boolean = getContact(inboxUuid)?.isBlocked == true

    fun addContact(mutation: ContactMutation) {
        if (mutation.inboxUuid.isBlank()) return
        viewModelScope.launch {
            val existing = getContact(mutation.inboxUuid)
            if (existing != null) {
                existing.copy(
                    cardUuid = mutation.cardUuid.ifBlank { existing.cardUuid },
                    tag = mutation.tag.ifBlank { existing.tag },
                    pairTopic = mutation.pairTopic.ifBlank { existing.pairTopic },
                    publicKey = mutation.publicKey.ifBlank { existing.publicKey }
                ).let { updateContact(it) }
            } else {
                contactsStore.add(
                    Contact(
                        inboxUuid = mutation.inboxUuid,
                        cardUuid = mutation.cardUuid,
                        tag = mutation.tag,
                        defaultName = mutation.defaultName,
                        pairTopic = mutation.pairTopic,
                        publicKey = mutation.publicKey,
                        remark = mutation.remark
                    )
                )
            }
            persistContacts()
        }
    }

    private suspend fun updateContact(contact: Contact) {
        val idx = contactsStore.indexOfFirst { it.inboxUuid == contact.inboxUuid }
        if (idx >= 0) contactsStore[idx] = contact
    }

    private suspend fun updateLastMessage(contact: Contact, content: String, timestamp: Long) {
        updateContact(contact.copy(lastMessage = content, lastMessageTime = timestamp))
        persistContacts()
    }

    private fun persistContacts() {
        ContactStore.save(context, contactsStore)
        refreshContacts()
    }

    fun setRemark(inboxUuid: String, remark: String) {
        viewModelScope.launch {
            val c = getContact(inboxUuid) ?: return@launch
            updateContact(c.copy(remark = remark.take(30)))
            persistContacts()
            _dialog.value = AppDialog.None
        }
    }

    fun deleteContact(inboxUuid: String) {
        viewModelScope.launch {
            contactsStore.removeAll { it.inboxUuid == inboxUuid }
            persistContacts()
            _dialog.value = AppDialog.None
            if (_state.value.chatView == ChatView.PRIVATE && _state.value.currentChatTarget == inboxUuid) {
                showContacts()
            }
        }
    }

    fun blockContact(inboxUuid: String, blocked: Boolean) {
        viewModelScope.launch {
            val c = getContact(inboxUuid) ?: return@launch
            updateContact(c.copy(isBlocked = blocked))
            persistContacts()
            addToast(if (blocked) "Contact blocked" else "Contact unblocked", "info")
        }
    }

    fun toggleBlock(inboxUuid: String) {
        val c = getContact(inboxUuid) ?: return
        blockContact(inboxUuid, !c.isBlocked)
    }

    fun exportContacts() {
        val data = JSONObject().put(
            "contacts",
            JSONArray().also { arr -> contactsStore.forEach { arr.put(it.toJson()) } }
        ).toString(2)
        Share.text(context, "Popo Contacts", data)
    }

    fun importContacts(json: String): Int {
        var added = 0
        return try {
            val arr = JSONObject(json).optJSONArray("contacts") ?: return 0
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val inbox = o.optString("inboxUuid", "")
                if (inbox.isNotBlank() && getContact(inbox) == null) {
                    contactsStore.add(
                        Contact(
                            inboxUuid = inbox,
                            cardUuid = o.optString("cardUuid", ""),
                            tag = o.optString("tag", ""),
                            defaultName = o.optString("defaultName", "Unknown"),
                            remark = o.optString("remark", ""),
                            pairTopic = o.optString("pairTopic", ""),
                            publicKey = o.optString("publicKey", ""),
                            addedAt = o.optLong("addedAt", System.currentTimeMillis()),
                            isBlocked = o.optBoolean("isBlocked", false)
                        )
                    )
                    added++
                }
            }
            persistContacts()
            added
        } catch (e: Exception) {
            0
        }
    }

    // ===== Rooms =====

    fun switchRoom(roomId: String) {
        if (_state.value.currentRoom == roomId && _state.value.chatView == ChatView.PUBLIC) return
        mqtt.subscribeRoom(roomId)
        _state.update { it.copy(currentRoom = roomId, chatView = ChatView.PUBLIC, view = View.CHAT) }
        viewModelScope.launch { refreshMessages() }
    }

    fun openPublic() {
        _state.update { it.copy(chatView = ChatView.PUBLIC, view = View.CHAT) }
        viewModelScope.launch { refreshMessages() }
    }

    fun createRoom(nameRaw: String) {
        val name = nameRaw.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "")
        if (name.isBlank() || name.length > 30) {
            addToast("Invalid room name", "warning")
            return
        }
        if (rooms.contains(name)) {
            addToast("Room already exists", "info")
            _dialog.value = AppDialog.None
            return
        }
        rooms = rooms + name
        RoomStore.save(context, rooms)
        _state.update { it.copy(rooms = rooms) }
        _dialog.value = AppDialog.None
        switchRoom(name)
    }

    fun leaveRoom(roomId: String) {
        if (roomId == MqttManager.DEFAULT_ROOM) {
            addToast("Cannot leave default room", "warning")
            return
        }
        mqtt.unsubscribeRoom(roomId)
        rooms = rooms.filter { it != roomId }
        RoomStore.save(context, rooms)
        _state.update { it.copy(rooms = rooms) }
        if (_state.value.currentRoom == roomId) switchRoom(MqttManager.DEFAULT_ROOM)
    }

    // ===== Views (bottom tabs) =====

    /** Bottom bar selection. Tapping the Chat tab pops to the chats list. */
    fun onTabSelected(view: View) {
        when (view) {
            View.CHAT -> showChats()
            View.CONTACTS -> showContacts()
            View.SETTINGS -> showSettings()
        }
    }

    fun showChats() {
        _state.update { it.copy(view = View.CHAT, chatView = ChatView.CHATS) }
    }

    fun openChat(inboxUuid: String) {
        _state.update { it.copy(view = View.CHAT, chatView = ChatView.PRIVATE, currentChatTarget = inboxUuid) }
        clearUnread(conversationKey("private", inboxUuid))
        viewModelScope.launch { refreshMessages() }
    }

    /**
     * Open a private chat by the contact's public card address. Public messages
     * deliberately omit senderInbox (privacy), so the contact's inbox must be
     * resolved from the stored contact record.
     */
    fun openChatByCard(cardUuid: String) {
        val contact = contactsStore.firstOrNull { it.cardUuid == cardUuid && it.inboxUuid.isNotBlank() }
        if (contact != null) openChat(contact.inboxUuid)
    }

    fun showContacts() {
        _state.update { it.copy(view = View.CONTACTS, showStrangers = false) }
    }

    fun showSettings() {
        _state.update { it.copy(view = View.SETTINGS) }
    }

    // ===== Settings sub-pages (iOS-style push) =====

    fun openSettingsPage(page: SettingsPage) {
        _state.update { it.copy(settingsPage = page) }
    }

    fun closeSettingsPage() {
        _state.update { it.copy(settingsPage = null) }
    }

    fun showStrangers() {
        _state.update { it.copy(view = View.CONTACTS, showStrangers = true) }
    }

    private fun currentConversationKey(): String {
        val s = _state.value
        return when (s.chatView) {
            ChatView.PUBLIC -> conversationKey("public", s.currentRoom)
            ChatView.PRIVATE -> conversationKey("private", s.currentChatTarget ?: "")
            ChatView.CHATS -> conversationKey("public", s.currentRoom)
        }
    }

    fun conversationKey(type: String, id: String): String = "$type:$id"

    private suspend fun refreshMessages() {
        val key = currentConversationKey()
        _messages.value = db.messageDao().getMessages(key, 200)
    }

    // ===== Unread =====

    private fun incrementUnread(key: String) {
        unreadMap[key] = (unreadMap[key] ?: 0) + 1
        UnreadStore.save(context, unreadMap)
        refreshState()
    }

    private fun clearUnread(key: String) {
        if (unreadMap.containsKey(key)) {
            unreadMap.remove(key)
            UnreadStore.save(context, unreadMap)
            refreshState()
        }
    }

    fun getUnread(key: String): Int = unreadMap[key] ?: 0

    fun unreadFor(inboxUuid: String): Int = getUnread(conversationKey("private", inboxUuid))

    fun isOnline(inboxUuid: String): Boolean =
        _state.value.presence[inboxUuid]?.let { it.status == "online" || it.lastSeen > System.currentTimeMillis() - 90_000 } == true

    // ===== Strangers =====

    private fun handleStranger(entity: MessageEntity) {
        if (entity.msgId.isBlank()) return
        if (strangersStore.any { it.msgId == entity.msgId }) return
        strangersStore.add(entity)
        refreshState()
    }

    fun ignoreStranger(msgId: String) {
        strangersStore.removeAll { it.msgId == msgId }
        refreshState()
    }

    fun replyToStranger(entity: MessageEntity) {
        if (entity.senderInbox.isNotBlank()) openChat(entity.senderInbox)
    }

    fun addStrangerContact(entity: MessageEntity) {
        if (entity.senderCard.isNotBlank()) {
            addFromPublicMsg(entity.senderCard, entity.senderName, entity.senderTag)
        } else if (entity.senderInbox.isNotBlank()) {
            addContact(
                ContactMutation(
                    inboxUuid = entity.senderInbox,
                    cardUuid = "",
                    tag = entity.senderTag,
                    defaultName = entity.senderName.ifBlank { "Unknown" }
                )
            )
            addToast("${entity.senderName} added to contacts", "success")
        }
    }

    // ===== Identity =====

    fun updateNickname(name: String) {
        val error = identity.updateNickname(name)
        if (error != null) {
            addToast(error, "warning")
            return
        }
        refreshState()
        addToast("Nickname updated", "success")
    }

    fun exportIdentity() {
        try {
            Share.text(context, "Popo Identity", identity.exportJson())
        } catch (e: Exception) {
            addToast("Export failed: ${e.message}", "error")
        }
    }

    fun importIdentity(json: String): Boolean {
        return try {
            identity.importJson(json)
            mqtt.setProfile(identity.profile!!)
            mqtt.connect()
            refreshState()
            addToast("Identity imported", "success")
            _dialog.value = AppDialog.None
            true
        } catch (e: Exception) {
            addToast("Failed to import identity: ${e.message}", "error")
            false
        }
    }

    fun resetIdentity() {
        identity.resetAll()
        viewModelScope.launch {
            identity.init()
            contactsStore.clear()
            rooms = listOf(MqttManager.DEFAULT_ROOM)
            unreadMap = HashMap()
            strangersStore.clear()
            RoomStore.save(context, rooms)
            UnreadStore.save(context, unreadMap)
            ContactStore.save(context, contactsStore)
            mqtt.setProfile(identity.profile!!)
            mqtt.connect()
            refreshState()
            addToast("Identity reset", "info")
        }
    }

    // ===== Servers =====

    fun addServer(name: String, url: String) {
        val trimmedUrl = url.trim()
        val valid = listOf("tcp://", "ssl://", "ws://", "wss://").any { trimmedUrl.startsWith(it) }
        if (name.isBlank() || !valid) {
            addToast("Invalid server URL (use tcp:// ssl:// ws:// wss://)", "warning")
            return
        }
        val servers = ServerStore.load(context).map { it.copy(active = false) }.toMutableList()
        val id = "srv_" + UUID.randomUUID().toString().substring(0, 8)
        servers.add(MqttServer(id = id, name = name.trim(), url = trimmedUrl, active = true))
        ServerStore.save(context, servers)
        _state.update { it.copy(servers = servers, activeServerId = id) }
        mqtt.setServerUrl(trimmedUrl)
        mqtt.connect()
        addToast("Server added", "success")
        _dialog.value = AppDialog.None
    }

    fun switchServer(id: String) {
        val servers = ServerStore.load(context).map { it.copy(active = it.id == id) }
        ServerStore.save(context, servers)
        val active = servers.firstOrNull { it.active } ?: return
        _state.update { it.copy(servers = servers, activeServerId = id) }
        mqtt.setServerUrl(active.url)
        mqtt.connect()
    }

    fun removeServer(id: String) {
        val servers = ServerStore.load(context).toMutableList()
        if (servers.size <= 1) {
            addToast("Cannot remove the last server", "warning")
            return
        }
        val wasActive = servers.firstOrNull { it.id == id }?.active == true
        servers.removeAll { it.id == id }
        if (wasActive) servers[0] = servers[0].copy(active = true)
        ServerStore.save(context, servers)
        _state.update { it.copy(servers = servers, activeServerId = servers.firstOrNull { it.active }?.id ?: servers[0].id) }
        mqtt.setServerUrl(servers.firstOrNull { it.active }!!.url)
        mqtt.connect()
    }

    // ===== Export / clear / search =====

    fun exportChat(format: String) {
        viewModelScope.launch {
            val targetName = when (_state.value.chatView) {
                ChatView.PUBLIC -> _state.value.currentRoom
                ChatView.PRIVATE -> resolveDisplayName(_state.value.currentChatTarget ?: "")
                ChatView.CHATS -> "chat"
            }
            val msgs = db.messageDao().getMessages(currentConversationKey(), 10000)
            val stamp = System.currentTimeMillis() / 1000
            try {
                when (format) {
                    "json" -> Share.file(context, "popo-export-$stamp.json", ChatExporter.toJson(msgs), "application/json")
                    "html" -> Share.file(context, "popo-export-$stamp.html", ChatExporter.toHtml(targetName, msgs), "text/html")
                    else -> Share.file(context, "popo-export-$stamp.md", ChatExporter.toMarkdown(targetName, msgs), "text/markdown")
                }
            } catch (e: Exception) {
                addToast("Export failed: ${e.message}", "error")
            }
            _dialog.value = AppDialog.None
        }
    }

    fun clearConversation() {
        viewModelScope.launch {
            db.messageDao().clearConversation(currentConversationKey())
            refreshMessages()
            addToast("Conversation cleared", "info")
        }
    }

    fun searchChat(query: String, conversationOnly: Boolean) {
        viewModelScope.launch {
            if (query.isBlank()) {
                _searchResults.value = emptyList()
                return@launch
            }
            val conv = if (conversationOnly) currentConversationKey() else null
            _searchResults.value = db.messageDao().search(query.trim(), conv)
        }
    }

    // ===== Display name resolution (mirrors web getSenderDisplayName) =====

    fun resolveDisplayName(senderInbox: String): String {
        val contact = getContact(senderInbox)
        if (contact != null) return contact.displayName
        val cached = peopleCache.getDisplayName("", senderInbox)
        if (cached != null) return cached
        return "Unknown"
    }

    fun resolveMsgDisplayName(msg: MessageEntity): String {
        if (msg.senderCard.isNotBlank()) {
            val contact = contactsStore.firstOrNull { it.cardUuid == msg.senderCard }
            if (contact != null) return contact.displayName
        }
        val cached = peopleCache.getDisplayName(msg.senderCard, msg.senderInbox)
        if (cached != null) return cached
        return if (msg.senderTag.isNotBlank()) "${msg.senderName} [#${msg.senderTag}]" else msg.senderName
    }

    fun resolveAvatarColor(cardUuid: String): Long = colorFromString(cardUuid)

    fun isKnownContact(cardUuid: String): Boolean =
        cardUuid.isNotBlank() && contactsStore.any { it.cardUuid == cardUuid }

    fun isSelf(msg: MessageEntity): Boolean =
        msg.senderCard.isNotBlank() && msg.senderCard == identity.profile?.cardUuid

    // ===== State helpers =====

    private fun refreshContacts() {
        _state.update { it.copy(contacts = contactsStore.sortedByDescending { c -> c.lastMessageTime }.sortedBy { c -> c.isBlocked }) }
    }

    private fun refreshState() {
        refreshContacts()
        _state.update { st ->
            st.copy(
                profile = identity.profile,
                rooms = rooms,
                unread = unreadMap.toMap(),
                incomingRequests = cardExchange.getIncomingRequests(),
                servers = ServerStore.load(context),
                strangers = strangersStore.toList()
            )
        }
    }

    fun addToast(message: String, type: String = "info") {
        val id = System.nanoTime()
        _toasts.update { it + ToastMsg(id, message, type) }
        viewModelScope.launch {
            kotlinx.coroutines.delay(3000)
            _toasts.update { list -> list.filterNot { t -> t.id == id } }
        }
    }

    fun dismissToast(id: Long) {
        _toasts.update { it.filterNot { t -> t.id == id } }
    }

    // ===== Dialogs =====

    fun showDialog(dialog: AppDialog) {
        _dialog.value = dialog
    }

    fun showSearchResults() {
        _dialog.value = AppDialog.SearchResults
    }

    fun dismissDialog() {
        _dialog.value = AppDialog.None
    }

    fun acceptCurrentRequest() {
        val d = _dialog.value as? AppDialog.CardRequest ?: return
        cardExchange.acceptRequest(d.request.msgId)
        _state.update { it.copy(incomingRequests = it.incomingRequests.filterNot { r -> r.msgId == d.request.msgId }) }
        _dialog.value = AppDialog.None
    }

    fun rejectCurrentRequest() {
        val d = _dialog.value as? AppDialog.CardRequest ?: return
        cardExchange.rejectRequest(d.request.msgId)
        _state.update { it.copy(incomingRequests = it.incomingRequests.filterNot { r -> r.msgId == d.request.msgId }) }
        _dialog.value = AppDialog.None
    }

    // ===== Mapping helpers =====

    private fun toEntity(data: JSONObject, conversation: String): MessageEntity =
        MessageEntity(
            msgId = data.optString("msgId", UUID.randomUUID().toString()),
            conversation = conversation,
            senderCard = data.optString("senderCard", ""),
            senderInbox = data.optString("senderInbox", ""),
            senderName = data.optString("senderName", "Unknown"),
            senderTag = data.optString("senderTag", ""),
            type = data.optString("type", "text"),
            content = data.optString("content", ""),
            timestamp = data.optLong("timestamp", System.currentTimeMillis())
        )

    private fun colorFromString(s: String): Long {
        var hash = 0
        for (c in s) hash = (hash * 31 + c.code) and 0x7fffffff
        return hash.toLong()
    }

    private fun Contact.toJson(): JSONObject =
        JSONObject()
            .put("inboxUuid", inboxUuid)
            .put("cardUuid", cardUuid)
            .put("tag", tag)
            .put("defaultName", defaultName)
            .put("remark", remark)
            .put("pairTopic", pairTopic)
            .put("publicKey", publicKey)
            .put("addedAt", addedAt)
            .put("isBlocked", isBlocked)
            .put("lastMessage", lastMessage ?: JSONObject.NULL)
            .put("lastMessageTime", lastMessageTime)
}
