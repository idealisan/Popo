/**
 * App Module - Main application controller
 */

class App {
  constructor() {
    this.identity = new IdentityManager();
    this.contacts = new ContactsManager();
    this.peopleCache = new PeopleCache();
    this.chatStore = new ChatStore();
    this.mqtt = new MQTTManager();
    this.cardExchange = null;

    this.currentView = 'public';
    this.currentChatTarget = null;
    this.currentRoom = MQTT_CONFIG.DEFAULT_ROOM;
    this.presenceCache = new Map();
    this.unreadCounts = this.loadUnread();
    this.roomList = this.loadRooms();
    this.selectedContacts = new Set();
    this.contactMenuTarget = null;
  }

  loadUnread() {
    try {
      return JSON.parse(localStorage.getItem(STORAGE_KEYS.UNREAD) || '{}');
    } catch { return {}; }
  }

  saveUnread() {
    localStorage.setItem(STORAGE_KEYS.UNREAD, JSON.stringify(this.unreadCounts));
  }

  loadRooms() {
    try {
      const raw = JSON.parse(localStorage.getItem(STORAGE_KEYS.ROOMS) || '[]');
      return raw.length ? raw : [MQTT_CONFIG.DEFAULT_ROOM];
    } catch { return [MQTT_CONFIG.DEFAULT_ROOM]; }
  }

  saveRooms() {
    localStorage.setItem(STORAGE_KEYS.ROOMS, JSON.stringify(this.roomList));
  }

  async init() {
    try {
      await this.identity.init();
      await this.chatStore.init();
      this.mqtt.setProfile(this.identity.profile);
      this.cardExchange = new CardExchangeManager(this.mqtt, this.contacts, this.identity);

      this.setupMQTTListeners();
      this.setupUIListeners();
      this.updateIdentityUI();
      this.renderContactsList();
      this.renderRoomList();
      this.renderPublicChat();
      this.mqtt.connect();
      this.showView('public');
    } catch (err) {
      console.error('Init failed:', err);
      this.showToast('Failed to initialize: ' + err.message, 'error');
    }
  }

  // ===== MQTT Listeners =====

  setupMQTTListeners() {
    this.mqtt.on('connected', () => {
      this.updateConnectionStatus(true);
      this.showToast('Connected', 'success');
      this.subscribeExistingPairTopics();
      this.retryPendingMessages();
    });

    this.mqtt.on('disconnected', () => this.updateConnectionStatus(false));
    this.mqtt.on('reconnecting', () => this.updateConnectionStatus(false, 'Reconnecting...'));

    this.mqtt.on('public_message', async (data) => {
      const msg = data.data;
      if (msg.senderCard === this.identity.profile.cardUuid) return;
      if (await this.chatStore.hasMessage(msg.msgId)) return;
      this.peopleCache.update(msg.senderCard, msg.senderInbox, msg.senderName, msg.senderTag);
      const conversationKey = this.chatStore.getConversationKey('public', msg.roomId || 'default');
      msg.conversation = conversationKey;
      await this.chatStore.saveMessage(msg);
      if (this.currentView === 'public' && this.currentRoom === (msg.roomId || 'default')) {
        this.appendMessage(msg, false);
      } else {
        this.incrementUnread(conversationKey);
      }
    });

    this.mqtt.on('pair_message', async (data) => {
      const msg = data.data;
      const topic = data.topic;
      if (await this.chatStore.hasMessage(msg.msgId)) return;
      const contact = this.contacts.getAll().find(c => c.pairTopic === topic);
      if (!contact) return;
      if (this.contacts.isBlocked(contact.inboxUuid)) return;
      this.peopleCache.update(msg.senderCard || '', contact.inboxUuid, msg.senderName, msg.senderTag);
      if (msg.type === 'CARD_ACK') return;
      const conversationKey = this.chatStore.getConversationKey('private', contact.inboxUuid);
      msg.conversation = conversationKey;
      await this.chatStore.saveMessage(msg);
      this.contacts.updateLastMessage(contact.inboxUuid, msg.content, msg.timestamp);
      if (this.currentView === 'private' && this.currentChatTarget === contact.inboxUuid) {
        this.appendMessage(msg, false);
      } else {
        this.incrementUnread(conversationKey);
      }
      this.renderContactsList();
    });

    this.mqtt.on('private_message', async (data) => {
      const msg = data.data;
      if (await this.chatStore.hasMessage(msg.msgId)) return;
      const senderInbox = msg.senderInbox;
      if (this.contacts.isBlocked(senderInbox)) return;
      this.peopleCache.update(msg.senderCard || '', senderInbox, msg.senderName, msg.senderTag);

      if (msg.type === 'CARD_ACK') {
        if (!this.contacts.exists(senderInbox)) {
          this.contacts.add({ inboxUuid: senderInbox, cardUuid: '', tag: msg.senderTag, defaultName: msg.senderName, remark: '' });
          this.renderContactsList();
          this.showToast(`${msg.senderName} is now a contact`, 'success');
        }
        return;
      }

      const conversationKey = this.chatStore.getConversationKey('private', senderInbox);
      msg.conversation = conversationKey;
      await this.chatStore.saveMessage(msg);

      if (this.contacts.exists(senderInbox)) {
        this.contacts.updateLastMessage(senderInbox, msg.content, msg.timestamp);
        if (this.currentView === 'private' && this.currentChatTarget === senderInbox) {
          this.appendMessage(msg, false);
        } else {
          this.incrementUnread(conversationKey);
        }
        this.renderContactsList();
      } else {
        this.handleStrangerMessage(msg);
      }
    });

    this.mqtt.on('presence', (data) => {
      this.presenceCache.set(data.userId, { status: data.status, nickname: data.nickname, tag: data.tag, lastSeen: data.timestamp });
      this.updatePresenceUI(data.userId, data.status);
    });

    this.mqtt.on('error', (err) => console.error('MQTT error:', err));
  }

