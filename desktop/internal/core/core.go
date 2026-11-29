package core

import (
	"encoding/json"
	"errors"
	"fmt"
	"regexp"
	"sort"
	"strings"
	"sync"
	"time"
)

var (
	errNotConnected   = errors.New("MQTT is not connected")
	errUnsupportedURL = errors.New("MQTT server URL must start with ws:// or wss://")
	invalidRoomChars  = regexp.MustCompile(`[^a-z0-9_-]`)
)

// Snapshot is an immutable copy of the state used by the UI view.
type Snapshot struct {
	Language   string
	Profile    Profile
	Contacts   []Contact
	Rooms      []string
	Servers    []Server
	Unread     map[string]int
	Messages   map[string][]Message
	Pending    []*Pending
	Requests   map[string]*CardRequest
	Incoming   *CardRequest
	Stranger   *Stranger
	People     PeopleCache
	Connected  bool
	Status     string
	ActiveConv string
}

// Core coordinates identity, persistence, MQTT and the friend-request protocol.
type Core struct {
	Store      *Store
	MQTT       *MQTT
	mu         sync.Mutex
	connected  bool
	status     string
	incoming   *CardRequest
	stranger   *Stranger
	activeConv string
	onChange   func()
}

func Load(dataDir string) (*Core, error) {
	store, err := OpenStore(dataDir)
	if err != nil {
		return nil, err
	}
	c := &Core{Store: store, status: "Offline"}
	c.MQTT = newMQTT(c)
	return c, nil
}

func (c *Core) SetOnChange(fn func()) { c.onChange = fn }

func (c *Core) notify() {
	if c.onChange != nil {
		c.onChange()
	}
}

// Snapshot returns an immutable copy of the current state for the UI.
func (c *Core) Snapshot() Snapshot { return c.snapshot() }

func (c *Core) snapshot() Snapshot {
	c.mu.Lock()
	defer c.mu.Unlock()
	s := Snapshot{
		Language:   c.Store.Data.Language,
		Connected:  c.connected,
		Status:     c.status,
		Incoming:   c.incoming,
		Stranger:   c.stranger,
		ActiveConv: c.activeConv,
	}
	if c.Store.Profile != nil {
		s.Profile = *c.Store.Profile
	}
	d := c.Store.Data
	s.Contacts = make([]Contact, 0, len(d.Contacts))
	for _, ct := range d.Contacts {
		s.Contacts = append(s.Contacts, *ct)
	}
	sort.Slice(s.Contacts, func(i, j int) bool {
		return s.Contacts[i].AddedAt < s.Contacts[j].AddedAt
	})
	s.Rooms = append([]string{}, d.Rooms...)
	s.Servers = make([]Server, 0, len(d.Servers))
	for _, sv := range d.Servers {
		s.Servers = append(s.Servers, *sv)
	}
	s.Unread = make(map[string]int, len(d.Unread))
	for k, v := range d.Unread {
		s.Unread[k] = v
	}
	s.Messages = make(map[string][]Message, len(d.Messages))
	for k, v := range d.Messages {
		s.Messages[k] = append([]Message{}, v...)
	}
	s.Pending = make([]*Pending, 0, len(d.Pending))
	for _, p := range d.Pending {
		cp := *p
		s.Pending = append(s.Pending, &cp)
	}
	s.Requests = make(map[string]*CardRequest, len(d.Requests))
	for k, v := range d.Requests {
		cp := *v
		s.Requests[k] = &cp
	}
	s.People.ByCard = make(map[string]PeopleEntry, len(d.People.ByCard))
	for k, v := range d.People.ByCard {
		s.People.ByCard[k] = v
	}
	s.People.ByInbox = make(map[string]PeopleEntry, len(d.People.ByInbox))
	for k, v := range d.People.ByInbox {
		s.People.ByInbox[k] = v
	}
	return s
}

func (c *Core) HasIdentity() bool {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.Store.Profile != nil
}

func (c *Core) CreateIdentity(nickname string) error {
	p, err := NewProfile(nickname)
	if err != nil {
		return err
	}
	c.mu.Lock()
	err = c.Store.SaveProfile(p)
	c.mu.Unlock()
	if err != nil {
		return err
	}
	c.notify()
	return nil
}

func (c *Core) SetLanguage(lang string) {
	if lang != "en" && lang != "zh" {
		lang = "en"
	}
	c.mu.Lock()
	c.Store.Data.Language = lang
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) SetActiveConversation(conv string) {
	c.mu.Lock()
	c.activeConv = conv
	if conv != "" {
		c.Store.Data.Unread[conv] = 0
	}
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) Start() error {
	c.mu.Lock()
	p := c.Store.Profile
	var server string
	for _, s := range c.Store.Data.Servers {
		if s.Active {
			server = s.URL
			break
		}
	}
	if p == nil {
		c.mu.Unlock()
		return errors.New("no identity")
	}
	if server == "" {
		c.mu.Unlock()
		return errors.New("no active MQTT server")
	}
	inbox, client := p.InboxUUID, p.ClientID
	c.status = "Connecting..."
	c.mu.Unlock()
	c.notify()
	return c.MQTT.Start(server, client, inbox)
}

