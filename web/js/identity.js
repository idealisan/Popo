/**
 * Identity Module - Manages user identity (UUID, fingerprint, local storage)
 */

const STORAGE_KEYS = {
  PROFILE: 'popo_profile',
  CONTACTS: 'popo_contacts',
  CHAT_HISTORY: 'popo_chat_history',
  ROOMS: 'popo_rooms',
  UNREAD: 'popo_unread'
};

class IdentityManager {
  constructor() {
    this.profile = null;
  }

  async init() {
    this.profile = this.loadProfile();
    if (!this.profile) {
      this.profile = await this.generateNewProfile();
      this.saveProfile();
    }
    return this.profile;
  }

  loadProfile() {
    try {
      const raw = localStorage.getItem(STORAGE_KEYS.PROFILE);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return null;
    }
  }

  saveProfile() {
    localStorage.setItem(STORAGE_KEYS.PROFILE, JSON.stringify(this.profile));
  }

  async generateNewProfile() {
    const inboxUuid = 'inbox_' + crypto.randomUUID();
    const cardUuid = 'card_' + crypto.randomUUID();
    const clientId = 'client_' + crypto.randomUUID();
    const nickname = 'User' + Math.floor(Math.random() * 8999 + 1000);
    const tag = await this.calculateFingerprint(inboxUuid);

    return {
      version: '1.0',
      nickname,
      tag,
      inboxUuid,
      cardUuid,
      clientId,
      createdAt: Date.now()
    };
  }

  async calculateFingerprint(input) {
    const encoder = new TextEncoder();
    const hashBuffer = await crypto.subtle.digest('SHA-256', encoder.encode(input));
    const hashArray = Array.from(new Uint8Array(hashBuffer));
    const hashHex = hashArray.map(b => b.toString(16).padStart(2, '0')).join('');
    return hashHex.substring(0, 6).toUpperCase();
  }

  validateNickname(name) {
    if (!name || typeof name !== 'string') return { valid: false, error: 'Nickname is required' };
    const trimmed = name.trim();
    if (trimmed.length === 0) return { valid: false, error: 'Nickname cannot be empty' };
    if (trimmed.length > 20) return { valid: false, error: 'Nickname must be 20 characters or less' };
    if (trimmed.length < 2) return { valid: false, error: 'Nickname must be at least 2 characters' };
    if (/[<>&"'/\\]/.test(trimmed)) return { valid: false, error: 'Nickname contains invalid characters' };
    return { valid: true, value: trimmed };
  }

  async updateNickname(newNickname) {
    const result = this.validateNickname(newNickname);
    if (!result.valid) return { success: false, error: result.error };

    this.profile.nickname = result.value;
    this.profile.tag = await this.calculateFingerprint(this.profile.inboxUuid);
    this.saveProfile();
    return { success: true, profile: this.profile };
  }

  getDisplayName() {
    if (!this.profile) return 'Unknown';
    return `${this.profile.nickname} [#${this.profile.tag}]`;
  }

  generateColorFromCardId(cardUuid) {
    if (!cardUuid) return '#64748b';
    
    // Simple hash function to generate consistent color from UUID
    let hash = 0;
    for (let i = 0; i < cardUuid.length; i++) {
      const char = cardUuid.charCodeAt(i);
      hash = ((hash << 5) - hash) + char;
      hash = hash & hash; // Convert to 32-bit integer
    }
    
    // Convert hash to HSL color
    const hue = Math.abs(hash) % 360;
    const saturation = 70 + (Math.abs(hash >> 8) % 30); // 70-100%
    const lightness = 45 + (Math.abs(hash >> 16) % 20); // 45-65%
    
    return `hsl(${hue}, ${saturation}%, ${lightness}%)`;
  }

  getAvatarColor(cardUuid = null) {
    const targetCardUuid = cardUuid || this.profile.cardUuid;
    return this.generateColorFromCardId(targetCardUuid);
  }

  getAvatarInitials(nickname = null) {
    const name = nickname || this.profile.nickname;
    return name.slice(0, 2).toUpperCase();
  }

  exportIdentity() {
    return {
      version: this.profile.version,
      nickname: this.profile.nickname,
      tag: this.profile.tag,
      inboxUuid: this.profile.inboxUuid,
      cardUuid: this.profile.cardUuid,
      clientId: this.profile.clientId,
      createdAt: this.profile.createdAt
    };
  }

  async importIdentity(data) {
    if (!data.inboxUuid || !data.cardUuid || !data.clientId) {
      throw new Error('Invalid identity data: missing required fields');
    }
    const tag = await this.calculateFingerprint(data.inboxUuid);
    this.profile = {
      version: data.version || '1.0',
      nickname: data.nickname || 'ImportedUser',
      tag,
      inboxUuid: data.inboxUuid,
      cardUuid: data.cardUuid,
      clientId: data.clientId,
      createdAt: data.createdAt || Date.now()
    };
    this.saveProfile();
    return this.profile;
  }

  resetIdentity() {
    Object.values(STORAGE_KEYS).forEach(k => localStorage.removeItem(k));
    this.profile = null;
  }
}

window.IdentityManager = IdentityManager;
window.STORAGE_KEYS = STORAGE_KEYS;
