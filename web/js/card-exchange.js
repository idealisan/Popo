class CardExchangeManager {
  constructor(mqttManager, contactsManager, identityManager) {
    this.mqtt = mqttManager;
    this.contacts = contactsManager;
    this.identity = identityManager;
    this.pendingRequests = new Map();
    this.setupListeners();
  }

  setupListeners() {
    this.mqtt.on('card_message', (data) => this.handleCardMessage(data));
    this.mqtt.on('pair_message', (data) => this.handlePairMessage(data));
  }

  handleCardMessage(data) {
    if (data.type === 'CARD_REQUEST') this.handleCardRequest(data);
    else if (data.type === 'CARD_ACCEPT') this.handleCardAccept(data);
    else if (data.type === 'CARD_REJECT') this.handleCardReject(data);
  }

  handlePairMessage(data) {
    const msg = data.data;
    if (msg.type === 'CARD_ACK') this.handleCardAck(data.topic, msg);
  }

  handleCardReject(data) {
    const sentRequest = Array.from(this.pendingRequests.values()).find(
      req => req.targetCardUuid === data.fromCardUuid
    );
    if (sentRequest) {
      this.pendingRequests.delete('out_' + sentRequest.targetCardUuid);
      window.dispatchEvent(new CustomEvent('card-received-reject', { detail: data }));
    }
  }

  handleCardRequest(data) {
    if (this.contacts.exists(data.fromInboxUuid)) return;
    if (this.pendingRequests.has(data.msgId)) return;
    if (!data.fromPubKey) {
      return;
    }
    this.pendingRequests.set(data.msgId, { ...data, receivedAt: Date.now() });
    window.dispatchEvent(new CustomEvent('card-request-received', { detail: data }));
  }

  async handleCardAccept(data) {
    if (!data.encryptedSeed) return;
    try {
      const privKey = await this.identity.importPrivateKey(this.identity.profile.privateKey);
      const encryptedBytes = Uint8Array.from(atob(data.encryptedSeed), c => c.charCodeAt(0));
      const decrypted = await crypto.subtle.decrypt(
        { name: 'RSA-OAEP' },
        privKey,
        encryptedBytes
      );
      const seed = new Uint8Array(decrypted);
      const pairTopic = await this.computePairTopic(seed);
      this.mqtt.subscribePairTopic(pairTopic);
      this.contacts.add({
        inboxUuid: data.myInboxUuid,
        cardUuid: data.fromCardUuid || '',
        tag: data.fromTag || '',
        defaultName: data.fromName || 'Unknown',
        pairTopic: pairTopic,
        remark: ''
      });
      this.mqtt.sendCardAckOnPair(pairTopic);
      const sentKey = 'out_' + (data.fromCardUuid || '');
      this.pendingRequests.delete(sentKey);
      window.dispatchEvent(new CustomEvent('card-accept-received', { detail: data }));
    } catch (e) {
      console.error('Failed to decrypt card accept:', e);
    }
  }

  async acceptRequest(msgId) {
    const request = this.pendingRequests.get(msgId);
    if (!request) return false;
    if (!request.fromPubKey) return false;
    try {
      const pubKey = await this.identity.importPublicKey(request.fromPubKey);
      const seed = crypto.getRandomValues(new Uint8Array(32));
      const encrypted = await crypto.subtle.encrypt(
        { name: 'RSA-OAEP' },
        pubKey,
        seed
      );
      const encryptedSeed = btoa(String.fromCharCode(...new Uint8Array(encrypted)));
      const pairTopic = await this.computePairTopic(seed);
      this.mqtt.subscribePairTopic(pairTopic);
      const targetCardUuid = request.fromCardUuid;
      this.mqtt.sendCardAccept(
        targetCardUuid,
        encryptedSeed,
        this.identity.profile.nickname,
        this.identity.profile.tag,
        this.identity.profile.cardUuid
      );
      this.contacts.add({
        inboxUuid: request.fromInboxUuid,
        cardUuid: request.fromCardUuid,
        tag: request.fromTag,
        defaultName: request.fromName,
        pairTopic: pairTopic,
        publicKey: request.fromPubKey,
        remark: ''
      });
      this.mqtt.sendCardAckOnPair(pairTopic);
      this.pendingRequests.delete(msgId);
      window.dispatchEvent(new CustomEvent('card-accepted', {
        detail: {
          contactName: request.fromName,
          contactTag: request.fromTag,
          inboxUuid: request.fromInboxUuid,
          pairTopic: pairTopic
        }
      }));
      return true;
    } catch (e) {
      console.error('Failed to accept request:', e);
      return false;
    }
  }

  handleCardAck(topic, msg) {
    const contact = this.contacts.getAll().find(c => c.pairTopic === topic);
    if (contact) {
      window.dispatchEvent(new CustomEvent('card-ack-received', {
        detail: { pairTopic: topic, senderName: msg.senderName, senderTag: msg.senderTag }
      }));
    }
  }

  async sendRequest(targetCardUuid, targetName, targetTag) {
    if (!targetCardUuid) return false;
    if (this.hasPendingRequest(targetCardUuid)) return false;
    if (this.contacts.getByCardUuid(targetCardUuid)) return false;

    this.mqtt.sendCardRequest(targetCardUuid);
    this.pendingRequests.set('out_' + targetCardUuid, {
      targetCardUuid, targetName, targetTag, sentAt: Date.now()
    });
    window.dispatchEvent(new CustomEvent('card-request-sent', {
      detail: { targetCardUuid, targetName, targetTag }
    }));
    return true;
  }

  async computePairTopic(seed) {
    const hashBuffer = await crypto.subtle.digest('SHA-256', seed);
    const hashArray = Array.from(new Uint8Array(hashBuffer));
    const hashHex = hashArray.map(b => b.toString(16).padStart(2, '0')).join('');
    return 'chat/pair/' + hashHex;
  }

  rejectRequest(msgId) {
    const request = this.pendingRequests.get(msgId);
    if (request) {
      this.mqtt.publish(`sys/cards/${request.fromCardUuid}`, JSON.stringify({
        type: 'CARD_REJECT',
        msgId: 'rej_' + crypto.randomUUID(),
        fromName: this.identity.profile.nickname,
        fromTag: this.identity.profile.tag,
        fromCardUuid: this.identity.profile.cardUuid,
        timestamp: Date.now()
      }), { qos: 1 });
    }
    this.pendingRequests.delete(msgId);
    window.dispatchEvent(new CustomEvent('card-rejected', { detail: { msgId } }));
  }

  getPendingRequests() {
    return Array.from(this.pendingRequests.values()).filter(r => r.msgId);
  }

  getSentRequests() {
    return Array.from(this.pendingRequests.values()).filter(r => r.targetCardUuid);
  }

  hasPendingRequest(cardUuid) {
    for (const req of this.pendingRequests.values()) {
      if (req.fromCardUuid === cardUuid || req.targetCardUuid === cardUuid) return true;
    }
    return false;
  }

  cancelRequest(cardUuid) {
    this.pendingRequests.delete('out_' + cardUuid);
  }
}

window.CardExchangeManager = CardExchangeManager;