func (c *Core) Stop() { _ = c.MQTT.Stop() }

func (c *Core) onConnected(ok bool, status string) {
	c.mu.Lock()
	c.connected = ok
	if ok {
		c.status = "Online"
	} else {
		c.status = "Offline: " + status
	}
	c.mu.Unlock()
	c.notify()
	if ok {
		c.mu.Lock()
		if c.Store.Profile != nil {
			p := *c.Store.Profile
			c.mu.Unlock()
			_ = c.MQTT.PublishPresence(p)
		} else {
			c.mu.Unlock()
		}
		c.retryPending()
	}
}

func uuidPrefix(prefix string) string {
	id, err := NewUUID()
	if err != nil {
		return prefix + time.Now().Format("150405.000")
	}
	return prefix + id
}

func strField(m map[string]any, key string) string {
	s, _ := m[key].(string)
	return s
}

func intField(m map[string]any, key string) int64 {
	switch v := m[key].(type) {
	case float64:
		return int64(v)
	case json.Number:
		n, _ := v.Int64()
		return n
	}
	return 0
}

func (c *Core) hasMessage(conv, msgID string) bool {
	if msgID == "" {
		return false
	}
	for _, m := range c.Store.Data.Messages[conv] {
		if m.MsgID == msgID {
			return true
		}
	}
	return false
}

func (c *Core) contactByCard(card string) *Contact {
	for _, ct := range c.Store.Data.Contacts {
		if ct.CardUUID != "" && ct.CardUUID == card {
			return ct
		}
	}
	return nil
}

func (c *Core) contactByInbox(inbox string) *Contact {
	for _, ct := range c.Store.Data.Contacts {
		if ct.InboxUUID == inbox {
			return ct
		}
	}
	return nil
}

func (c *Core) updatePeople(card, inbox, name, tag string) {
	if card != "" {
		c.Store.Data.People.ByCard[card] = PeopleEntry{Name: name, Tag: tag, InboxUUID: inbox, CardUUID: card}
	}
	if inbox != "" {
		c.Store.Data.People.ByInbox[inbox] = PeopleEntry{Name: name, Tag: tag, InboxUUID: inbox, CardUUID: card}
	}
}

// handlePresence applies nickname changes announced by other clients. The
// identity (inbox/card) stays the same, so all of that sender's history is
// re-labelled by looking it up again instead of trusting old name snapshots.
func (c *Core) handlePresence(m map[string]any) bool {
	inbox, name := strField(m, "userId"), strField(m, "nickname")
	if inbox == "" || name == "" {
		return false
	}
	tag := strField(m, "tag")
	card := ""
	if e, ok := c.Store.Data.People.ByInbox[inbox]; ok {
		card = e.CardUUID
	}
	changed := false
	if ct := c.contactByInbox(inbox); ct != nil {
		card = ct.CardUUID
		if ct.Remark == "" && ct.DefaultName != name {
			ct.DefaultName = name
			changed = true
		}
		if tag != "" && ct.Tag != tag {
			ct.Tag = tag
			changed = true
		}
	}
	entry := PeopleEntry{Name: name, Tag: tag, InboxUUID: inbox, CardUUID: card}
	if c.Store.Data.People.ByInbox[inbox] != entry {
		c.Store.Data.People.ByInbox[inbox] = entry
		changed = true
	}
	if card != "" {
		if c.Store.Data.People.ByCard[card] != entry {
			c.Store.Data.People.ByCard[card] = entry
			changed = true
		}
	}
	return changed
}

// syncContactName keeps a contact's default name in step with the nickname the
// peer puts in new messages. A user-set remark always wins and is never touched.
func (c *Core) syncContactName(card, name, tag string) {
	if card == "" || name == "" {
		return
	}
	ct := c.contactByCard(card)
	if ct == nil || ct.Remark != "" {
		return
	}
	if ct.DefaultName != name {
		ct.DefaultName = name
	}
	if tag != "" && ct.Tag != tag {
		ct.Tag = tag
	}
}

