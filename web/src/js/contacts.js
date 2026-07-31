/**
 * Contacts Module - Manages the local contact list
 */

class ContactsManager {
  constructor() {
    this.contacts = [];
    this.load();
  }

  load() {
    try {
      const raw = localStorage.getItem(STORAGE_KEYS.CONTACTS);
      const data = raw ? JSON.parse(raw) : null;
      this.contacts = data?.contacts || [];
    } catch {
      this.contacts = [];
    }
  }

  save() {
    localStorage.setItem(STORAGE_KEYS.CONTACTS, JSON.stringify({
      contacts: this.contacts
    }));
  }

  add(contact) {
    if (!contact.inboxUuid || typeof contact.inboxUuid !== 'string' || contact.inboxUuid.trim() === '') {
      return false;
    }
    if (this.exists(contact.inboxUuid)) return false;
    this.contacts.push({
      inboxUuid: contact.inboxUuid,
      cardUuid: contact.cardUuid || '',
      tag: contact.tag || '',
      defaultName: contact.defaultName || 'Unknown',
      remark: contact.remark || '',
      pairTopic: contact.pairTopic || '',
      publicKey: contact.publicKey || '',
      addedAt: Date.now(),
      isBlocked: false,
      lastMessage: null,
      lastMessageTime: 0
    });
    this.save();
    return true;
  }

  remove(inboxUuid) {
    this.contacts = this.contacts.filter(c => c.inboxUuid !== inboxUuid);
    this.save();
  }

  removeBatch(inboxUuids) {
    const set = new Set(inboxUuids);
    this.contacts = this.contacts.filter(c => !set.has(c.inboxUuid));
    this.save();
  }

  update(inboxUuid, updates) {
    const contact = this.get(inboxUuid);
    if (!contact) return false;
    const safeUpdates = {};
    const allowed = ['remark', 'isBlocked', 'defaultName', 'tag', 'cardUuid', 'pairTopic', 'publicKey', 'lastMessage', 'lastMessageTime'];
    for (const key of allowed) {
      if (key in updates) safeUpdates[key] = updates[key];
    }
    Object.assign(contact, safeUpdates);
    this.save();
    return true;
  }

  get(inboxUuid) {
    return this.contacts.find(c => c.inboxUuid === inboxUuid);
  }

  getByCardUuid(cardUuid) {
    return this.contacts.find(c => c.cardUuid && c.cardUuid === cardUuid);
  }

  exists(inboxUuid) {
    return this.contacts.some(c => c.inboxUuid === inboxUuid);
  }

  getAll() {
    return [...this.contacts];
  }

  getSorted() {
    return [...this.contacts].sort((a, b) => (b.lastMessageTime || 0) - (a.lastMessageTime || 0));
  }

  getUnblocked() {
    return this.contacts.filter(c => !c.isBlocked);
  }

  getBlocked() {
    return this.contacts.filter(c => c.isBlocked);
  }

  isBlocked(inboxUuid) {
    const contact = this.get(inboxUuid);
    return contact?.isBlocked || false;
  }

  block(inboxUuid) {
    this.update(inboxUuid, { isBlocked: true });
  }

  unblock(inboxUuid) {
    this.update(inboxUuid, { isBlocked: false });
  }

  blockBatch(inboxUuids) {
    inboxUuids.forEach(id => this.block(id));
  }

  unblockBatch(inboxUuids) {
    inboxUuids.forEach(id => this.unblock(id));
  }

  setRemark(inboxUuid, remark) {
    if (remark && remark.length > 30) remark = remark.substring(0, 30);
    this.update(inboxUuid, { remark });
  }

  updateLastMessage(inboxUuid, content, timestamp) {
    this.update(inboxUuid, { lastMessage: content, lastMessageTime: timestamp });
  }

  getDisplayName(contact) {
    if (!contact) return 'Unknown';
    const name = contact.remark || contact.defaultName;
    return contact.tag ? `${name} [#${contact.tag}]` : name;
  }

  getShortName(contact) {
    if (!contact) return 'Unknown';
    return contact.remark || contact.defaultName;
  }

  findByName(query) {
    const q = query.toLowerCase();
    return this.contacts.filter(c =>
      c.defaultName.toLowerCase().includes(q) ||
      (c.remark && c.remark.toLowerCase().includes(q)) ||
      (c.tag && c.tag.toLowerCase().includes(q))
    );
  }

