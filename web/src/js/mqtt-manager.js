/**
 * MQTT Manager - Handles MQTT 5.0 WebSocket connection and message routing
 */

let MQTT_CONFIG = {
  BROKER_URL: 'wss://broker.emqx.io:8084/mqtt',
  DEFAULT_ROOM: 'default',
  SESSION_EXPIRY: 2592000,
  MESSAGE_EXPIRY: 604800,
  RECONNECT_INTERVAL: 3000,
  CONNECT_TIMEOUT: 5000
};

const DEFAULT_SERVERS = [
  { id: 'emqx', name: 'EMQX Public', url: 'wss://broker.emqx.io:8084/mqtt', active: true }
];

class MQTTManager {
  constructor() {
    this.client = null;
    this.profile = null;
    this.handlers = new Map();
    this.connected = false;
    this.subscribedRooms = new Set();
    this.subscribedPairTopics = new Set();
    this.servers = this.loadServers();
    this.activeServerId = this.servers.find(s => s.active)?.id || this.servers[0]?.id;
    MQTT_CONFIG.BROKER_URL = this.getActiveServer()?.url || MQTT_CONFIG.BROKER_URL;
  }

  loadServers() {
    try {
      const raw = JSON.parse(localStorage.getItem('popo_mqtt_servers') || 'null');
      if (raw && raw.length) return raw;
    } catch {}
    return [...DEFAULT_SERVERS];
  }

  saveServers() {
    localStorage.setItem('popo_mqtt_servers', JSON.stringify(this.servers));
  }

  getActiveServer() {
    return this.servers.find(s => s.id === this.activeServerId) || this.servers[0];
  }

  addServer(name, url) {
    const id = 'srv_' + crypto.randomUUID().slice(0, 8);
    this.servers.push({ id, name, url, active: false });
    this.saveServers();
    return id;
  }

  removeServer(id) {
    if (this.servers.length <= 1) return false;
    const wasActive = this.activeServerId === id;
    this.servers = this.servers.filter(s => s.id !== id);
    if (wasActive) {
      this.servers[0].active = true;
      this.activeServerId = this.servers[0].id;
    }
    this.saveServers();
    return true;
  }

  switchServer(id) {
    const server = this.servers.find(s => s.id === id);
    if (!server) return false;
    this.servers.forEach(s => s.active = (s.id === id));
    this.activeServerId = id;
    MQTT_CONFIG.BROKER_URL = server.url;
    this.saveServers();
    this.disconnect();
    this.connect();
    return true;
  }

  setProfile(profile) {
    this.profile = profile;
  }

  on(event, handler) {
    if (!this.handlers.has(event)) this.handlers.set(event, []);
    this.handlers.get(event).push(handler);
  }

  off(event, handler) {
    const handlers = this.handlers.get(event);
    if (handlers) {
      this.handlers.set(event, handlers.filter(h => h !== handler));
    }
  }

  emit(event, data) {
    (this.handlers.get(event) || []).forEach(h => {
      try { h(data); } catch(e) { console.error('Handler error:', e); }
    });
  }

  connect() {
    if (this.client) this.disconnect();

    const options = {
      clientId: this.profile.clientId,
      clean: false,
      protocolVersion: 5,
      connectTimeout: MQTT_CONFIG.CONNECT_TIMEOUT,
      reconnectPeriod: MQTT_CONFIG.RECONNECT_INTERVAL,
      properties: {
        sessionExpiryInterval: MQTT_CONFIG.SESSION_EXPIRY
      },
      will: {
        topic: `chat/presence/${this.profile.inboxUuid}`,
        payload: JSON.stringify({ status: 'offline', timestamp: Date.now() }),
        qos: 0,
        retain: false
      }
    };

    this.client = mqtt.connect(MQTT_CONFIG.BROKER_URL, options);

    this.client.on('connect', () => {
      this.connected = true;
      this.emit('connected');
      this.publishPresence('online');
      this.subscribePersonalTopics();
      this.subscribeTestTopics();
    });

    this.client.on('message', (topic, payload) => this.handleMessage(topic, payload));
    this.client.on('error', (err) => this.emit('error', err));
    this.client.on('close', () => { this.connected = false; this.emit('disconnected'); });
    this.client.on('reconnect', () => this.emit('reconnecting'));
  }

  subscribeTestTopics() {
    if (this.client && this.connected) {
      this.client.subscribe('test/response', { qos: 0 });
    }
  }

  unsubscribeTestTopics() {
    if (this.client) {
      this.client.unsubscribe('test/response');
    }
  }

  disconnect() {
    if (this.client) {
      this.publishPresence('offline');
      this.unsubscribeTestTopics();
      this.client.end(true);
      this.client = null;
      this.connected = false;
    }
  }

  subscribePersonalTopics() {
    if (!this.client || !this.connected) return;
    this.subscribe(`chat/private/${this.profile.inboxUuid}`, { qos: 1 });
    this.subscribe(`sys/cards/${this.profile.cardUuid}`, { qos: 1 });
    this.subscribe(`chat/public/${MQTT_CONFIG.DEFAULT_ROOM}`, { qos: 0 });
    this.subscribedRooms.add(MQTT_CONFIG.DEFAULT_ROOM);
    this.subscribedPairTopics.forEach(topic => this.subscribe(topic, { qos: 1 }));
  }

  subscribePairTopic(pairTopic) {
    if (!pairTopic) return;
    this.subscribedPairTopics.add(pairTopic);
    if (this.client && this.connected) {
      this.subscribe(pairTopic, { qos: 1 });
    }
  }

  unsubscribePairTopic(pairTopic) {
    if (!pairTopic) return;
    this.subscribedPairTopics.delete(pairTopic);
    if (this.client && this.connected) {
      this.client.unsubscribe(pairTopic);
    }
  }