// displayName follows web's resolution chain: contact remark/default name,
// then PeopleCache, then the senderName carried in the message.
func (c *Core) displayName(m Message) string {
	if ct := c.contactByCard(m.SenderCard); ct != nil {
		return ct.DisplayName()
	}
	// Older/imported records can lack a card but still carry an inbox.
	if m.SenderCard == "" && m.SenderInbox != "" {
		if ct := c.contactByInbox(m.SenderInbox); ct != nil {
			return ct.DisplayName()
		}
	}
	if m.SenderCard != "" {
		if e, ok := c.Store.Data.People.ByCard[m.SenderCard]; ok && e.Name != "" {
			name := e.Name
			if e.Tag != "" {
				name += " [#" + e.Tag + "]"
			}
			return name
		}
	}
	if m.SenderInbox != "" {
		if e, ok := c.Store.Data.People.ByInbox[m.SenderInbox]; ok && e.Name != "" {
			name := e.Name
			if e.Tag != "" {
				name += " [#" + e.Tag + "]"
			}
			return name
		}
	}
	name := m.SenderName
	if name == "" {
		name = "Unknown"
	}
	tag := m.SenderTag
	if tag == "" {
		tag = "------"
	}
	return fmt.Sprintf("%s [#%s]", name, tag)
}

func (c *Core) DisplayName(m Message) string {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.displayName(m)
}

func (c *Core) appendIncoming(conv string, m Message) {
	c.Store.Data.Messages[conv] = append(c.Store.Data.Messages[conv], m)
	if conv != c.activeConv {
		c.Store.Data.Unread[conv]++
	}
}

// HandleIncoming routes an MQTT PUBLISH using the exact web topic rules.
func (c *Core) HandleIncoming(topic string, payload []byte) {
	var m map[string]any
	if err := json.Unmarshal(payload, &m); err != nil {
		return
	}
	c.mu.Lock()
	changed := false
	defer func() {
		if changed {
			_ = c.Store.SaveData(c.Store.Data)
		}
		c.mu.Unlock()
		if changed {
			c.notify()
		}
	}()

	switch {
	case strings.HasPrefix(topic, "chat/presence/"):
		changed = c.handlePresence(m)
	case strings.HasPrefix(topic, "sys/cards/"):
		changed = c.handleCardMessage(m)
	case strings.HasPrefix(topic, "chat/public/"):
		changed = c.handlePublic(topic, m)
	case strings.HasPrefix(topic, "chat/pair/"), strings.HasPrefix(topic, "chat/private/"):
		changed = c.handleDirect(topic, m)
	case topic == "test/response":
		if strField(m, "content") == "pong" {
			c.status = "Server OK"
		}
	}
}

func (c *Core) handlePublic(topic string, m map[string]any) bool {
	msgID := strField(m, "msgId")
	card := strField(m, "senderCard")
	if c.Store.Profile != nil && card == c.Store.Profile.CardUUID {
		return false
	}
	room := strField(m, "roomId")
	if room == "" {
		room = topicRoom(topic)
	}
	conv := "public:" + room
	if c.hasMessage(conv, msgID) {
		return false
	}
	name, tag, inbox := strField(m, "senderName"), strField(m, "senderTag"), strField(m, "senderInbox")
	if card != "" && c.contactByCard(card) == nil {
		c.stranger = &Stranger{CardUUID: card, InboxUUID: inbox, Name: name, Tag: tag}
	}
	c.syncContactName(card, name, tag)
	c.updatePeople(card, inbox, name, tag)
	c.appendIncoming(conv, Message{
		MsgID: msgID, Conversation: conv, SenderCard: card,
		SenderInbox: inbox, SenderName: name, SenderTag: tag,
		RoomID: room, Type: strField(m, "type"), Content: strField(m, "content"),
		Timestamp: intField(m, "timestamp"),
	})
	return true
}

func (c *Core) handleDirect(topic string, m map[string]any) bool {
	kind := strField(m, "type")
	inbox := strField(m, "senderInbox")
	if kind == "CARD_ACK" {
		// Legacy clients sent the acknowledgement on the private topic. An
		// unknown sender there means they accepted our card request.
		if strings.HasPrefix(topic, "chat/private/") && inbox != "" && c.contactByInbox(inbox) == nil {
			c.Store.Data.Contacts = append(c.Store.Data.Contacts, &Contact{
				InboxUUID: inbox, CardUUID: strField(m, "senderCard"),
				Tag: strField(m, "senderTag"), DefaultName: strField(m, "senderName"),
				AddedAt: time.Now().UnixMilli(),
			})
			if c.stranger != nil && c.stranger.CardUUID == strField(m, "senderCard") {
				c.stranger = nil
			}
			return true
		}
		return false
	}
	if inbox == "" {
		inbox = topicRoom(topic)
	}
	if ct := c.contactByInbox(inbox); ct != nil && ct.IsBlocked {
		return false
	}
	msgID := strField(m, "msgId")
	conv := "private:" + inbox
	if c.hasMessage(conv, msgID) {
		return false
	}
	card, name, tag := strField(m, "senderCard"), strField(m, "senderName"), strField(m, "senderTag")
	c.syncContactName(card, name, tag)
	c.updatePeople(card, inbox, name, tag)
	msg := Message{
		MsgID: msgID, Conversation: conv, SenderCard: card, SenderInbox: inbox,
		SenderName: name, SenderTag: tag, Type: kind, Content: strField(m, "content"),
		Timestamp: intField(m, "timestamp"),
	}
	c.appendIncoming(conv, msg)
	if ct := c.contactByInbox(inbox); ct != nil {
		ct.LastMessage = msg.Content
		ct.LastMessageTime = msg.Timestamp
	}
	return true
}