  exportContacts() {
    return { contacts: this.contacts.map(c => ({ ...c })) };
  }

  importContacts(data) {
    if (!data?.contacts || !Array.isArray(data.contacts)) return 0;
    let added = 0;
    for (const contact of data.contacts) {
      if (contact.inboxUuid && !this.exists(contact.inboxUuid)) {
        this.contacts.push({
          inboxUuid: contact.inboxUuid,
          cardUuid: contact.cardUuid || '',
          tag: contact.tag || '',
          defaultName: contact.defaultName || 'Unknown',
          remark: contact.remark || '',
          pairTopic: contact.pairTopic || '',
          publicKey: contact.publicKey || '',
          addedAt: contact.addedAt || Date.now(),
          isBlocked: contact.isBlocked || false,
          lastMessage: contact.lastMessage || null,
          lastMessageTime: contact.lastMessageTime || 0
        });
        added++;
      }
    }
    this.save();
    return added;
  }

  clear() {
    this.contacts = [];
    this.save();
  }
}

/**
 * PeopleCache - Distributed people info cache
 * Stores latest name/tag for every sender seen, keyed by cardUuid and inboxUuid.
 * Updated on every incoming message; used for display name resolution.
 */
class PeopleCache {
  constructor() {
    this._byCard = {};   // cardUuid -> { name, tag, inboxUuid }
    this._byInbox = {};  // inboxUuid -> { name, tag, cardUuid }
    this.load();
  }

  load() {
    try {
      const raw = localStorage.getItem('popo_people_cache');
      const data = raw ? JSON.parse(raw) : null;
      if (data) {
        this._byCard = data.byCard || {};
        this._byInbox = data.byInbox || {};
      }
    } catch { this._byCard = {}; this._byInbox = {}; }
  }

  save() {
    localStorage.setItem('popo_people_cache', JSON.stringify({
      byCard: this._byCard,
      byInbox: this._byInbox
    }));
  }

  update(senderCard, senderInbox, senderName, senderTag) {
    let changed = false;
    if (senderCard) {
      const existing = this._byCard[senderCard];
      if (!existing || existing.name !== senderName || existing.tag !== senderTag) {
        this._byCard[senderCard] = {
          name: senderName || (existing && existing.name) || 'Unknown',
          tag: senderTag || (existing && existing.tag) || '',
          inboxUuid: senderInbox || (existing && existing.inboxUuid) || ''
        };
        changed = true;
      }
      // Also update byInbox index
      if (senderInbox && (!this._byInbox[senderInbox] || this._byInbox[senderInbox].cardUuid !== senderCard)) {
        this._byInbox[senderInbox] = {
          name: senderName || 'Unknown',
          tag: senderTag || '',
          cardUuid: senderCard
        };
        changed = true;
      }
    } else if (senderInbox) {
      const existing = this._byInbox[senderInbox];
      if (!existing || existing.name !== senderName || existing.tag !== senderTag) {
        this._byInbox[senderInbox] = {
          name: senderName || (existing && existing.name) || 'Unknown',
          tag: senderTag || (existing && existing.tag) || '',
          cardUuid: ''
        };
        changed = true;
      }
    }
    if (changed) this.save();
  }

  getByCard(cardUuid) {
    return this._byCard[cardUuid] || null;
  }

  getByInbox(inboxUuid) {
    return this._byInbox[inboxUuid] || null;
  }

  getName(senderCard, senderInbox) {
    if (senderCard) {
      const e = this._byCard[senderCard];
      if (e) return e.name;
    }
    if (senderInbox) {
      const e = this._byInbox[senderInbox];
      if (e) return e.name;
    }
    return null;
  }

  getTag(senderCard, senderInbox) {
    if (senderCard) {
      const e = this._byCard[senderCard];
      if (e) return e.tag;
    }
    if (senderInbox) {
      const e = this._byInbox[senderInbox];
      if (e) return e.tag;
    }
    return null;
  }

  getDisplayName(senderCard, senderInbox) {
    const name = this.getName(senderCard, senderInbox);
    const tag = this.getTag(senderCard, senderInbox);
    if (!name) return null;
    return tag ? `${name} [#${tag}]` : name;
  }
}

window.PeopleCache = PeopleCache;
window.ContactsManager = ContactsManager;
