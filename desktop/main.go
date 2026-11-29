// Command popo-desktop is a pure Go, CGO-free desktop client for Popo.
//
// It speaks the same MQTT topics and payloads as web/src/ and keeps the same
// identity format, so identities and conversations stay portable. The GUI is
// built with mygo's native UI toolkit (no webview, no JavaScript).
package main

import (
	"log"
	"os"
	"sync"

	"github.com/egoist/mygo"
	"github.com/egoist/mygo/ui"
	"github.com/idealisan/Popo/desktop/internal/core"
)

type Desktop struct {
	Core *core.Core

	winMu  sync.Mutex
	win    *mygo.Window
	inView bool

	// Navigation and conversation selection.
	screen  string
	room    string
	contact string

	// Setup form.
	showSetup  bool
	setupName  string
	setupError string

	// Composer and dialogs.
	draft          string
	newRoom        string
	showRoom       bool
	newCard        string
	showContact    bool
	search         string
	remarkInbox    string
	remarkDraft    string
	nicknameDraft  string
	serverName     string
	serverURL      string
	showServer     bool
	importPath     string
	statusMsg      string
	lastErr        string
	requestOpen    bool
	shownRequestID string

	lang             string
	langChoice       string
	settingsSection  string
	settingsTab      int
	searchOpen       bool
	messageQuery     string
	contactsPath     string
	drafts           map[string]string
	draftConv        string
	selectionMode    bool
	selectedContacts map[string]bool
	showImport       bool
	importKind       string
	navSelection     string
	messageList      ui.ListState
	contactList      ui.ListState
}

func main() {
	dir, err := core.DefaultDataDir()
	if err != nil {
		log.Fatal(err)
	}
	c, err := core.Load(dir)
	if err != nil {
		log.Fatal(err)
	}
	// POPO_NICKNAME is a convenience for local test instances: it creates an
	// identity automatically on first launch instead of showing the setup form.
	if !c.HasIdentity() {
		if name := os.Getenv("POPO_NICKNAME"); name != "" {
			if err := c.CreateIdentity(name); err != nil {
				log.Printf("auto identity: %v", err)
			}
		}
	}
	app := &Desktop{
		Core: c, screen: "public", room: "default", drafts: map[string]string{},
		selectedContacts: map[string]bool{},
		showSetup:        !c.HasIdentity(), setupName: "User" + randomSuffix(),
	}
	if !app.showSetup {
		s := c.Snapshot()
		app.nicknameDraft = s.Profile.Nickname
		app.lang = s.Language
		app.langChoice = languageName(s.Language)
	}
	c.SetOnChange(func() {
		app.winMu.Lock()
		win := app.win
		app.winMu.Unlock()
		if win == nil || app.inView {
			return
		}
		win.Update(func() {})
	})
	if !app.showSetup {
		go func() {
			if err := c.Start(); err != nil {
				app.setError(err.Error())
			}
		}()
	}

	mygo.App.WhenReady(func() {
		app.winMu.Lock()
		app.win = mygo.NewWindow(mygo.WindowOptions{
			Title:     "Popo",
			Width:     1100,
			Height:    760,
			MinWidth:  620,
			MinHeight: 420,
			StateKey:  "popo-desktop-main",
			Content:   ui.View(app.view),
		})
		app.winMu.Unlock()
	})
	if err := mygo.App.Run(); err != nil {
		log.Fatal(err)
	}
}

func (a *Desktop) setError(err string) {
	a.lastErr = err
	if a.win != nil && !a.inView {
		a.win.Update(func() {})
	}
}

func (a *Desktop) notice(c *ui.Context, msg string) {
	if msg != "" {
		c.Toast(msg)
	}
}

func randomSuffix() string {
	id, err := core.NewUUID()
	if err != nil {
		return "1234"
	}
	return id[:4]
}