func (c *Core) handleCardMessage(m map[string]any) bool {
	kind := strField(m, "type")
	msgID := strField(m, "msgId")
	switch kind {
	case "CARD_REQUEST":
		if strField(m, "fromPubKey") == "" {
			return false
		}
		card := strField(m, "fromCardUuid")
		if c.contactByCard(card) != nil {
			return false
		}
		if _, ok := c.Store.Data.Requests[msgID]; ok {
			return false
		}
		c.Store.Data.Requests[msgID] = &CardRequest{
			MsgID: msgID, FromName: strField(m, "fromName"), FromTag: strField(m, "fromTag"),
			FromCardUUID: card, FromInbox: strField(m, "fromInboxUuid"),
			FromPubKey: strField(m, "fromPubKey"), ReceivedAt: time.Now().UnixMilli(),
		}
		c.incoming = c.Store.Data.Requests[msgID]
		return true
	case "CARD_ACCEPT":
		req := c.Store.Data.Requests["out_"+strField(m, "fromCardUuid")]
		if req == nil {
			return false
		}
		cipher, err := DecodeSeed(strField(m, "encryptedSeed"))
		if err != nil {
			return false
		}
		seed, err := DecryptSeed(c.Store.Profile.PrivateKey, cipher)
		if err != nil || len(seed) != 32 {
			return false
		}
		pair := PairTopic(seed)
		c.MQTT.Subscribe(pair, 1)
		ct := &Contact{
			InboxUUID: strField(m, "myInboxUuid"), CardUUID: strField(m, "fromCardUuid"),
			Tag: strField(m, "fromTag"), DefaultName: strField(m, "fromName"),
			PairTopic: pair, AddedAt: time.Now().UnixMilli(),
		}
		c.Store.Data.Contacts = append(c.Store.Data.Contacts, ct)
		if c.stranger != nil && c.stranger.CardUUID == ct.CardUUID {
			c.stranger = nil
		}
		c.sendCardAck(pair)
		delete(c.Store.Data.Requests, "out_"+ct.CardUUID)
		return true
	case "CARD_REJECT":
		key := "out_" + strField(m, "fromCardUuid")
		if _, ok := c.Store.Data.Requests[key]; ok {
			delete(c.Store.Data.Requests, key)
			return true
		}
	}
	return false
}

func (c *Core) sendCardAck(pairTopic string) {
	p := c.Store.Profile
	if p == nil {
		return
	}
	payload := map[string]any{
		"msgId": uuidPrefix("ack_"), "type": "CARD_ACK",
		"senderInbox": p.InboxUUID, "senderCard": p.CardUUID,
		"senderName": p.Nickname, "senderTag": p.Tag,
		"content": "[Friend Request Accepted]", "timestamp": time.Now().UnixMilli(),
	}
	_ = c.MQTT.Publish(pairTopic, payload, 1, false)
}

func (c *Core) SendPublic(room, content string) error {
	c.mu.Lock()
	p := c.Store.Profile
	if p == nil || strings.TrimSpace(content) == "" {
		c.mu.Unlock()
		return errors.New("empty message or missing identity")
	}
	room = strings.TrimSpace(room)
	if room == "" {
		room = "default"
	}
	msgID := uuidPrefix("msg_")
	payload := map[string]any{
		"msgId": msgID, "senderCard": p.CardUUID, "senderName": p.Nickname,
		"senderTag": p.Tag, "roomId": room, "type": "text", "content": content,
		"timestamp": time.Now().UnixMilli(),
	}
	c.mu.Unlock()
	if err := c.MQTT.Publish("chat/public/"+room, payload, 0, false); err != nil {
		c.mu.Lock()
		c.Store.Data.Pending = append(c.Store.Data.Pending, &Pending{
			MsgID: uuidPrefix("pending_"), TargetView: "public", TargetRoom: room,
			Content: content, Timestamp: time.Now().UnixMilli(),
		})
		c.mu.Unlock()
		_ = c.Store.SaveData(c.Store.Data)
		c.notify()
		return nil
	}
	c.mu.Lock()
	conv := "public:" + room
	c.Store.Data.Messages[conv] = append(c.Store.Data.Messages[conv], Message{
		MsgID: msgID, Conversation: conv, SenderCard: p.CardUUID,
		SenderName: p.Nickname, SenderTag: p.Tag, RoomID: room,
		Type: "text", Content: content, Timestamp: intField(payload, "timestamp"),
	})
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
	return nil
}

