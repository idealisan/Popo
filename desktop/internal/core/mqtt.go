package core

import (
	"context"
	"encoding/json"
	"net/url"
	"strings"
	"time"

	"github.com/eclipse/paho.golang/autopaho"
	"github.com/eclipse/paho.golang/paho"
)

const (
	sessionExpiry = 2592000 // 30 days, same as web MQTT_CONFIG
	messageExpiry = 604800  // 7 days, same as web MQTT_CONFIG
)

// MQTT owns the MQTT 5 over WebSocket connection. It is pure Go: autopaho
// uses gorilla/websocket and Go's TLS stack, never cgo.
type MQTT struct {
	core   *Core
	cm     *autopaho.ConnectionManager
	ctx    context.Context
	cancel context.CancelFunc
}

func newMQTT(c *Core) *MQTT {
	return &MQTT{core: c}
}

func (m *MQTT) Start(serverURL, clientID, inbox string) error {
	if err := m.Stop(); err != nil && m.ctx != nil {
		// Best effort restart; report only real failures below.
	}
	u, err := url.Parse(serverURL)
	if err != nil {
		return err
	}
	if u.Scheme != "ws" && u.Scheme != "wss" {
		return errUnsupportedURL
	}
	ctx, cancel := context.WithCancel(context.Background())
	m.ctx, m.cancel = ctx, cancel

	willPayload, _ := json.Marshal(map[string]any{
		"status": "offline", "timestamp": time.Now().UnixMilli(),
	})
	cfg := autopaho.ClientConfig{
		ServerUrls:                    []*url.URL{u},
		KeepAlive:                     30,
		CleanStartOnInitialConnection: false,
		SessionExpiryInterval:         sessionExpiry,
		ConnectTimeout:                5 * time.Second,
		ReconnectBackoff:              autopaho.NewConstantBackoff(3 * time.Second),
		WillMessage: &paho.WillMessage{
			Topic:   "chat/presence/" + inbox,
			Payload: willPayload,
			QoS:     0,
			Retain:  false,
		},
		OnConnectionUp: func(cm *autopaho.ConnectionManager, _ *paho.Connack) {
			m.cm = cm
			m.subscribeAll(cm)
			m.core.onConnected(true, "")
		},
		OnConnectError: func(err error) {
			m.core.onConnected(false, err.Error())
		},
		ClientConfig: paho.ClientConfig{
			ClientID: clientID,
			OnPublishReceived: []func(paho.PublishReceived) (bool, error){
				func(pr paho.PublishReceived) (bool, error) {
					m.core.HandleIncoming(pr.Packet.Topic, pr.Packet.Payload)
					return true, nil
				},
			},
			OnServerDisconnect: func(d *paho.Disconnect) {
				m.core.onConnected(false, "server disconnected")
			},
		},
	}
	cm, err := autopaho.NewConnection(ctx, cfg)
	if err != nil {
		cancel()
		m.ctx, m.cancel = nil, nil
		return err
	}
	// Keep a reference before the connection comes up so subscriptions and
	// publishes can be made from OnConnectionUp and from the UI.
	m.cm = cm
	go func() {
		_ = cm.AwaitConnection(ctx)
	}()
	return nil
}

func (m *MQTT) Stop() error {
	if m.cancel != nil {
		m.cancel()
		m.cancel = nil
	}
	m.cm = nil
	return nil
}

func (m *MQTT) subscribeAll(cm *autopaho.ConnectionManager) {
	p := m.core.snapshot()
	subs := []paho.SubscribeOptions{
		{Topic: "chat/private/" + p.Profile.InboxUUID, QoS: 1},
		{Topic: "sys/cards/" + p.Profile.CardUUID, QoS: 1},
		{Topic: "chat/public/default", QoS: 0},
		{Topic: "test/response", QoS: 0},
		// Desktop subscribes to presence so nickname changes propagate to
		// history without waiting for a new chat message.
		{Topic: "chat/presence/+", QoS: 0},
	}
	for _, room := range p.Rooms {
		if room == "default" {
			continue
		}
		subs = append(subs, paho.SubscribeOptions{Topic: "chat/public/" + room, QoS: 0})
	}
	for _, c := range p.Contacts {
		if c.PairTopic != "" {
			subs = append(subs, paho.SubscribeOptions{Topic: c.PairTopic, QoS: 1})
		}
	}
	if _, err := cm.Subscribe(context.Background(), &paho.Subscribe{Subscriptions: subs}); err != nil {
		m.core.onConnected(false, "subscribe failed: "+err.Error())
	}
}

func (m *MQTT) Subscribe(topic string, qos byte) {
	if m.cm == nil {
		return
	}
	_, _ = m.cm.Subscribe(context.Background(), &paho.Subscribe{
		Subscriptions: []paho.SubscribeOptions{{Topic: topic, QoS: qos}},
	})
}

func (m *MQTT) Publish(topic string, payload any, qos byte, withExpiry bool) error {
	if m.cm == nil {
		return errNotConnected
	}
	b, err := json.Marshal(payload)
	if err != nil {
		return err
	}
	pub := &paho.Publish{Topic: topic, Payload: b, QoS: qos, Retain: false}
	if withExpiry {
		exp := uint32(messageExpiry)
		pub.Properties = &paho.PublishProperties{MessageExpiry: &exp}
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	_, err = m.cm.Publish(ctx, pub)
	return err
}

// PublishPresence announces online status. Like the web client, the app only
// publishes presence; it does not subscribe to chat/presence/+.
func (m *MQTT) PublishPresence(p Profile) error {
	if m.cm == nil {
		return errNotConnected
	}
	payload, err := json.Marshal(map[string]any{
		"userId": p.InboxUUID, "nickname": p.Nickname, "tag": p.Tag,
		"status": "online", "timestamp": time.Now().UnixMilli(),
	})
	if err != nil {
		return err
	}
	return m.PublishRaw("chat/presence/"+p.InboxUUID, payload, 0)
}

func (m *MQTT) PublishRaw(topic string, payload []byte, qos byte) error {
	if m.cm == nil {
		return errNotConnected
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	_, err := m.cm.Publish(ctx, &paho.Publish{Topic: topic, Payload: payload, QoS: qos})
	return err
}

func topicRoom(topic string) string {
	parts := strings.Split(topic, "/")
	return parts[len(parts)-1]
}
