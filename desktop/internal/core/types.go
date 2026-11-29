package core

// Profile mirrors web/src/js/identity.js popo_profile. It is shared verbatim
// with the web and Android clients so identities stay portable.
type Profile struct {
	Version    string `json:"version"`
	Nickname   string `json:"nickname"`
	Tag        string `json:"tag"`
	InboxUUID  string `json:"inboxUuid"`
	CardUUID   string `json:"cardUuid"`
	ClientID   string `json:"clientId"`
	PublicKey  string `json:"publicKey"`
	PrivateKey string `json:"privateKey"`
	CreatedAt  int64  `json:"createdAt"`
}

// Contact mirrors web contacts.js.
type Contact struct {
	InboxUUID       string `json:"inboxUuid"`
	CardUUID        string `json:"cardUuid"`
	Tag             string `json:"tag"`
	DefaultName     string `json:"defaultName"`
	Remark          string `json:"remark"`
	PairTopic       string `json:"pairTopic"`
	PublicKey       string `json:"publicKey"`
	AddedAt         int64  `json:"addedAt"`
	IsBlocked       bool   `json:"isBlocked"`
	LastMessage     string `json:"lastMessage"`
	LastMessageTime int64  `json:"lastMessageTime"`
}

// BaseName is the remark or default name without the fingerprint tag.
func (c *Contact) BaseName() string {
	name := c.Remark
	if name == "" {
		name = c.DefaultName
	}
	if name == "" {
		return "Unknown"
	}
	return name
}

func (c *Contact) DisplayName() string {
	name := c.Remark
	if name == "" {
		name = c.DefaultName
	}
	if name == "" {
		name = "Unknown"
	}
	if c.Tag != "" {
		name += " [#" + c.Tag + "]"
	}
	return name
}

// Server mirrors web mqtt-manager.js DEFAULT_SERVERS entries.
type Server struct {
	ID     string `json:"id"`
	Name   string `json:"name"`
	URL    string `json:"url"`
	Active bool   `json:"active"`
}

// Message mirrors the IndexedDB messages store of web chat-store.js.
type Message struct {
	MsgID        string `json:"msgId"`
	Conversation string `json:"conversation"`
	SenderCard   string `json:"senderCard"`
	SenderInbox  string `json:"senderInbox"`
	SenderName   string `json:"senderName"`
	SenderTag    string `json:"senderTag"`
	RoomID       string `json:"roomId,omitempty"`
	Type         string `json:"type"`
	Content      string `json:"content"`
	Timestamp    int64  `json:"timestamp"`
}

// Pending is an offline queue item.
type Pending struct {
	MsgID      string `json:"msgId"`
	Type       string `json:"type"`
	TargetView string `json:"targetView"`
	TargetRoom string `json:"targetRoom"`
	TargetChat string `json:"targetChat"`
	PairTopic  string `json:"pairTopic"`
	Content    string `json:"content"`
	Timestamp  int64  `json:"timestamp"`
}

// CardRequest is the local record of a pending friend request.
type CardRequest struct {
	MsgID        string `json:"msgId"`
	FromName     string `json:"fromName"`
	FromTag      string `json:"fromTag"`
	FromCardUUID string `json:"fromCardUuid"`
	FromInbox    string `json:"fromInboxUuid"`
	FromPubKey   string `json:"fromPubKey"`
	TargetCard   string `json:"targetCardUuid"`
	SentAt       int64  `json:"sentAt"`
	ReceivedAt   int64  `json:"receivedAt"`
	Outgoing     bool   `json:"outgoing"`
}

type PeopleEntry struct {
	Name      string `json:"name"`
	Tag       string `json:"tag"`
	InboxUUID string `json:"inboxUuid"`
	CardUUID  string `json:"cardUuid"`
}

// Stranger is a public-chat sender who is not in the contact list yet.
type Stranger struct {
	CardUUID  string `json:"cardUuid"`
	InboxUUID string `json:"inboxUuid"`
	Name      string `json:"name"`
	Tag       string `json:"tag"`
}

type PeopleCache struct {
	ByCard  map[string]PeopleEntry `json:"byCard"`
	ByInbox map[string]PeopleEntry `json:"byInbox"`
}

// Data is everything except the identity, persisted as data.json.
type Data struct {
	Language string                  `json:"language"`
	Contacts []*Contact              `json:"contacts"`
	Rooms    []string                `json:"rooms"`
	Unread   map[string]int          `json:"unread"`
	Servers  []*Server               `json:"servers"`
	Messages map[string][]Message    `json:"messages"`
	Pending  []*Pending              `json:"pendingMessages"`
	Requests map[string]*CardRequest `json:"requests"`
	People   PeopleCache             `json:"peopleCache"`
}

func newData() Data {
	return Data{
		Language: "en",
		Contacts: []*Contact{},
		Rooms:    []string{"default"},
		Unread:   map[string]int{},
		Servers: []*Server{{
			ID: "emqx", Name: "EMQX Public",
			URL: "wss://broker.emqx.io:8084/mqtt", Active: true,
		}},
		Messages: map[string][]Message{},
		Pending:  []*Pending{},
		Requests: map[string]*CardRequest{},
		People: PeopleCache{
			ByCard:  map[string]PeopleEntry{},
			ByInbox: map[string]PeopleEntry{},
		},
	}
}