func (c *Core) SendPrivate(inbox, content string) error {
	c.mu.Lock()
	p := c.Store.Profile
	if p == nil || strings.TrimSpace(content) == "" {
		c.mu.Unlock()
		return errors.New("empty message or missing identity")
	}
	msgID := uuidPrefix("msg_")
	payload := map[string]any{
		"msgId": msgID, "senderInbox": p.InboxUUID, "senderCard": p.CardUUID,
		"senderName": p.Nickname, "senderTag": p.Tag, "type": "text",
		"content": content, "timestamp": time.Now().UnixMilli(),
	}
	c.mu.Unlock()
	if err := c.MQTT.Publish("chat/private/"+inbox, payload, 1, true); err != nil {
		c.mu.Lock()
		c.Store.Data.Pending = append(c.Store.Data.Pending, &Pending{
			MsgID: uuidPrefix("pending_"), TargetView: "private", TargetChat: inbox,
			Content: content, Timestamp: time.Now().UnixMilli(),
		})
		c.mu.Unlock()
		_ = c.Store.SaveData(c.Store.Data)
		c.notify()
		return err
	}
	c.mu.Lock()
	conv := "private:" + inbox
	c.Store.Data.Messages[conv] = append(c.Store.Data.Messages[conv], Message{
		MsgID: msgID, Conversation: conv, SenderInbox: p.InboxUUID, SenderCard: p.CardUUID,
		SenderName: p.Nickname, SenderTag: p.Tag, Type: "text", Content: content,
		Timestamp: intField(payload, "timestamp"),
	})
	if ct := c.contactByInbox(inbox); ct != nil {
		ct.LastMessage = content
		ct.LastMessageTime = intField(payload, "timestamp")
	}
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
	return nil
}

func (c *Core) retryPending() {
	c.mu.Lock()
	pending := append([]*Pending{}, c.Store.Data.Pending...)
	profile := *c.Store.Profile
	c.mu.Unlock()
	for _, item := range pending {
		payload := map[string]any{
			"msgId": uuidPrefix("msg_"), "senderInbox": profile.InboxUUID,
			"senderCard": profile.CardUUID, "senderName": profile.Nickname,
			"senderTag": profile.Tag, "type": "text", "content": item.Content,
			"timestamp": time.Now().UnixMilli(),
		}
		if item.TargetView == "public" {
			if err := c.MQTT.Publish("chat/public/"+item.TargetRoom, payload, 0, false); err == nil {
				c.removePending(item.MsgID)
			}
		} else if err := c.MQTT.Publish("chat/private/"+item.TargetChat, payload, 1, true); err == nil {
			c.removePending(item.MsgID)
		}
	}
}

func (c *Core) removePending(id string) {
	c.mu.Lock()
	out := c.Store.Data.Pending[:0]
	for _, p := range c.Store.Data.Pending {
		if p.MsgID != id {
			out = append(out, p)
		}
	}
	c.Store.Data.Pending = out
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) CreateRoom(name string) error {
	name = strings.ToLower(strings.TrimSpace(name))
	name = invalidRoomChars.ReplaceAllString(name, "")
	if name == "" || len(name) > 40 {
		return errors.New("invalid room name")
	}
	c.mu.Lock()
	for _, r := range c.Store.Data.Rooms {
		if r == name {
			c.mu.Unlock()
			return errors.New("room already exists")
		}
	}
	c.Store.Data.Rooms = append(c.Store.Data.Rooms, name)
	c.mu.Unlock()
	c.MQTT.Subscribe("chat/public/"+name, 0)
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
	return nil
}