  subscribeRoom(roomId) {
    if (!this.client || !this.connected) return;
    if (this.subscribedRooms.has(roomId)) return;
    this.subscribe(`chat/public/${roomId}`, { qos: 0 });
    this.subscribedRooms.add(roomId);
  }

  unsubscribeRoom(roomId) {
    if (!this.client || !this.connected) return;
    this.client.unsubscribe(`chat/public/${roomId}`);
    this.subscribedRooms.delete(roomId);
  }

  subscribe(topic, options = {}) {
    if (!this.client || !this.connected) return;
    this.client.subscribe(topic, options, (err) => {
      if (err) this.emit('subscribe_error', { topic, error: err });
    });
  }

  publish(topic, payload, options = {}) {
    if (!this.client || !this.connected) return false;
    const message = typeof payload === 'string' ? payload : JSON.stringify(payload);
    this.client.publish(topic, message, options, (err) => {
      if (err) this.emit('publish_error', { topic, error: err });
    });
    return true;
  }

  publishPresence(status) {
    this.publish(`chat/presence/${this.profile.inboxUuid}`, {
      userId: this.profile.inboxUuid,
      nickname: this.profile.nickname,
      tag: this.profile.tag,
      status,
      timestamp: Date.now()
    }, { qos: 0 });
  }

  sendPublicMessage(roomId, content, type = 'text') {
    const msg = {
      msgId: 'msg_' + crypto.randomUUID(),
      senderCard: this.profile.cardUuid,
      senderName: this.profile.nickname,
      senderTag: this.profile.tag,
      roomId,
      type,
      content,
      timestamp: Date.now()
    };
    this.publish(`chat/public/${roomId}`, msg, { qos: 0 });
    return msg;
  }

  sendPrivateMessage(targetInboxUuid, content, type = 'text') {
    const msg = {
      msgId: 'msg_' + crypto.randomUUID(),
      senderInbox: this.profile.inboxUuid,
      senderCard: this.profile.cardUuid,
      senderName: this.profile.nickname,
      senderTag: this.profile.tag,
      type,
      content,
      timestamp: Date.now()
    };
    this.publish(`chat/private/${targetInboxUuid}`, msg, {
      qos: 1,
      properties: { messageExpiryInterval: MQTT_CONFIG.MESSAGE_EXPIRY }
    });
    return msg;
  }

  sendCardRequest(targetCardUuid) {
    const msg = {
      type: 'CARD_REQUEST',
      msgId: 'req_' + crypto.randomUUID(),
      fromName: this.profile.nickname,
      fromTag: this.profile.tag,
      fromCardUuid: this.profile.cardUuid,
      fromInboxUuid: this.profile.inboxUuid,
      fromPubKey: this.profile.publicKey || '',
      timestamp: Date.now()
    };
    this.publish(`sys/cards/${targetCardUuid}`, msg, { qos: 1 });
    return msg;
  }

  sendCardAccept(targetCardUuid, encryptedSeed, fromName, fromTag, fromCardUuid) {
    const msg = {
      type: 'CARD_ACCEPT',
      msgId: 'acc_' + crypto.randomUUID(),
      fromName: fromName || this.profile.nickname,
      fromTag: fromTag || this.profile.tag,
      fromCardUuid: fromCardUuid || this.profile.cardUuid,
      myInboxUuid: this.profile.inboxUuid,
      encryptedSeed: encryptedSeed,
      timestamp: Date.now()
    };
    this.publish(`sys/cards/${targetCardUuid}`, msg, { qos: 1 });
    return msg;
  }

  sendCardAckOnPair(pairTopic) {
    const msg = {
      type: 'CARD_ACK',
      msgId: 'ack_' + crypto.randomUUID(),
      senderInbox: this.profile.inboxUuid,
      senderCard: this.profile.cardUuid,
      senderName: this.profile.nickname,
      senderTag: this.profile.tag,
      content: '[Friend Request Accepted]',
      timestamp: Date.now()
    };
    this.publish(pairTopic, msg, { qos: 1 });
    return msg;
  }

  sendPairMessage(pairTopic, content, type = 'text') {
    const msg = {
      msgId: 'msg_' + crypto.randomUUID(),
      senderInbox: this.profile.inboxUuid,
      senderCard: this.profile.cardUuid,
      senderName: this.profile.nickname,
      senderTag: this.profile.tag,
      type,
      content,
      timestamp: Date.now()
    };
    this.publish(pairTopic, msg, {
      qos: 1,
      properties: { messageExpiryInterval: MQTT_CONFIG.MESSAGE_EXPIRY }
    });
    return msg;
  }

  handleMessage(topic, payload) {
    try {
      const data = JSON.parse(payload.toString());
      if (topic.startsWith('chat/presence/')) { this.emit('presence', data); return; }
      if (topic.startsWith('sys/cards/')) { this.emit('card_message', data); return; }
      if (topic.startsWith('test/response')) { this.emit('test_response', data); return; }
      if (topic.startsWith('chat/public/')) {
        const roomId = topic.split('/').pop();
        this.emit('public_message', { topic, roomId, data });
        return;
      }
      if (topic.startsWith('chat/pair/')) {
        this.emit('pair_message', { topic, data });
        return;
      }
      if (topic.startsWith('chat/private/')) {
        this.emit('private_message', { topic, data });
        return;
      }
      this.emit('message', { topic, data });
    } catch (e) {
      this.emit('parse_error', { topic, error: e });
    }
  }

  isConnected() {
    return this.connected && this.client?.connected;
  }
}

window.MQTTManager = MQTTManager;
window.MQTT_CONFIG = MQTT_CONFIG;
