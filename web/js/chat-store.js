/**
 * ChatStore Module - Manages local chat history (IndexedDB-backed)
 */

class ChatStore {
  constructor() {
    this.dbName = 'PopoChatDB';
    this.dbVersion = 1;
    this.db = null;
  }

  async init() {
    return new Promise((resolve, reject) => {
      const request = indexedDB.open(this.dbName, this.dbVersion);
      request.onerror = () => reject(request.error);
      request.onsuccess = () => { this.db = request.result; resolve(); };
      request.onupgradeneeded = (event) => {
        const db = event.target.result;
        if (!db.objectStoreNames.contains('messages')) {
          const store = db.createObjectStore('messages', { keyPath: 'msgId' });
          store.createIndex('conversation', 'conversation', { unique: false });
          store.createIndex('timestamp', 'timestamp', { unique: false });
        }
        if (!db.objectStoreNames.contains('pendingMessages')) {
          db.createObjectStore('pendingMessages', { keyPath: 'msgId' });
        }
      };
    });
  }

  getConversationKey(type, id) {
    return `${type}:${id}`;
  }

  async saveMessage(msg) {
    if (!this.db) return;
    return new Promise((resolve, reject) => {
      const tx = this.db.transaction('messages', 'readwrite');
      tx.objectStore('messages').put(msg);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  }

  async getMessages(conversationKey, limit = 50) {
    if (!this.db) return [];
    return new Promise((resolve, reject) => {
      const tx = this.db.transaction('messages', 'readonly');
      const index = tx.objectStore('messages').index('conversation');
      const request = index.getAll(conversationKey);
      request.onsuccess = () => {
        const messages = request.result
          .sort((a, b) => a.timestamp - b.timestamp)
          .slice(-limit);
        resolve(messages);
      };
      request.onerror = () => reject(request.error);
    });
  }

  async getLatestMessage(conversationKey) {
    if (!this.db) return null;
    return new Promise((resolve, reject) => {
      const tx = this.db.transaction('messages', 'readonly');
      const index = tx.objectStore('messages').index('conversation');
      const request = index.openCursor(null, 'prev');
      request.onsuccess = (event) => {
        const cursor = event.target.result;
        if (!cursor) { resolve(null); return; }
        if (cursor.value.conversation === conversationKey) {
          resolve(cursor.value);
        } else {
          cursor.continue();
        }
      };
      request.onerror = () => reject(request.error);
    });
  }

  async searchMessages(query, conversationKey = null) {
    if (!this.db || !query) return [];
    return new Promise((resolve, reject) => {
      const tx = this.db.transaction('messages', 'readonly');
      const store = tx.objectStore('messages');
      const results = [];
      const q = query.toLowerCase();

      const iterateCursor = (cursor) => {
        if (!cursor) { resolve(results); return; }
        const msg = cursor.value;
        const matchConversation = !conversationKey || msg.conversation === conversationKey;
        const matchContent = msg.content && msg.content.toLowerCase().includes(q);
        const matchSender = msg.senderName && msg.senderName.toLowerCase().includes(q);
        if (matchConversation && (matchContent || matchSender)) {
          results.push(msg);
        }
        cursor.continue();
      };

      if (conversationKey) {
        const index = store.index('conversation');
        const request = index.openCursor(conversationKey);
        request.onsuccess = (e) => iterateCursor(e.target.result);
      } else {
        const request = store.openCursor();
        request.onsuccess = (e) => iterateCursor(e.target.result);
      }
      request.onerror = () => reject(request.error);
    });
  }

  async hasMessage(msgId) {
    if (!this.db) return false;
    return new Promise((resolve, reject) => {
      const request = this.db.transaction('messages', 'readonly')
        .objectStore('messages').get(msgId);
      request.onsuccess = () => resolve(!!request.result);
      request.onerror = () => reject(request.error);
    });
  }

  async savePendingMessage(msg) {
    if (!this.db) return;
    return new Promise((resolve, reject) => {
      const tx = this.db.transaction('pendingMessages', 'readwrite');
      tx.objectStore('pendingMessages').put(msg);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  }

  async getPendingMessages() {
    if (!this.db) return [];
    return new Promise((resolve, reject) => {
      const request = this.db.transaction('pendingMessages', 'readonly')
        .objectStore('pendingMessages').getAll();
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error);
    });
  }

  async removePendingMessage(msgId) {
    if (!this.db) return;
    return new Promise((resolve, reject) => {
      const tx = this.db.transaction('pendingMessages', 'readwrite');
      tx.objectStore('pendingMessages').delete(msgId);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  }

  async clearConversation(conversationKey) {
    if (!this.db) return;
    return new Promise((resolve, reject) => {
      const tx = this.db.transaction('messages', 'readwrite');
      const index = tx.objectStore('messages').index('conversation');
      const request = index.openCursor(conversationKey);
      request.onsuccess = (event) => {
        const cursor = event.target.result;
        if (cursor) { cursor.delete(); cursor.continue(); }
      };
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
  }

  async getMessageCount(conversationKey) {
    if (!this.db) return 0;
    return new Promise((resolve, reject) => {
      const tx = this.db.transaction('messages', 'readonly');
      const index = tx.objectStore('messages').index('conversation');
      const request = index.count(conversationKey);
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error);
    });
  }

  async exportConversation(conversationKey) {
    const messages = await this.getMessages(conversationKey, 10000);
    return messages.map(m => ({
      sender: m.senderName,
      tag: m.senderTag,
      content: m.content,
      time: new Date(m.timestamp).toISOString(),
      type: m.type
    }));
  }
}

window.ChatStore = ChatStore;