func (c *Core) LeaveRoom(name string) {
	if name == "default" {
		return
	}
	c.mu.Lock()
	out := c.Store.Data.Rooms[:0]
	for _, r := range c.Store.Data.Rooms {
		if r != name {
			out = append(out, r)
		}
	}
	c.Store.Data.Rooms = out
	delete(c.Store.Data.Messages, "public:"+name)
	delete(c.Store.Data.Unread, "public:"+name)
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) SetNickname(nickname string) error {
	if err := ValidateNickname(nickname); err != nil {
		return err
	}
	c.mu.Lock()
	c.Store.Profile.Nickname = strings.TrimSpace(nickname)
	p := *c.Store.Profile
	// Historical messages are snapshots; refresh our own copies so the local
	// view also follows the current nickname immediately.
	for conv, msgs := range c.Store.Data.Messages {
		for i := range msgs {
			if msgs[i].SenderCard == p.CardUUID ||
				(p.InboxUUID != "" && msgs[i].SenderInbox == p.InboxUUID) {
				msgs[i].SenderName = p.Nickname
				msgs[i].SenderTag = p.Tag
			}
		}
		c.Store.Data.Messages[conv] = msgs
	}
	c.mu.Unlock()
	if err := c.Store.SaveProfile(&p); err != nil {
		return err
	}
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
	// Presence carries the new nickname so peers can re-label history by ID.
	_ = c.MQTT.PublishPresence(p)
	return nil
}

func (c *Core) SendCardRequest(cardUUID string) error {
	cardUUID = strings.TrimSpace(cardUUID)
	if !strings.HasPrefix(cardUUID, "card_") {
		return errors.New("card UUID must start with card_")
	}
	c.mu.Lock()
	p := c.Store.Profile
	if p == nil {
		c.mu.Unlock()
		return errors.New("no identity")
	}
	if c.contactByCard(cardUUID) != nil {
		c.mu.Unlock()
		return errors.New("already a contact")
	}
	msgID := uuidPrefix("req_")
	payload := map[string]any{
		"type": "CARD_REQUEST", "msgId": msgID, "fromName": p.Nickname,
		"fromTag": p.Tag, "fromCardUuid": p.CardUUID,
		"fromInboxUuid": p.InboxUUID, "fromPubKey": p.PublicKey,
		"timestamp": time.Now().UnixMilli(),
	}
	c.Store.Data.Requests["out_"+cardUUID] = &CardRequest{
		MsgID: msgID, TargetCard: cardUUID, Outgoing: true, SentAt: time.Now().UnixMilli(),
	}
	c.mu.Unlock()
	if err := c.MQTT.Publish("sys/cards/"+cardUUID, payload, 1, false); err != nil {
		return err
	}
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
	return nil
}

func (c *Core) AcceptRequest(msgID string) error {
	c.mu.Lock()
	req := c.Store.Data.Requests[msgID]
	if req == nil || c.Store.Profile == nil {
		c.mu.Unlock()
		return errors.New("request not found")
	}
	seed, err := RandomBytes(32)
	if err != nil {
		c.mu.Unlock()
		return err
	}
	cipher, err := EncryptSeed(req.FromPubKey, seed)
	if err != nil {
		c.mu.Unlock()
		return err
	}
	p := *c.Store.Profile
	pair := PairTopic(seed)
	payload := map[string]any{
		"type": "CARD_ACCEPT", "msgId": uuidPrefix("acc_"),
		"fromName": p.Nickname, "fromTag": p.Tag, "fromCardUuid": p.CardUUID,
		"myInboxUuid": p.InboxUUID, "encryptedSeed": EncodeSeed(cipher),
		"timestamp": time.Now().UnixMilli(),
	}
	ct := &Contact{
		InboxUUID: req.FromInbox, CardUUID: req.FromCardUUID, Tag: req.FromTag,
		DefaultName: req.FromName, PairTopic: pair, PublicKey: req.FromPubKey,
		AddedAt: time.Now().UnixMilli(),
	}
	c.Store.Data.Contacts = append(c.Store.Data.Contacts, ct)
	if c.stranger != nil && c.stranger.CardUUID == ct.CardUUID {
		c.stranger = nil
	}
	delete(c.Store.Data.Requests, msgID)
	if c.incoming != nil && c.incoming.MsgID == msgID {
		c.incoming = nil
	}
	c.mu.Unlock()
	c.MQTT.Subscribe(pair, 1)
	_ = c.MQTT.Publish("sys/cards/"+req.FromCardUUID, payload, 1, false)
	c.mu.Lock()
	c.sendCardAck(pair)
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
	return nil
}

