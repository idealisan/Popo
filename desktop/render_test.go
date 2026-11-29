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
		{MsgID: "1", Conversation: "public:default", SenderName: "Bob", SenderTag: "FDEFFB", Type: "text", Content: "hi", Timestamp: 1764400000000},
		{MsgID: "2", Conversation: "public:default", SenderName: "Alice", SenderTag: "017B3A", Type: "text", Content: "hello there", Timestamp: 1764400060000},
	}

	app := &Desktop{
		Core: c, screen: "public", room: "default",
		nicknameDraft: "Alice", lang: "en", langChoice: "English",
	}
	tt := ui.NewTester(app.view, 1100, 760)
	writeRender(t, tt.Image(), "TMP/render-chat.png")

	app.screen = "settings"
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-settings.png")

	app.screen = "contacts"
	tt.Frame()
	writeRender(t, tt.Image(), "TMP/render-contacts.png")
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