  setupUIListeners() {
    window.addEventListener('card-request-received', (e) => this.handleIncomingCardRequest(e.detail));
    window.addEventListener('card-request-sent', (e) => this.showToast(`Request sent to ${e.detail.targetName}`, 'success'));
    window.addEventListener('card-accept-received', (e) => {
      this.showToast(`${e.detail.fromName} accepted your request`, 'success');
      this.renderContactsList();
    });
    window.addEventListener('card-received-reject', (e) => {
      this.showToast(`${e.detail.fromName} rejected your friend request`, 'warning');
      this.renderContactsList();
    });
    window.addEventListener('card-accepted', (e) => {
      this.showToast(`You are now friends with ${e.detail.contactName}`, 'success');
      this.renderContactsList();
    });
    window.addEventListener('card-ack-received', (e) => {
      this.renderContactsList();
    });

    document.getElementById('messageInput').addEventListener('keydown', (e) => {
      if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); this.sendMessage(); }
    });

    document.addEventListener('click', (e) => {
      if (!e.target.closest('.context-menu') && !e.target.closest('.btn-icon')) {
        this.closeContextMenu();
      }
      if (!e.target.closest('.room-menu-wrap')) {
        this.closeRoomMenu();
      }
    });
  }

  // ===== Unread Management =====

  incrementUnread(conversationKey) {
    this.unreadCounts[conversationKey] = (this.unreadCounts[conversationKey] || 0) + 1;
    this.saveUnread();
    this.updateUnreadBadges();
  }

  clearUnread(conversationKey) {
    if (this.unreadCounts[conversationKey]) {
      delete this.unreadCounts[conversationKey];
      this.saveUnread();
      this.updateUnreadBadges();
    }
  }

  getUnread(conversationKey) {
    return this.unreadCounts[conversationKey] || 0;
  }

  updateUnreadBadges() {
    document.querySelectorAll('[data-unread-key]').forEach(el => {
      const key = el.dataset.unreadKey;
      const count = this.getUnread(key);
      const badge = el.querySelector('.nav-badge');
      if (count > 0) {
        if (badge) { badge.textContent = count > 99 ? '99+' : count; badge.style.display = ''; }
        else {
          const b = document.createElement('span');
          b.className = 'nav-badge';
          b.textContent = count > 99 ? '99+' : count;
          el.appendChild(b);
        }
      } else if (badge) {
        badge.remove();
      }
    });
    this.updateNavUnreadDots();
  }

  updateNavUnreadDots() {
    const defaultKey = this.chatStore.getConversationKey('public', MQTT_CONFIG.DEFAULT_ROOM);
    const defaultUnread = this.getUnread(defaultKey) > 0;
    const navIcon = document.querySelector('#navPublic .nav-icon');
    if (navIcon) {
      let dot = navIcon.querySelector('.unread-dot');
      if (defaultUnread && !dot) {
        dot = document.createElement('span');
        dot.className = 'unread-dot';
        navIcon.appendChild(dot);
      } else if (!defaultUnread && dot) {
        dot.remove();
      }
    }
    document.querySelectorAll('.contact-item').forEach(el => {
      const inbox = el.dataset.inbox;
      if (!inbox) return;
      const convKey = this.chatStore.getConversationKey('private', inbox);
      const hasUnread = this.getUnread(convKey) > 0;
      const avatar = el.querySelector('.contact-avatar');
      if (!avatar) return;
      let dot = avatar.querySelector('.unread-dot');
      if (hasUnread && !dot) {
        dot = document.createElement('span');
        dot.className = 'unread-dot';
        avatar.appendChild(dot);
      } else if (!hasUnread && dot) {
        dot.remove();
      }
    });
    document.querySelectorAll('.room-item').forEach(el => {
      const room = el.dataset.room;
      if (!room) return;
      const convKey = this.chatStore.getConversationKey('public', room);
      const hasUnread = this.getUnread(convKey) > 0;
      const icon = el.querySelector('.room-icon');
      if (!icon) return;
      let dot = icon.querySelector('.unread-dot');
      if (hasUnread && !dot) {
        dot = document.createElement('span');
        dot.className = 'unread-dot';
        icon.appendChild(dot);
      } else if (!hasUnread && dot) {
        dot.remove();
      }
    });
  }

  // ===== UI =====

  updateIdentityUI() {
    const p = this.identity.profile;
    document.getElementById('nicknameInput').value = p.nickname;
    document.getElementById('fingerprintBadge').textContent = `#${p.tag}`;
  }

  updateConnectionStatus(connected, message) {
    const dot = document.getElementById('connectionDot');
    const text = document.getElementById('connectionText');
    dot.className = 'status-dot' + (connected ? ' connected' : '');
    text.textContent = connected ? 'Online' : (message || 'Offline');
  }

  // ===== Views =====

  showView(view, target) {
    this.currentView = view;
    this.currentChatTarget = target || null;
    this.closeSidebarMobile();

    document.querySelectorAll('.nav-item').forEach(el => el.classList.remove('active'));
    const navMap = { public: 'navPublic', contacts: 'navContacts', settings: 'navSettings', private: 'navContacts' };
    document.getElementById(navMap[view])?.classList.add('active');

    const panels = { chat: 'chatPanel', contacts: 'contactsPanel', settings: 'settingsPanel' };
    Object.values(panels).forEach(id => document.getElementById(id).style.display = 'none');
    document.getElementById('messageBar').style.display = 'none';
    document.getElementById('chatHeader').style.display = 'none';
    this.closeRoomMenu();

    if (view === 'public' || view === 'private') {
      document.getElementById(panels.chat).style.display = 'flex';
      document.getElementById('chatHeader').style.display = 'flex';
      document.getElementById('messageBar').style.display = 'flex';
      if (view === 'public') this.renderPublicChat();
      else if (target) this.renderPrivateChat(target);
    } else if (view === 'contacts') {
      document.getElementById(panels.contacts).style.display = 'flex';
      this.renderContactsPanel();
    } else if (view === 'settings') {
      document.getElementById(panels.settings).style.display = 'flex';
      this.renderSettingsInfo();
    }
  }

  // ===== Chat =====

  async renderPublicChat() {
    document.getElementById('chatTitle').textContent = `# ${this.currentRoom}`;
    document.getElementById('messageInput').placeholder = `Message #${this.currentRoom}...`;
    document.getElementById('chatArea').innerHTML = '';

    const conversationKey = this.chatStore.getConversationKey('public', this.currentRoom);
    this.clearUnread(conversationKey);
    const messages = await this.chatStore.getMessages(conversationKey, 200);
    for (const msg of messages) {
      this.appendMessage(msg, msg.senderCard === this.identity.profile.cardUuid, false);
    }
    this.scrollToBottom();
  }

  async renderPrivateChat(targetInboxUuid) {
    const contact = this.contacts.get(targetInboxUuid);
    document.getElementById('chatTitle').textContent = contact ? this.contacts.getDisplayName(contact) : 'Unknown';
    document.getElementById('messageInput').placeholder = `Message ${contact?.defaultName || 'Unknown'}...`;
    document.getElementById('chatArea').innerHTML = '';

    const conversationKey = this.chatStore.getConversationKey('private', targetInboxUuid);
    this.clearUnread(conversationKey);
    const messages = await this.chatStore.getMessages(conversationKey, 200);
    for (const msg of messages) {
      this.appendMessage(msg, msg.senderInbox === this.identity.profile.inboxUuid, false);
    }
    this.scrollToBottom();
  }

  appendMessage(msg, isSelf, animate = true) {
    const area = document.getElementById('chatArea');
    const div = document.createElement('div');
    div.className = `msg-item ${isSelf ? 'self' : 'other'}`;
    if (animate) div.classList.add('msg-new');

    const timeStr = new Date(msg.timestamp).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
    const displayName = isSelf ? this.identity.getDisplayName() : this.getSenderDisplayName(msg);
    const tagBadge = isSelf
      ? `<span class="msg-tag">#${this.identity.profile.tag}</span>`
      : (msg.senderTag ? `<span class="msg-tag">#${msg.senderTag}</span>` : '');

    let headerActionHtml = '';
    if (!isSelf && msg.senderCard) {
      const isKnown = this.contacts.getByCardUuid(msg.senderCard);
      if (isKnown) {
        headerActionHtml = `<button class="msg-action-inline" data-action="private" data-inbox="${this.escapeAttr(msg.senderInbox || '')}">Send Private</button>`;
      } else {
        headerActionHtml = `<button class="msg-action-inline" data-action="add-contact" data-card="${this.escapeAttr(msg.senderCard)}" data-name="${this.escapeAttr(msg.senderName || '')}" data-tag="${this.escapeAttr(msg.senderTag || '')}">+ Add</button>`;
      }
    }

    div.innerHTML = `
      <div class="msg-header">
        <span class="msg-sender">${this.escapeHtml(displayName)}</span>
        ${tagBadge}
        ${headerActionHtml}
        <span class="msg-time">${timeStr}</span>
      </div>
      <div class="msg-bubble">${this.escapeHtml(msg.content)}</div>
    `;

    div.querySelectorAll('.msg-action-inline').forEach(btn => {
      btn.addEventListener('click', (e) => {
        e.stopPropagation();
        const action = btn.dataset.action;
        if (action === 'add-contact') this.addFromPublicMsg(btn.dataset.card, btn.dataset.name, btn.dataset.tag);
        else if (action === 'private') this.openPrivateChat(btn.dataset.inbox);
      });
    });

    area.appendChild(div);
    if (animate) this.scrollToBottom();
  }

  appendSystemMessage(text) {
    const area = document.getElementById('chatArea');
    const div = document.createElement('div');
    div.className = 'msg-system';
    div.textContent = text;
    area.appendChild(div);
    this.scrollToBottom();
  }

  getSenderDisplayName(msg) {
    if (msg.senderCard) {
      const contact = this.contacts.getByCardUuid(msg.senderCard);
      if (contact) return this.contacts.getDisplayName(contact);
      const cached = this.peopleCache.getDisplayName(msg.senderCard, msg.senderInbox);
      if (cached) return cached;
    }
    return `${msg.senderName || 'Unknown'} [#${msg.senderTag || '------'}]`;
  }

  scrollToBottom() {
    const area = document.getElementById('chatArea');
    requestAnimationFrame(() => area.scrollTop = area.scrollHeight);
  }

  // ===== Send =====

  sendMessage() {
    const input = document.getElementById('messageInput');
    const content = input.value.trim();
    if (!content) return;

    if (!this.mqtt.isConnected()) {
      this.queueOfflineMessage(content);
      this.showToast('Offline - message queued', 'warning');
      input.value = '';
      return;
    }

    if (this.currentView === 'public') {
      const msg = this.mqtt.sendPublicMessage(this.currentRoom, content);
      const key = this.chatStore.getConversationKey('public', this.currentRoom);
      msg.conversation = key;
      this.chatStore.saveMessage(msg);
      this.appendMessage(msg, true);
    } else if (this.currentView === 'private' && this.currentChatTarget) {
      const contact = this.contacts.get(this.currentChatTarget);
      let msg;
      if (contact && contact.pairTopic) {
        msg = this.mqtt.sendPairMessage(contact.pairTopic, content);
      } else {
        msg = this.mqtt.sendPrivateMessage(this.currentChatTarget, content);
      }
      const key = this.chatStore.getConversationKey('private', this.currentChatTarget);
      msg.conversation = key;
      this.chatStore.saveMessage(msg);
      this.appendMessage(msg, true);
      this.contacts.updateLastMessage(this.currentChatTarget, content, msg.timestamp);
      this.renderContactsList();
    }

    input.value = '';
    input.focus();
  }

  // ===== Offline Queue =====

  async queueOfflineMessage(content) {
    const msg = {
      msgId: 'pending_' + crypto.randomUUID(),
      type: 'offline_queue',
      targetView: this.currentView,
      targetRoom: this.currentRoom,
      targetChat: this.currentChatTarget,
      content,
      timestamp: Date.now()
    };
    await this.chatStore.savePendingMessage(msg);
  }

  subscribeExistingPairTopics() {
    const contacts = this.contacts.getAll();
    for (const c of contacts) {
      if (c.pairTopic) {
        this.mqtt.subscribePairTopic(c.pairTopic);
      }
    }
  }

  async retryPendingMessages() {
    const pending = await this.chatStore.getPendingMessages();
    for (const msg of pending) {
      try {
        if (msg.targetView === 'public') {
          const sent = this.mqtt.sendPublicMessage(msg.targetRoom || 'default', msg.content);
          const key = this.chatStore.getConversationKey('public', msg.targetRoom || 'default');
          sent.conversation = key;
          await this.chatStore.saveMessage(sent);
          if (this.currentView === 'public' && this.currentRoom === (msg.targetRoom || 'default')) {
            this.appendMessage(sent, true);
          }
        } else if (msg.targetView === 'private' && msg.targetChat) {
          const sent = this.mqtt.sendPrivateMessage(msg.targetChat, msg.content);
          const key = this.chatStore.getConversationKey('private', msg.targetChat);
          sent.conversation = key;
          await this.chatStore.saveMessage(sent);
          if (this.currentView === 'private' && this.currentChatTarget === msg.targetChat) {
            this.appendMessage(sent, true);
          }
        }
        await this.chatStore.removePendingMessage(msg.msgId);
      } catch (e) {
        console.error('Retry failed:', e);
      }
    }
  }

  // ===== Add Contact from Public =====

  addFromPublicMsg(cardUuid, name, tag) {
    if (!cardUuid) { this.showToast('Missing card address', 'error'); return; }
    if (this.contacts.getByCardUuid(cardUuid)) { this.showToast('Already a contact', 'info'); return; }
    if (this.cardExchange.hasPendingRequest(cardUuid)) { this.showToast('Request already sent', 'info'); return; }
    const ok = this.cardExchange.sendRequest(cardUuid, name, tag);
    if (ok) this.showToast(`Request sent to ${name} [#${tag}]`, 'success');
  }

  // ===== Contacts =====

  renderContactsList() {
    const list = document.getElementById('contactsList');
    const contacts = this.contacts.getSorted();
    const pendingRequests = this.cardExchange.getPendingRequests();
    const sentRequests = this.cardExchange.getSentRequests();
    
    // Render sent requests section
    let sentHtml = '';
    if (sentRequests.length > 0) {
      sentHtml = `<div class="sent-requests-section">
        <div class="sent-requests-header">
          <span class="sent-count">${sentRequests.length} sent request${sentRequests.length > 1 ? 's' : ''}</span>
        </div>
        ${sentRequests.map(req => {
          const timeAgo = this.getTimeAgo(req.sentAt);
          return `
            <div class="sent-request-item">
              <div class="contact-avatar" style="background: var(--bg-input);">
                ⏳
              </div>
              <div class="contact-info">
                <div class="contact-name">${this.escapeHtml(req.targetName)} <span class="msg-tag" style="font-size:9px;">#${req.targetTag}</span></div>
                <div class="contact-preview">Friend request sent • ${timeAgo}</div>
              </div>
              <div class="sent-actions">
                <button class="btn btn-secondary btn-sm" onclick="app.cancelSentRequest('${req.targetCardUuid}')">Cancel</button>
              </div>
            </div>`;
        }).join('')}
      </div>`;
    }
    
    // Render pending requests section
    let pendingHtml = '';
    if (pendingRequests.length > 0) {
      pendingHtml = `<div class="pending-requests-section">
        <div class="pending-requests-header">
          <span class="pending-count">${pendingRequests.length} new friend request${pendingRequests.length > 1 ? 's' : ''}</span>
        </div>
        ${pendingRequests.map(req => {
          const avatarColor = this.identity.getAvatarColor(req.fromCardUuid);
          const avatarInitials = this.identity.getAvatarInitials(req.fromName);
          const timeAgo = this.getTimeAgo(req.receivedAt);
          return `
            <div class="pending-request-item" data-msg-id="${req.msgId}">
              <div class="contact-avatar" style="background-color: ${avatarColor}; color: white; font-weight: 600; font-size: 11px;">
                ${avatarInitials}
              </div>
              <div class="contact-info">
                <div class="contact-name">${this.escapeHtml(req.fromName)} <span class="msg-tag" style="font-size:9px;">#${req.fromTag}</span></div>
                <div class="contact-preview">Friend request • ${timeAgo}</div>
              </div>
              <div class="pending-actions">
                <button class="btn btn-sm" onclick="app.acceptPendingRequest('${req.msgId}')">Accept</button>
                <button class="btn btn-secondary btn-sm" onclick="app.rejectPendingRequest('${req.msgId}')">Reject</button>
                <button class="btn btn-secondary btn-sm" onclick="app.ignorePendingRequest('${req.msgId}')">Ignore</button>
              </div>
            </div>`;
        }).join('')}
      </div>`;
    }
    
    // Combine all sections
    let allHtml = '';
    if (sentHtml || pendingHtml) {
      allHtml = sentHtml + pendingHtml;
    }
    
    // Add regular contacts
    if (contacts.length > 0) {
      allHtml += contacts.map(c => {
        const pres = this.presenceCache.get(c.inboxUuid);
        const online = pres?.status === 'online';
        const name = this.contacts.getShortName(c);
        const tag = c.tag || '';
        const preview = c.lastMessage ? this.escapeHtml(c.lastMessage.substring(0, 30)) : '';
        const avatarColor = this.identity.getAvatarColor(c.cardUuid);
        const avatarInitials = this.identity.getAvatarInitials(c.defaultName);
        const convKey = this.chatStore.getConversationKey('private', c.inboxUuid);
        const hasUnread = this.getUnread(convKey) > 0;
        return `
          <div class="contact-item" data-inbox="${c.inboxUuid}">
            <div class="contact-avatar ${online ? 'online' : ''}" style="background-color: ${avatarColor}; color: white; font-weight: 600; font-size: 11px;">
              ${avatarInitials}
              ${hasUnread ? '<span class="unread-dot"></span>' : ''}
            </div>
            <div class="contact-info">
              <div class="contact-name">${this.escapeHtml(name)} <span class="msg-tag" style="font-size:9px;">#${tag}</span></div>
              ${preview ? `<div class="contact-preview">${preview}</div>` : ''}
            </div>
            <button class="btn-icon contact-menu-btn" data-inbox="${c.inboxUuid}">⋮</button>
          </div>`;
      }).join('');
    } else if (!sentHtml && !pendingHtml) {
      allHtml = '<div class="empty-state"><p>No contacts yet</p><p class="empty-hint">Add friends by clicking their message in the public room</p></div>';
    }
    
    list.innerHTML = allHtml;

    list.querySelectorAll('.contact-item').forEach(el => {
      el.addEventListener('click', () => this.openPrivateChat(el.dataset.inbox));
    });
    list.querySelectorAll('.contact-menu-btn').forEach(btn => {
      btn.addEventListener('click', (e) => {
        e.stopPropagation();
        this.showContactContextMenu(btn.dataset.inbox, e);
      });
    });

    if (this.currentView === 'contacts') this.renderContactsPanel();
  }

  renderContactsPanel() {
    const list = document.getElementById('contactsPanelList');
    if (!list) return;
    const contacts = this.contacts.getSorted();

    if (!contacts.length) {
      list.innerHTML = `<div class="empty-state"><p>No contacts yet</p><p class="empty-hint">Add friends by clicking their message in the public room</p></div>`;
      return;
    }

    list.innerHTML = contacts.map(c => {
      const pres = this.presenceCache.get(c.inboxUuid);
      const online = pres?.status === 'online';
      const displayName = this.contacts.getDisplayName(c);
      const preview = c.lastMessage ? this.escapeHtml(c.lastMessage.substring(0, 40)) : '';
      const blocked = c.isBlocked ? '<span class="blocked-badge">Blocked</span>' : '';
      return `
        <div class="contact-item ${c.isBlocked ? 'blocked' : ''}" data-inbox="${c.inboxUuid}">
          <div class="contact-avatar ${online ? 'online' : ''}">${online ? '🟢' : '⚪'}</div>
          <div class="contact-info">
            <div class="contact-name">${this.escapeHtml(displayName)} ${blocked}</div>
            ${preview ? `<div class="contact-preview">${preview}</div>` : ''}
          </div>
          <button class="btn-icon contact-menu-btn" data-inbox="${c.inboxUuid}">⋮</button>
        </div>`;
    }).join('');

    list.querySelectorAll('.contact-item').forEach(el => {
      el.addEventListener('click', () => {
        if (!el.classList.contains('blocked')) this.openPrivateChat(el.dataset.inbox);
      });
    });
    list.querySelectorAll('.contact-menu-btn').forEach(btn => {
      btn.addEventListener('click', (e) => {
        e.stopPropagation();
        this.showContactContextMenu(btn.dataset.inbox, e);
      });
    });
  }

  searchContacts(query) {
    const list = document.getElementById('contactsPanelList');
    if (!list) return;
    const contacts = query ? this.contacts.findByName(query) : this.contacts.getSorted();

    if (!contacts.length) {
      list.innerHTML = `<div class="empty-state"><p>${query ? 'No matching contacts' : 'No contacts yet'}</p></div>`;
      return;
    }
    // Re-render with filtered list
    const saved = this.contacts.contacts;
    this.contacts.contacts = contacts;
    this.renderContactsPanel();
    this.contacts.contacts = saved;
  }

  openPrivateChat(inboxUuid) {
    if (this.contacts.isBlocked(inboxUuid)) {
      this.showToast('This contact is blocked', 'warning');
      return;
    }
    this.showView('private', inboxUuid);
  }

  // ===== Contact Context Menu =====

  showContactContextMenu(inboxUuid, event) {
    this.closeContextMenu();
    this.contactMenuTarget = inboxUuid;
    const contact = this.contacts.get(inboxUuid);
    if (!contact) return;

    const menu = document.createElement('div');
    menu.className = 'context-menu';
    menu.innerHTML = `
      <div class="context-menu-item" data-action="remark">Set Remark</div>
      <div class="context-menu-item" data-action="chat">Send Message</div>
      <div class="context-menu-sep"></div>
      <div class="context-menu-item" data-action="${contact.isBlocked ? 'unblock' : 'block'}">
        ${contact.isBlocked ? 'Unblock' : 'Block'}
      </div>
      <div class="context-menu-item danger" data-action="delete">Delete Contact</div>
    `;

    const rect = event.target.getBoundingClientRect();
    menu.style.position = 'fixed';
    menu.style.left = rect.left + 'px';
    menu.style.top = (rect.bottom + 4) + 'px';
    menu.style.zIndex = '2000';

    document.body.appendChild(menu);

    const menuRect = menu.getBoundingClientRect();
    if (menuRect.right > window.innerWidth) {
      menu.style.left = Math.max(4, window.innerWidth - menuRect.width - 4) + 'px';
    }
    if (menuRect.bottom > window.innerHeight) {
      menu.style.top = Math.max(4, rect.top - menuRect.height - 4) + 'px';
    }

    menu.querySelectorAll('.context-menu-item').forEach(item => {
      item.addEventListener('click', () => {
        this.handleContactMenuAction(item.dataset.action, inboxUuid);
        this.closeContextMenu();
      });
    });
  }

  closeContextMenu() {
    document.querySelectorAll('.context-menu').forEach(m => m.remove());
  }

  toggleSidebar() {
    const sidebar = document.getElementById('sidebar');
    const overlay = document.getElementById('sidebarOverlay');
    sidebar.classList.toggle('open');
    overlay.classList.toggle('open');
  }

  closeSidebarMobile() {
    if (window.innerWidth <= 768) {
      document.getElementById('sidebar').classList.remove('open');
      document.getElementById('sidebarOverlay').classList.remove('open');
    }
  }

  toggleRoomMenu() {
    const menu = document.getElementById('roomMenu');
    menu.style.display = menu.style.display === 'none' ? 'block' : 'none';
  }

  closeRoomMenu() {
    const menu = document.getElementById('roomMenu');
    if (menu) menu.style.display = 'none';
  }

  handleContactMenuAction(action, inboxUuid) {
    const contact = this.contacts.get(inboxUuid);
    if (!contact) return;

    switch (action) {
      case 'remark':
        this.showRemarkModal(inboxUuid);
        break;
      case 'chat':
        this.openPrivateChat(inboxUuid);
        break;
      case 'block':
        this.contacts.block(inboxUuid);
        this.renderContactsList();
        this.showToast(`${this.contacts.getShortName(contact)} blocked`, 'warning');
        break;
      case 'unblock':
        this.contacts.unblock(inboxUuid);
        this.renderContactsList();
        this.showToast(`${this.contacts.getShortName(contact)} unblocked`, 'success');
        break;
      case 'delete':
        this.showDeleteContactModal(inboxUuid);
        break;
    }
  }

  showRemarkModal(inboxUuid) {
    const contact = this.contacts.get(inboxUuid);
    if (!contact) return;
    this.contactMenuTarget = inboxUuid;
    document.getElementById('remarkInput').value = contact.remark || '';
    document.getElementById('remarkModal').style.display = 'flex';
    document.getElementById('remarkInput').focus();
  }

  saveRemark() {
    const remark = document.getElementById('remarkInput').value.trim();
    this.contacts.setRemark(this.contactMenuTarget, remark);
    document.getElementById('remarkModal').style.display = 'none';
    this.renderContactsList();
    this.showToast('Remark updated', 'success');
  }

  showDeleteContactModal(inboxUuid) {
    const contact = this.contacts.get(inboxUuid);
    if (!contact) return;
    this.contactMenuTarget = inboxUuid;
    document.getElementById('deleteContactName').textContent = this.contacts.getDisplayName(contact);
    document.getElementById('deleteContactModal').style.display = 'flex';
  }

  confirmDeleteContact() {
    const name = this.contacts.getShortName(this.contacts.get(this.contactMenuTarget));
    this.contacts.remove(this.contactMenuTarget);
    document.getElementById('deleteContactModal').style.display = 'none';
    this.renderContactsList();
    this.showToast(`${name} removed`, 'success');
    if (this.currentView === 'private' && this.currentChatTarget === this.contactMenuTarget) {
      this.showView('contacts');
    }
  }

  // ===== Batch Operations =====

  toggleSelectContact(inboxUuid) {
    if (this.selectedContacts.has(inboxUuid)) this.selectedContacts.delete(inboxUuid);
    else this.selectedContacts.add(inboxUuid);
    this.updateBatchToolbar();
  }

  updateBatchToolbar() {
    const toolbar = document.getElementById('batchToolbar');
    const count = this.selectedContacts.size;
    if (count > 0) {
      toolbar.style.display = 'flex';
      document.getElementById('batchCount').textContent = `${count} selected`;
    } else {
      toolbar.style.display = 'none';
    }
  }

  batchBlock() {
    this.contacts.blockBatch([...this.selectedContacts]);
    this.selectedContacts.clear();
    this.updateBatchToolbar();
    this.renderContactsList();
    this.showToast('Contacts blocked', 'success');
  }

  batchUnblock() {
    this.contacts.unblockBatch([...this.selectedContacts]);
    this.selectedContacts.clear();
    this.updateBatchToolbar();
    this.renderContactsList();
    this.showToast('Contacts unblocked', 'success');
  }

  batchDelete() {
    if (!confirm(`Delete ${this.selectedContacts.size} contacts?`)) return;
    this.contacts.removeBatch([...this.selectedContacts]);
    this.selectedContacts.clear();
    this.updateBatchToolbar();
    this.renderContactsList();
    this.showToast('Contacts deleted', 'success');
  }

  // ===== Stranger Messages =====

  handleStrangerMessage(msg) {
    const area = document.getElementById('strangerArea');
    const div = document.createElement('div');
    div.className = 'stranger-message';
    div.innerHTML = `
      <div class="stranger-header">Message from: ${this.escapeHtml(msg.senderName)} [#${msg.senderTag}]</div>
      <div class="stranger-content">${this.escapeHtml(msg.content)}</div>
      <div class="stranger-actions">
        <button class="btn btn-sm" data-action="add">Add Contact</button>
        <button class="btn btn-secondary btn-sm" data-action="ignore">Ignore</button>
      </div>
    `;
    div.querySelector('[data-action="add"]').addEventListener('click', () => {
      this.addFromPublicMsg(msg.senderCard, msg.senderName, msg.senderTag);
      div.remove();
      this.checkStrangerArea();
    });
    div.querySelector('[data-action="ignore"]').addEventListener('click', () => {
      div.remove();
      this.checkStrangerArea();
    });
    area.appendChild(div);
    area.style.display = 'block';
  }

  checkStrangerArea() {
    const area = document.getElementById('strangerArea');
    if (area && !area.children.length) area.style.display = 'none';
  }

  // ===== Rooms =====

  renderRoomList() {
    const list = document.getElementById('roomList');
    const extraRooms = this.roomList.filter(r => r !== MQTT_CONFIG.DEFAULT_ROOM);
    list.innerHTML = extraRooms.map(room => {
      const convKey = this.chatStore.getConversationKey('public', room);
      const hasUnread = this.getUnread(convKey) > 0;
      return `
      <div class="room-item ${room === this.currentRoom ? 'active' : ''}" data-room="${room}">
        <span class="room-icon">#${hasUnread ? '<span class="unread-dot"></span>' : ''}</span>
        <span class="room-name">${this.escapeHtml(room)}</span>
        <button class="btn-icon room-remove" data-room="${room}" title="Leave room">×</button>
      </div>`;
    }).join('');

    list.querySelectorAll('.room-item').forEach(el => {
      el.addEventListener('click', (e) => {
        if (e.target.closest('.room-remove')) return;
        this.switchRoom(el.dataset.room);
      });
    });
    list.querySelectorAll('.room-remove').forEach(btn => {
      btn.addEventListener('click', (e) => {
        e.stopPropagation();
        this.leaveRoom(btn.dataset.room);
      });
    });
  }

  switchRoom(roomId) {
    if (this.currentRoom === roomId && this.currentView === 'public') return;
    this.currentRoom = roomId;
    this.mqtt.subscribeRoom(roomId);
    this.showView('public');
    this.renderRoomList();
  }

  showCreateRoomModal() {
    document.getElementById('newRoomInput').value = '';
    document.getElementById('createRoomModal').style.display = 'flex';
    document.getElementById('newRoomInput').focus();
  }

  createRoom() {
    const name = document.getElementById('newRoomInput').value.trim().toLowerCase().replace(/[^a-z0-9_-]/g, '');
    if (!name) { this.showToast('Invalid room name', 'error'); return; }
    if (this.roomList.includes(name)) { this.showToast('Room already exists', 'info'); return; }
    this.roomList.push(name);
    this.saveRooms();
    document.getElementById('createRoomModal').style.display = 'none';
    this.switchRoom(name);
  }

  leaveRoom(roomId) {
    if (roomId === MQTT_CONFIG.DEFAULT_ROOM) { this.showToast('Cannot leave default room', 'warning'); return; }
    this.roomList = this.roomList.filter(r => r !== roomId);
    this.saveRooms();
    this.mqtt.unsubscribeRoom(roomId);
    if (this.currentRoom === roomId) this.switchRoom(MQTT_CONFIG.DEFAULT_ROOM);
    this.renderRoomList();
  }

  // ===== Card Exchange UI =====

  handleIncomingCardRequest(data) {
    this.showToast(`Friend request from ${data.fromName} [#${data.fromTag}]`, 'info');
    // Store the request in pending requests
    this.cardExchange.pendingRequests.set(data.msgId, { ...data, receivedAt: Date.now() });
    this.renderContactsList(); // This will show the pending requests section
  }

  async acceptPendingRequest(msgId) {
    const request = this.cardExchange.pendingRequests.get(msgId);
    if (!request) return;
    const ok = await this.cardExchange.acceptRequest(msgId);
    if (!ok) this.showToast('Failed to accept request', 'error');
    this.renderContactsList();
  }

  rejectPendingRequest(msgId) {
    const request = this.cardExchange.pendingRequests.get(msgId);
    if (!request) return;
    
    this.cardExchange.rejectRequest(msgId);
    this.showToast(`Rejected friend request from ${request.fromName}`, 'warning');
    this.renderContactsList();
  }

  ignorePendingRequest(msgId) {
    const request = this.cardExchange.pendingRequests.get(msgId);
    if (!request) return;
    
    this.cardExchange.pendingRequests.delete(msgId);
    this.showToast(`Ignored friend request from ${request.fromName}`, 'info');
    this.renderContactsList();
  }

  cancelSentRequest(cardUuid) {
    this.cardExchange.cancelRequest(cardUuid);
    this.showToast('Friend request cancelled', 'info');
    this.renderContactsList();
  }

  getTimeAgo(timestamp) {
    const now = Date.now();
    const diff = now - timestamp;
    const minutes = Math.floor(diff / 60000);
    const hours = Math.floor(diff / 3600000);
    const days = Math.floor(diff / 86400000);
    
    if (minutes < 1) return 'just now';
    if (minutes < 60) return `${minutes}m ago`;
    if (hours < 24) return `${hours}h ago`;
    return `${days}d ago`;
  }

  acceptCardRequest() {
    const msgId = document.getElementById('cardRequestId').textContent;
    this.cardExchange.acceptRequest(msgId);
    document.getElementById('cardRequestModal').style.display = 'none';
  }

  rejectCardRequest() {
    const msgId = document.getElementById('cardRequestId').textContent;
    this.cardExchange.rejectRequest(msgId);
    document.getElementById('cardRequestModal').style.display = 'none';
  }

  // ===== Presence =====

  updatePresenceUI(userId, status) {
    document.querySelectorAll(`[data-inbox="${userId}"] .contact-avatar`).forEach(el => {
      const contact = this.contacts.get(userId);
      if (contact) {
        const avatarColor = this.identity.getAvatarColor(contact.cardUuid);
        const avatarInitials = this.identity.getAvatarInitials(contact.defaultName);
        el.style.backgroundColor = avatarColor;
        el.style.color = 'white';
        el.style.fontWeight = '600';
        el.style.fontSize = '11px';
        el.textContent = avatarInitials;
        el.className = `contact-avatar ${status === 'online' ? 'online' : ''}`;
      }
    });
  }

  // ===== Account =====

  openAccountModal() {
    const data = this.identity.exportIdentity();
    const jsonStr = JSON.stringify(data);
    document.getElementById('identityJsonText').value = JSON.stringify(data, null, 2);
    const qrImg = document.getElementById('qrcodeImg');
    if (qrImg) {
      qrImg.src = `https://api.qrserver.com/v1/create-qr-code/?size=200x200&data=${encodeURIComponent(jsonStr)}`;
      qrImg.style.display = 'block';
    }
    document.getElementById('accountModal').style.display = 'flex';
  }

  closeAccountModal() {
    document.getElementById('accountModal').style.display = 'none';
  }

  async importIdentity() {
    try {
      const data = JSON.parse(document.getElementById('identityJsonText').value.trim());
      if (!data.inboxUuid || !data.cardUuid || !data.clientId) throw new Error('Missing required fields');
      await this.identity.importIdentity(data);
      this.contacts.clear();
      this.mqtt.disconnect();
      this.mqtt.setProfile(this.identity.profile);
      this.mqtt.connect();
      this.updateIdentityUI();
      this.renderContactsList();
      this.closeAccountModal();
      this.showToast('Identity imported! Refreshing...', 'success');
      setTimeout(() => window.location.reload(), 1500);
    } catch (e) {
      this.showToast('Import failed: ' + e.message, 'error');
    }
  }

  exportIdentity() {
    const data = this.identity.exportIdentity();
    const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `popo-identity-${data.nickname}.json`;
    a.click();
    URL.revokeObjectURL(a.href);
    this.showToast('Identity exported', 'success');
  }

  exportContacts() {
    const data = this.contacts.exportContacts();
    const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = 'popo-contacts.json';
    a.click();
    URL.revokeObjectURL(a.href);
    this.showToast('Contacts exported', 'success');
  }

  importContactsFile() {
    const input = document.createElement('input');
    input.type = 'file';
    input.accept = '.json';
    input.onchange = (e) => {
      const file = e.target.files[0];
      if (!file) return;
      const reader = new FileReader();
      reader.onload = (ev) => {
        try {
          const data = JSON.parse(ev.target.result);
          const added = this.contacts.importContacts(data);
          this.renderContactsList();
          this.showToast(`Imported ${added} contacts`, 'success');
        } catch (err) {
          this.showToast('Import failed: ' + err.message, 'error');
        }
      };
      reader.readAsText(file);
    };
    input.click();
  }

  // ===== Nickname =====

  async updateNickname() {
    const input = document.getElementById('nicknameInput');
    const result = await this.identity.updateNickname(input.value);
    if (result.success) {
      this.updateIdentityUI();
      this.mqtt.publishPresence('online');
      this.showToast('Nickname updated', 'success');
    } else {
      this.showToast(result.error, 'error');
      input.value = this.identity.profile.nickname;
    }
  }

  // ===== Settings =====

  openSettings() { this.showView('settings'); }

  renderSettingsInfo() {
    const p = this.identity.profile;
    const servers = this.mqtt.servers;
    const activeId = this.mqtt.activeServerId;
    const serverListHtml = servers.map(s => `
      <div class="server-item ${s.id === activeId ? 'active' : ''}">
        <div class="server-info" onclick="app.switchServer('${s.id}')">
          <div class="server-header">
            <span class="server-name">${this.escapeHtml(s.name)}</span>
            ${s.id === activeId ? '<span class="server-status">Active</span>' : ''}
          </div>
          <span class="server-url">${this.escapeHtml(s.url)}</span>
        </div>
        <div class="server-actions">
          <button class="btn-icon server-test-btn" onclick="app.testServer('${s.id}')" title="Test server" ${s.id === activeId ? 'disabled' : ''}>🔍</button>
          <button class="btn-icon server-del-btn" onclick="app.removeServer('${s.id}')" title="Delete" ${servers.length <= 1 ? 'disabled' : ''}>&times;</button>
        </div>
      </div>
    `).join('');

    document.getElementById('settingsInfo').innerHTML = `
      <div class="settings-group">
        <h3>Identity</h3>
        <div class="settings-row"><span class="settings-label">Nickname</span><span class="settings-value">${this.escapeHtml(p.nickname)}</span></div>
        <div class="settings-row"><span class="settings-label">Fingerprint</span><span class="settings-value">#${p.tag}</span></div>
        <div class="settings-row"><span class="settings-label">Inbox UUID</span><span class="settings-value mono">${p.inboxUuid}</span></div>
        <div class="settings-row"><span class="settings-label">Card UUID</span><span class="settings-value mono">${p.cardUuid}</span></div>
        <div class="settings-row"><span class="settings-label">Client ID</span><span class="settings-value mono">${p.clientId}</span></div>
        <div class="settings-row"><span class="settings-label">Contacts</span><span class="settings-value">${this.contacts.getAll().length}</span></div>
        <div class="settings-row"><span class="settings-label">Key Exchange</span><span class="settings-value">${p.publicKey ? 'RSA-2048 ✓' : 'Not generated'}</span></div>
        <div class="settings-row"><span class="settings-label">Created</span><span class="settings-value">${new Date(p.createdAt).toLocaleString()}</span></div>
      </div>
      <div class="settings-group">
        <h3>MQTT Servers</h3>
        <div class="server-list">${serverListHtml}</div>
        <div class="server-add-row">
          <input type="text" id="newServerName" placeholder="Name" maxlength="20" class="server-input">
          <input type="text" id="newServerUrl" placeholder="wss://host:port/mqtt" class="server-input server-input-url">
          <button class="btn btn-sm" onclick="app.addServer()">Add</button>
        </div>
        <div class="settings-row"><span class="settings-label">Session Expiry</span><span class="settings-value">${Math.floor(MQTT_CONFIG.SESSION_EXPIRY / 86400)} days</span></div>
        <div class="settings-row"><span class="settings-label">Message Expiry</span><span class="settings-value">${Math.floor(MQTT_CONFIG.MESSAGE_EXPIRY / 86400)} days</span></div>
      </div>
      <div class="settings-group">
        <h3>Chat History</h3>
        <div class="settings-actions">
          <button class="btn btn-secondary btn-sm" onclick="app.searchChatHistory()">Search Messages</button>
          <button class="btn btn-secondary btn-sm" onclick="app.exportChatHistory()">Export History</button>
          <button class="btn btn-danger btn-sm" onclick="app.clearAllHistory()">Clear All History</button>
        </div>
      </div>
      <div class="settings-group">
        <h3>Data Backup</h3>
        <p class="settings-desc">Export or import all data including identity, contacts, history, rooms, and server config.</p>
        <div class="settings-actions">
          <button class="btn btn-sm" onclick="app.exportAllData()">Export All Data</button>
          <button class="btn btn-secondary btn-sm" onclick="app.importAllData()">Import All Data</button>
        </div>
      </div>`;
  }

  addServer() {
    const nameEl = document.getElementById('newServerName');
    const urlEl = document.getElementById('newServerUrl');
    const name = nameEl.value.trim();
    const url = urlEl.value.trim();
    if (!name || !url) { this.showToast('Name and URL required', 'warning'); return; }
    if (!url.startsWith('ws://') && !url.startsWith('wss://')) { this.showToast('URL must start with ws:// or wss://', 'warning'); return; }
    this.mqtt.addServer(name, url);
    nameEl.value = '';
    urlEl.value = '';
    this.renderSettingsInfo();
    this.showToast(`Server "${name}" added`, 'success');
  }

  removeServer(id) {
    const server = this.mqtt.servers.find(s => s.id === id);
    if (!server) return;
    if (!confirm(`Delete server "${server.name}"?`)) return;
    this.mqtt.removeServer(id);
    this.renderSettingsInfo();
    this.showToast(`Server "${server.name}" removed`, 'success');
  }

  switchServer(id) {
    const server = this.mqtt.servers.find(s => s.id === id);
    if (!server || id === this.mqtt.activeServerId) return;
    if (!confirm(`Switch to server "${server.name}"?\nThis will reconnect to the new broker.`)) return;
    this.mqtt.switchServer(id);
    this.renderSettingsInfo();
    this.showToast(`Switched to "${server.name}"`, 'success');
  }

  async testServer(id) {
    const server = this.mqtt.servers.find(s => s.id === id);
    if (!server) return;
    
    this.showToast(`Testing server "${server.name}"...`, 'info');
    
    // Save original server
    const originalServerId = this.mqtt.activeServerId;
    const originalServerUrl = this.mqtt.getActiveServer().url;
    
    try {
      // Temporarily switch to test server
      this.mqtt.servers.forEach(s => s.active = (s.id === id));
      this.mqtt.activeServerId = id;
      MQTT_CONFIG.BROKER_URL = server.url;
      
      // Disconnect and connect to test server
      this.mqtt.disconnect();
      
      // Set up test message handler
      return new Promise((resolve, reject) => {
        const testMsgId = 'test_' + crypto.randomUUID();
        let timeout;
        
        const testHandler = (data) => {
          if (data.msgId === testMsgId) {
            clearTimeout(timeout);
            this.mqtt.off('test_response', testHandler);
            this.showToast(`Server "${server.name}" test successful!`, 'success');
            resolve(true);
          }
        };
        
        this.mqtt.on('test_response', testHandler);
        
        // Connect to test server
        this.mqtt.setProfile(this.identity.profile);
        this.mqtt.connect();
        
        // Wait for connection
        const connectTimeout = setTimeout(() => {
          this.mqtt.off('test_response', testHandler);
          reject(new Error('Connection timeout'));
        }, 5000);
        
        // Once connected, send test message
        this.mqtt.on('connected', () => {
          clearTimeout(connectTimeout);
          
          // Subscribe to test topic
          this.mqtt.subscribe('test/response');
          
          // Send test message
          const testMsg = {
            msgId: testMsgId,
            type: 'test',
            content: 'ping',
            timestamp: Date.now()
          };
          
          // Publish to a test topic
          this.mqtt.publish('test/ping', JSON.stringify(testMsg), { qos: 1 });
          
          // Wait for response with timeout
          timeout = setTimeout(() => {
            this.mqtt.off('test_response', testHandler);
            reject(new Error('Test message timeout'));
          }, 3000);
        });
        
        // Handle connection failure
        this.mqtt.on('error', (error) => {
          clearTimeout(connectTimeout);
          clearTimeout(timeout);
          this.mqtt.off('test_response', testHandler);
          reject(error);
        });
      });
      
    } catch (error) {
      this.showToast(`Server test failed: ${error.message}`, 'error');
      reject(error);
    } finally {
      // Restore original server
      this.mqtt.servers.forEach(s => s.active = (s.id === originalServerId));
      this.mqtt.activeServerId = originalServerId;
      MQTT_CONFIG.BROKER_URL = originalServerUrl;
      
      // Reconnect to original server
      this.mqtt.disconnect();
      this.mqtt.setProfile(this.identity.profile);
      this.mqtt.connect();
      
      // Refresh UI
      this.renderSettingsInfo();
    }
  }

  async searchChatHistory() {
    const query = prompt('Search messages:');
    if (!query) return;
    const results = await this.chatStore.searchMessages(query);
    if (!results.length) { this.showToast('No results found', 'info'); return; }
    this.showToast(`Found ${results.length} messages`, 'success');
    // Show results in a simple list
    const list = results.slice(0, 20).map(m =>
      `[${new Date(m.timestamp).toLocaleString()}] ${m.senderName}: ${m.content}`
    ).join('\n');
    alert(list);
  }

  async exportChatHistory() {
    const targetName = this.currentView === 'private' && this.currentChatTarget
      ? this.contacts.get(this.currentChatTarget)?.defaultName || this.currentChatTarget
      : this.currentRoom;
    document.getElementById('exportFormatTarget').textContent = targetName;
    document.getElementById('exportFormatModal').style.display = 'flex';
  }

  closeExportFormatModal() {
    document.getElementById('exportFormatModal').style.display = 'none';
  }

  async exportChat(format) {
    const key = this.currentView === 'private' && this.currentChatTarget
      ? this.chatStore.getConversationKey('private', this.currentChatTarget)
      : this.chatStore.getConversationKey('public', this.currentRoom);
    const messages = await this.chatStore.getMessages(key, 10000);
    
    const targetName = this.currentView === 'private' && this.currentChatTarget
      ? this.contacts.get(this.currentChatTarget)?.defaultName || this.currentChatTarget
      : this.currentRoom;

    let content, filename, mimeType;
    const timestamp = new Date().toISOString().slice(0, 10);

    switch (format) {
      case 'json':
        content = JSON.stringify(messages, null, 2);
        filename = `popo-chat-${targetName}-${timestamp}.json`;
        mimeType = 'application/json';
        break;
      
      case 'html':
        const htmlMessages = messages.map(m => `
          <div class="msg">
            <div class="msg-header">
              <strong>${this.escapeHtml(m.senderName)}</strong>
              <span class="msg-tag">#${this.escapeHtml(m.senderTag || '')}</span>
              <span class="msg-time">${new Date(m.timestamp).toLocaleString()}</span>
            </div>
            <div class="msg-content">${this.escapeHtml(m.content)}</div>
          </div>
        `).join('');
        content = `
<!DOCTYPE html>
<html>
<head>
  <title>Popo Chat - ${this.escapeHtml(targetName)}</title>
  <style>
    body { font-family: sans-serif; margin: 20px; background: #f5f5f5; }
    .msg { margin: 10px 0; padding: 10px; background: white; border-radius: 8px; }
    .msg-header { font-size: 12px; color: #666; margin-bottom: 4px; }
    .msg-tag { background: #e0e0e0; padding: 2px 4px; border-radius: 3px; font-size: 10px; }
    .msg-time { float: right; color: #999; }
    .msg-content { color: #333; }
  </style>
</head>
<body>
  <h1>Chat with ${this.escapeHtml(targetName)}</h1>
  <div class="chat">${htmlMessages}</div>
</body>
</html>`;
        filename = `popo-chat-${targetName}-${timestamp}.html`;
        mimeType = 'text/html';
        break;
      
      case 'markdown':
        const mdMessages = messages.map(m => `
**${this.escapeHtml(m.senderName)}** #${this.escapeHtml(m.senderTag || '')}  
${new Date(m.timestamp).toLocaleString()}  
${this.escapeHtml(m.content)}  
---
        `).join('\n');
        content = `# Chat with ${this.escapeHtml(targetName)}\n\n${mdMessages}`;
        filename = `popo-chat-${targetName}-${timestamp}.md`;
        mimeType = 'text/markdown';
        break;
    }

    const blob = new Blob([content], { type: mimeType });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = filename;
    a.click();
    URL.revokeObjectURL(a.href);
    
    this.closeExportFormatModal();
    this.showToast(`Chat history exported as ${format.toUpperCase()}`, 'success');
  }

  async clearAllHistory() {
    if (!confirm('Clear all chat history? This cannot be undone.')) return;
    const key = this.currentView === 'private' && this.currentChatTarget
      ? this.chatStore.getConversationKey('private', this.currentChatTarget)
      : this.chatStore.getConversationKey('public', this.currentRoom);
    await this.chatStore.clearConversation(key);
    if (this.currentView === 'public') this.renderPublicChat();
    else if (this.currentView === 'private') this.renderPrivateChat(this.currentChatTarget);
    this.showToast('Chat history cleared', 'success');
  }

  async exportAllData() {
    try {
      const identityData = this.identity.exportIdentity();
      const contactsData = this.contacts.exportContacts();
      const roomsData = this.roomList;
      const serversData = this.mqtt.servers;
      const unreadData = this.unreadCounts;
      const peopleCacheData = {
        byCard: this.peopleCache._byCard,
        byInbox: this.peopleCache._byInbox
      };

      // Get all conversations
      const conversations = [];
      const publicConversations = this.roomList.map(room => ({
        type: 'public',
        id: room,
        name: room
      }));
      const privateContacts = this.contacts.getAll().map(c => ({
        type: 'private',
        id: c.inboxUuid,
        name: this.contacts.getDisplayName(c)
      }));
      
      // Export chat history for each conversation (limit to last 1000 messages per conversation)
      for (const conv of [...publicConversations, ...privateContacts]) {
        try {
          const key = this.chatStore.getConversationKey(conv.type, conv.id);
          const messages = await this.chatStore.getMessages(key, 1000);
          conversations.push({
            ...conv,
            messages: messages.map(m => ({
              sender: m.senderName,
              tag: m.senderTag,
              content: m.content,
              time: new Date(m.timestamp).toISOString(),
              type: m.type
            }))
          });
        } catch (e) {
          console.warn(`Failed to export ${conv.type}/${conv.id}:`, e);
        }
      }

      const allData = {
        version: '1.0',
        exportDate: new Date().toISOString(),
        identity: identityData,
        contacts: contactsData,
        rooms: roomsData,
        servers: serversData,
        unread: unreadData,
        peopleCache: peopleCacheData,
        conversations: conversations
      };

      const blob = new Blob([JSON.stringify(allData, null, 2)], { type: 'application/json' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = `popo-backup-${new Date().toISOString().slice(0, 10)}.json`;
      a.click();
      URL.revokeObjectURL(a.href);
      this.showToast('All data exported successfully', 'success');
    } catch (err) {
      this.showToast('Export failed: ' + err.message, 'error');
    }
  }

  async importAllData() {
    const input = document.createElement('input');
    input.type = 'file';
    input.accept = '.json';
    input.onchange = (e) => {
      const file = e.target.files[0];
      if (!file) return;
      const reader = new FileReader();
      reader.onload = async (ev) => {
        try {
          const data = JSON.parse(ev.target.result);
          if (!data.version || !data.identity) {
            throw new Error('Invalid backup file');
          }
          
          if (!confirm(`Import backup from ${new Date(data.exportDate).toLocaleString()}?\nThis will replace all current data!`)) {
            return;
          }

          // Import identity
          await this.identity.importIdentity(data.identity);
          this.updateIdentityUI();

          // Import contacts
          if (data.contacts) {
            const added = this.contacts.importContacts(data.contacts);
          }

          // Import rooms
          if (data.rooms) {
            this.roomList = data.rooms;
            this.saveRooms();
            this.renderRoomList();
          }

          // Import servers
          if (data.servers) {
            this.mqtt.servers = data.servers;
            this.mqtt.saveServers();
            const active = data.servers.find(s => s.active);
            if (active) {
              this.mqtt.switchServer(active.id);
            }
          }

          // Import unread counts
          if (data.unread) {
            this.unreadCounts = data.unread;
            this.saveUnread();
          }

          // Import people cache
          if (data.peopleCache) {
            this.peopleCache._byCard = data.peopleCache.byCard || {};
            this.peopleCache._byInbox = data.peopleCache.byInbox || {};
            this.peopleCache.save();
          }

          // Import chat history
          if (data.conversations) {
            for (const conv of data.conversations) {
              const key = this.chatStore.getConversationKey(conv.type, conv.id);
              for (const msg of conv.messages) {
                await this.chatStore.saveMessage({
                  msgId: 'hist_' + crypto.randomUUID(),
                  conversation: key,
                  senderName: msg.sender,
                  senderTag: msg.tag,
                  content: msg.content,
                  timestamp: new Date(msg.time).getTime(),
                  type: msg.type || 'text'
                });
              }
            }
          }

          this.renderContactsList();
          this.showToast('All data imported successfully', 'success');
        } catch (err) {
          this.showToast('Import failed: ' + err.message, 'error');
        }
      };
      reader.readAsText(file);
    };
    input.click();
  }

  resetIdentity() {
    if (confirm('Reset identity and all data?')) {
      this.mqtt.disconnect();
      this.identity.resetIdentity();
      window.location.reload();
    }
  }

  // ===== Utilities =====

  escapeHtml(text) {
    const d = document.createElement('div');
    d.textContent = text;
    return d.innerHTML;
  }

  escapeAttr(text) {
    return text.replace(/&/g, '&amp;').replace(/'/g, '&#39;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  }

  showToast(message, type = 'info') {
    const toast = document.createElement('div');
    toast.className = `toast toast-${type}`;
    toast.textContent = message;
    document.getElementById('toastContainer').appendChild(toast);
    setTimeout(() => { toast.classList.add('toast-hide'); setTimeout(() => toast.remove(), 300); }, 3000);
  }
}

let app;
document.addEventListener('DOMContentLoaded', () => {
  app = new App();
  app.init();
});