func (c *Core) RejectRequest(msgID string) {
	c.mu.Lock()
	req := c.Store.Data.Requests[msgID]
	if req == nil {
		c.mu.Unlock()
		return
	}
	p := c.Store.Profile
	payload := map[string]any{
		"type": "CARD_REJECT", "msgId": uuidPrefix("rej_"),
		"fromName": p.Nickname, "fromTag": p.Tag, "fromCardUuid": p.CardUUID,
		"timestamp": time.Now().UnixMilli(),
	}
	card := req.FromCardUUID
	delete(c.Store.Data.Requests, msgID)
	if c.incoming != nil && c.incoming.MsgID == msgID {
		c.incoming = nil
	}
	c.mu.Unlock()
	_ = c.MQTT.Publish("sys/cards/"+card, payload, 1, false)
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

// CancelOutgoing removes a friend request this client sent.
func (c *Core) CancelOutgoing(card string) {
	c.mu.Lock()
	key := "out_" + card
	if req, ok := c.Store.Data.Requests[key]; ok {
		card = req.TargetCard
	}
	delete(c.Store.Data.Requests, key)
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) DismissIncoming() {
	c.mu.Lock()
	c.incoming = nil
	c.mu.Unlock()
	c.notify()
}

func (c *Core) DismissStranger() {
	c.mu.Lock()
	c.stranger = nil
	c.mu.Unlock()
	c.notify()
}

// InboxForCard resolves a public sender's card to a known contact's inbox.
func (c *Core) InboxForCard(card string) string {
	c.mu.Lock()
	defer c.mu.Unlock()
	if ct := c.contactByCard(card); ct != nil {
		return ct.InboxUUID
	}
	return ""
}

func (c *Core) ExportContacts() ([]byte, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	return json.MarshalIndent(map[string]any{
		"version": "1.0", "contacts": c.Store.Data.Contacts,
	}, "", "  ")
}

func (c *Core) ImportContacts(b []byte) error {
	var in struct {
		Contacts []*Contact `json:"contacts"`
	}
	if err := json.Unmarshal(b, &in); err != nil {
		return err
	}
	c.mu.Lock()
	saved := false
	defer func() {
		c.mu.Unlock()
		if saved {
			c.notify()
		}
	}()
	seen := map[string]bool{}
	for _, ct := range c.Store.Data.Contacts {
		seen[ct.InboxUUID] = true
	}
	for _, ct := range in.Contacts {
		if ct.InboxUUID == "" || seen[ct.InboxUUID] {
			continue
		}
		c.Store.Data.Contacts = append(c.Store.Data.Contacts, ct)
		seen[ct.InboxUUID] = true
	}
	if err := c.Store.SaveData(c.Store.Data); err != nil {
		return err
	}
	saved = true
	return nil
}

func (c *Core) SetRemark(inbox, remark string) {
	if len([]rune(remark)) > 30 {
		remark = string([]rune(remark)[:30])
	}
	c.mu.Lock()
	if ct := c.contactByInbox(inbox); ct != nil {
		ct.Remark = remark
	}
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) ToggleBlock(inbox string) {
	c.mu.Lock()
	if ct := c.contactByInbox(inbox); ct != nil {
		ct.IsBlocked = !ct.IsBlocked
	}
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) DeleteContact(inbox string) {
	c.mu.Lock()
	out := c.Store.Data.Contacts[:0]
	for _, ct := range c.Store.Data.Contacts {
		if ct.InboxUUID != inbox {
			out = append(out, ct)
		}
	}
	c.Store.Data.Contacts = out
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) BulkBlock(inboxes []string, blocked bool) {
	c.mu.Lock()
	for _, inbox := range inboxes {
		if ct := c.contactByInbox(inbox); ct != nil {
			ct.IsBlocked = blocked
		}
	}
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) BulkDelete(inboxes []string) {
	c.mu.Lock()
	out := c.Store.Data.Contacts[:0]
	for _, ct := range c.Store.Data.Contacts {
		keep := true
		for _, inbox := range inboxes {
			if ct.InboxUUID == inbox {
				keep = false
				break
			}
		}
		if keep {
			out = append(out, ct)
		}
	}
	c.Store.Data.Contacts = out
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

func (c *Core) AddServer(name, url string) error {
	name = strings.TrimSpace(name)
	url = strings.TrimSpace(url)
	if name == "" || len([]rune(name)) > 20 {
		return errors.New("server name must be 1-20 characters")
	}
	if !strings.HasPrefix(url, "ws://") && !strings.HasPrefix(url, "wss://") {
		return errors.New("server URL must start with ws:// or wss://")
	}
	c.mu.Lock()
	id, _ := NewUUID()
	c.Store.Data.Servers = append(c.Store.Data.Servers, &Server{
		ID: "srv_" + id[:8], Name: name, URL: url,
	})
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
	return nil
}

func (c *Core) RemoveServer(id string) error {
	c.mu.Lock()
	defer c.mu.Unlock()
	if len(c.Store.Data.Servers) <= 1 {
		return errors.New("at least one server is required")
	}
	out := c.Store.Data.Servers[:0]
	for _, s := range c.Store.Data.Servers {
		if s.ID != id {
			out = append(out, s)
		}
	}
	c.Store.Data.Servers = out
	if len(out) > 0 && !out[0].Active {
		out[0].Active = true
	}
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
	return nil
}

func (c *Core) UseServer(id string) error {
	c.mu.Lock()
	for _, s := range c.Store.Data.Servers {
		s.Active = s.ID == id
	}
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
	return c.Start()
}

func (c *Core) TestServer() error {
	c.mu.Lock()
	p := c.Store.Profile
	c.mu.Unlock()
	if p == nil {
		return errors.New("no identity")
	}
	return c.MQTT.Publish("test/ping", map[string]any{
		"msgId": uuidPrefix("test_"), "type": "test", "content": "ping",
		"timestamp": time.Now().UnixMilli(),
	}, 1, false)
}

func (c *Core) ClearConversation(conv string) {
	c.mu.Lock()
	delete(c.Store.Data.Messages, conv)
	c.Store.Data.Unread[conv] = 0
	c.mu.Unlock()
	_ = c.Store.SaveData(c.Store.Data)
	c.notify()
}

// ExportAll produces the same backup shape as web app.js exportAllData.
func (c *Core) ExportAll() ([]byte, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	type exportedConv struct {
		Type     string    `json:"type"`
		ID       string    `json:"id"`
		Name     string    `json:"name"`
		Messages []Message `json:"messages"`
	}
	out := map[string]any{
		"version": "1.0", "exportDate": time.Now().UTC().Format(time.RFC3339),
		"identity": c.Store.Profile, "contacts": c.Store.Data.Contacts,
		"rooms": c.Store.Data.Rooms, "servers": c.Store.Data.Servers,
		"unread": c.Store.Data.Unread, "peopleCache": c.Store.Data.People,
	}
	convs := []exportedConv{}
	keys := make([]string, 0, len(c.Store.Data.Messages))
	for k := range c.Store.Data.Messages {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	for _, k := range keys {
		msgs := c.Store.Data.Messages[k]
		if len(msgs) > 1000 {
			msgs = msgs[len(msgs)-1000:]
		}
		parts := strings.SplitN(k, ":", 2)
		typ, id := "public", k
		if len(parts) == 2 {
			typ, id = parts[0], parts[1]
		}
		convs = append(convs, exportedConv{Type: typ, ID: id, Name: k, Messages: msgs})
	}
	out["conversations"] = convs
	return json.MarshalIndent(out, "", "  ")
}

func (c *Core) ImportAll(b []byte) error {
	var in struct {
		Identity      *Profile       `json:"identity"`
		Contacts      []*Contact     `json:"contacts"`
		Rooms         []string       `json:"rooms"`
		Servers       []*Server      `json:"servers"`
		Unread        map[string]int `json:"unread"`
		PeopleCache   PeopleCache    `json:"peopleCache"`
		Conversations []struct {
			Type     string    `json:"type"`
			ID       string    `json:"id"`
			Messages []Message `json:"messages"`
		} `json:"conversations"`
	}
	if err := json.Unmarshal(b, &in); err != nil {
		return err
	}
	c.mu.Lock()
	saved := false
	defer func() {
		c.mu.Unlock()
		if saved {
			c.notify()
		}
	}()
	if in.Identity != nil {
		if err := in.Identity.Normalize(); err != nil {
			return err
		}
		if err := c.Store.SaveProfile(in.Identity); err != nil {
			return err
		}
	}
	d := newData()
	if len(in.Contacts) > 0 {
		d.Contacts = in.Contacts
	}
	if len(in.Rooms) > 0 {
		d.Rooms = in.Rooms
	}
	if len(in.Servers) > 0 {
		d.Servers = in.Servers
	}
	if in.Unread != nil {
		d.Unread = in.Unread
	}
	if in.PeopleCache.ByCard != nil {
		d.People = in.PeopleCache
	}
	for _, conv := range in.Conversations {
		key := conv.Type + ":" + conv.ID
		for _, m := range conv.Messages {
			m.MsgID = uuidPrefix("hist_")
			m.Conversation = key
			d.Messages[key] = append(d.Messages[key], m)
		}
	}
	d = normalizeData(d)
	if err := c.Store.SaveData(d); err != nil {
		return err
	}
	saved = true
	return nil
}

func (c *Core) ExportIdentity() ([]byte, error) {
	c.mu.Lock()
	defer c.mu.Unlock()
	if c.Store.Profile == nil {
		return nil, errors.New("no identity")
	}
	return json.MarshalIndent(c.Store.Profile, "", "  ")
}

func (c *Core) ImportIdentity(b []byte) error {
	var p Profile
	if err := json.Unmarshal(b, &p); err != nil {
		return err
	}
	if err := p.Normalize(); err != nil {
		return err
	}
	c.mu.Lock()
	if err := c.Store.SaveProfile(&p); err != nil {
		c.mu.Unlock()
		return err
	}
	c.mu.Unlock()
	c.notify()
	// The new identity has a different client ID and database, so reconnect.
	c.MQTT.Stop()
	go func() { _ = c.Start() }()
	return nil
}
