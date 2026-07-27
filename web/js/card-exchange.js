/**
 * Card Exchange Module - Friend request protocol
 */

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
  }

  handleCardMessage(data) {
    if (data.type === 'CARD_REQUEST') this.handleCardRequest(data);
    else if (data.type === 'CARD_ACCEPT') this.handleCardAccept(data);
    else if (data.type === 'CARD_REJECT') this.handleCardReject(data);
  }

  handleCardReject(data) {
    // Remove any pending request to this person
    const sentRequest = Array.from(this.pendingRequests.values()).find(
      req => req.targetCardUuid === data.fromCardUuid && req.targetCardUuid
    );
    
    if (sentRequest) {
      this.pendingRequests.delete('out_' + sentRequest.targetCardUuid);
      window.dispatchEvent(new CustomEvent('card-received-reject', { detail: data }));
    }
  }

  handleCardRequest(data) {
    if (this.contacts.exists(data.fromInboxUuid)) return;
    if (this.pendingRequests.has(data.msgId)) return;

    this.pendingRequests.set(data.msgId, { ...data, receivedAt: Date.now() });
    window.dispatchEvent(new CustomEvent('card-request-received', { detail: data }));
  }

  handleCardAccept(data) {
    const existing = this.contacts.get(data.myInboxUuid);
    if (!existing) {
      this.contacts.add({
        inboxUuid: data.myInboxUuid,
        cardUuid: '',
        tag: data.fromTag,
        defaultName: data.fromName,
        remark: ''
      });
    }
    this.mqtt.sendCardAck(data.myInboxUuid);
    window.dispatchEvent(new CustomEvent('card-accept-received', { detail: data }));
  }

  sendRequest(targetCardUuid, targetName, targetTag) {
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

  acceptRequest(msgId) {
    const request = this.pendingRequests.get(msgId);
    if (!request) return false;
    this.mqtt.sendCardAccept(request.fromCardUuid);
    this.contacts.add({
      inboxUuid: request.fromInboxUuid,
      cardUuid: request.fromCardUuid,
      tag: request.fromTag,
      defaultName: request.fromName,
      remark: ''
    });
    this.pendingRequests.delete(msgId);
    window.dispatchEvent(new CustomEvent('card-accepted', {
      detail: { contactName: request.fromName, contactTag: request.fromTag, inboxUuid: request.fromInboxUuid }
    }));
    return true;
  }

  rejectRequest(msgId) {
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
