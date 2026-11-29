package main

import (
	"image"
	"image/png"
	"os"
	"testing"

	"github.com/egoist/mygo/ui"
	"github.com/idealisan/Popo/desktop/internal/core"
)

// TestRenderUI writes offscreen renders of the main views into TMP/ so the
// layout can be inspected without depending on the visible desktop session.
func TestRenderUI(t *testing.T) {
	dir := "TMP/render"
	if err := os.MkdirAll(dir, 0o700); err != nil {
		t.Fatal(err)
	}
	c, err := core.Load(dir)
	if err != nil {
		t.Fatal(err)
	}
	if !c.HasIdentity() {
		if err := c.CreateIdentity("Alice"); err != nil {
			t.Fatal(err)
		}
	}
	c.SetOnChange(func() {})

	c.Store.Data.Messages["public:default"] = []core.Message{
		{MsgID: "1", Conversation: "public:default", SenderCard: "card_bob", SenderName: "Bob", SenderTag: "FDEFFB", Type: "text", Content: "hi", Timestamp: 1764400000000},
		{MsgID: "2", Conversation: "public:default", SenderCard: c.Store.Profile.CardUUID, SenderName: "Alice", SenderTag: c.Store.Profile.Tag, Type: "text", Content: "hello there", Timestamp: 1764400060000},
	}
	c.Store.Data.Contacts = []*core.Contact{{
		InboxUUID: "inbox_bob", CardUUID: "card_bob", Tag: "FDEFFB",
		DefaultName: "Bob", PairTopic: "chat/pair/abc", AddedAt: 1,
		LastMessage: "hi", LastMessageTime: 1764400000000,
	}}

	app := &Desktop{
		Core: c, screen: "public", room: "default", drafts: map[string]string{},
		selectedContacts: map[string]bool{},
		nicknameDraft:    "Alice", lang: "en", langChoice: "English",
	}
	tt := ui.NewTester(app.view, 1100, 760)
	writeRender(t, tt.Image(), "TMP/render-chat.png")
	tt.SetSize(640, 480)
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-chat-small.png")
	tt.SetSize(1100, 760)
	tt.Frame()

	app.screen = "private"
	app.contact = "inbox_bob"
	app.navSelection = "contact:inbox_bob"
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-chat-contact-selected.png")
	app.screen = "public"
	app.room = "default"
	app.navSelection = "room:default"
	tt.Frame()

	app.screen = "contacts"
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-contacts.png")
	app.selectionMode = true
	app.selectedContacts["inbox_bob"] = true
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-contacts-select.png")
	app.selectionMode = false
	app.selectedContacts = map[string]bool{}

	app.screen = "settings"
	for tab, name := range []string{"general", "identity", "servers", "backup"} {
		app.settingsTab = tab
		tt.Frame()
		writeRender(t, tt.Image(), "TMP/render-settings-"+name+".png")
	}

	app.showSetup = true
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-setup.png")
	app.showSetup = false

	app.screen = "public"
	app.showRoom = true
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-dialog-room.png")
	app.showRoom = false

	app.showContact = true
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-dialog-contact.png")
	app.showContact = false

	app.showServer = true
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-dialog-server.png")
	app.showServer = false

	app.showImport = true
	app.importKind = "all"
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-dialog-import.png")
	app.showImport = false

	app.remarkInbox = "inbox_bob"
	app.remarkDraft = "Bob"
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-dialog-remark.png")
	app.remarkInbox = ""
}

func writeRender(t *testing.T, img image.Image, path string) {
	t.Helper()
	f, err := os.Create(path)
	if err != nil {
		t.Fatal(err)
	}
	defer f.Close()
	if err := png.Encode(f, img); err != nil {
		t.Fatal(err)
	}
	t.Logf("rendered %s", path)
}
