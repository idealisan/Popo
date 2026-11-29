package main

import (
	"fmt"
	"strings"
	"time"

	"github.com/egoist/mygo/ui"
	"github.com/idealisan/Popo/desktop/internal/core"
)

func (a *Desktop) view(c *ui.Context) {
	a.inView = true
	defer func() { a.inView = false }()

	s := a.Core.Snapshot()
	a.lang = s.Language
	ui.Row(c).Fill().AlignItems(ui.Stretch).Children(func() {
		a.sidebar(c, s)
		ui.Column(c).Grow(1).Padding(18, 14).Children(func() {
			if a.showSetup {
				a.setupView(c, s)
				return
			}
			switch a.screen {
			case "contacts":
				a.contactsView(c, s)
			case "settings":
				a.settingsView(c, s)
			default:
				a.chatView(c, s)
			}
		})
	})
	a.dialogs(c, s)
}

// sidebar uses one consistent row style for rooms and contacts. Unread counts
// and the active marker are part of the button label instead of separate
// badges, which keeps the column readable.
func (a *Desktop) sidebar(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Width(240).Padding(14, 12).Gap(6).Children(func() {
		ui.Text(c, a.t("app.title")).FontSize(22).Bold()
		status := a.t("status.offline")
		if s.Connected {
			status = a.t("status.online")
		} else if strings.Contains(s.Status, "Connecting") {
			status = a.t("status.connecting")
		}
		ui.Textf(c, "● %s", status).FontSize(11)
		ui.Divider(c)

		ui.Text(c, a.t("label.nickname")).FontSize(10)
		ui.Row(c).Gap(4).Children(func() {
			ui.TextInput(c, &a.nicknameDraft).Grow(1)
			if ui.Button(c, a.t("button.save")).Clicked() {
				if err := a.Core.SetNickname(a.nicknameDraft); err != nil {
					a.lastErr = err.Error()
					c.Toast(err.Error())
				} else {
					c.Toast(a.t("toast.nickname"))
				}
			}
		})
		ui.Textf(c, "#%s", s.Profile.Tag).FontSize(11)
		ui.Divider(c)

		ui.Row(c).Gap(4).Children(func() {
			ui.Text(c, a.t("section.rooms")).Bold().Grow(1)
			if ui.Button(c, a.t("button.add")).Width(28).Clicked() {
				a.showRoom = true
			}
		})
		for _, room := range s.Rooms {
			r := room
			label := "#" + r
			if n := s.Unread["public:"+r]; n > 0 {
				label += " " + a.tf("label.unread", n)
			}
			if a.screen == "public" && a.room == r {
				label = "› " + label
			}
			if ui.Button(c, label).FillWidth().Clicked() {
				a.screen = "public"
				a.room = r
				a.Core.SetActiveConversation("public:" + r)
			}
		}

		ui.Row(c).Gap(4).Children(func() {
			ui.Text(c, a.t("section.contacts")).Bold().Grow(1)
			if ui.Button(c, a.t("button.add")).Width(28).Clicked() {
				a.showContact = true
			}
			if ui.Button(c, a.t("button.manage")).Clicked() {
				a.screen = "contacts"
			}
		})
		for _, ct := range s.Contacts {
			inbox := ct.InboxUUID
			label := ct.DisplayName()
			if n := s.Unread["private:"+inbox]; n > 0 {
				label += " " + a.tf("label.unread", n)
			}
			if a.screen == "private" && a.contact == inbox {
				label = "› " + label
			}
			if ui.Button(c, label).FillWidth().Clicked() {
				a.screen = "private"
				a.contact = inbox
				a.Core.SetActiveConversation("private:" + inbox)
			}
		}

		ui.Divider(c)
		if ui.Button(c, a.t("button.settings")).FillWidth().Clicked() {
			a.screen = "settings"
		}
	})
}

func (a *Desktop) setupView(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Grow(1).Center().Gap(12).Children(func() {
		ui.Text(c, a.t("setup.title")).FontSize(26).Bold()
		ui.Text(c, a.t("setup.desc"))
		ui.Field(c, a.t("label.nickname"), func() {
			ui.TextInput(c, &a.setupName).Width(280)
		})
		if a.setupError != "" {
			ui.Text(c, a.setupError)
		}
		if ui.PrimaryButton(c, a.t("setup.create")).Clicked() {
			if err := a.Core.CreateIdentity(a.setupName); err != nil {
				a.setupError = err.Error()
			} else {
				a.showSetup = false
				a.nicknameDraft = a.Core.Snapshot().Profile.Nickname
				go func() {
					if err := a.Core.Start(); err != nil {
						a.setError(err.Error())
					}
				}()
			}
		}
	})
}

func (a *Desktop) chatView(c *ui.Context, s core.Snapshot) {
	conv, title := "", ""
	if a.screen == "private" {
		conv = "private:" + a.contact
		for _, ct := range s.Contacts {
			if ct.InboxUUID == a.contact {
				title = ct.DisplayName()
			}
		}
		if title == "" {
			title = "Unknown"
		}
	} else {
		if !contains(s.Rooms, a.room) {
			a.room = "default"
		}
		conv = "public:" + a.room
		title = "#" + a.room
	}
	if s.ActiveConv != conv {
		a.Core.SetActiveConversation(conv)
	}

	ui.Column(c).Fill().Gap(8).Children(func() {
		ui.Row(c).Gap(8).Children(func() {
			ui.Text(c, title).FontSize(18).Bold().Grow(1)
			if ui.Button(c, a.t("button.history")).Clicked() {
				a.exportChat(c, conv, s)
			}
			if ui.Button(c, a.t("button.clear")).Clicked() {
				a.Core.ClearConversation(conv)
				c.Toast(a.t("toast.cleared"))
			}
			if a.screen == "public" && a.room != "default" {
				if ui.Button(c, a.t("button.leave")).Clicked() {
					a.Core.LeaveRoom(a.room)
					a.room = "default"
				}
			}
		})
		ui.Divider(c)
		ui.Scroll(c).Grow(1).Children(func() {
			msgs := s.Messages[conv]
			if len(msgs) > 300 {
				msgs = msgs[len(msgs)-300:]
			}
			if len(msgs) == 0 {
				ui.Text(c, a.t("label.noMessages")).Padding(8)
			}
			for _, m := range msgs {
				m := m
				ui.Column(c).Padding(4, 6).Gap(2).Children(func() {
					who := a.Core.DisplayName(m)
					when := time.UnixMilli(m.Timestamp).Format("01-02 15:04")
					ui.Textf(c, "%s  %s", who, when).Bold()
					ui.Text(c, m.Content)
				})
			}
		})
		ui.Row(c).Gap(8).Children(func() {
			send := func() {
				text := strings.TrimSpace(a.draft)
				if text == "" {
					return
				}
				var err error
				if a.screen == "private" {
					err = a.Core.SendPrivate(a.contact, text)
				} else {
					err = a.Core.SendPublic(a.room, text)
				}
				if err != nil {
					c.Toast(err.Error())
					return
				}
				a.draft = ""
			}
			input := ui.TextInput(c, &a.draft).Grow(1).Placeholder(a.t("label.typeHint"))
			if input.Submitted() {
				send()
			}
			if ui.PrimaryButton(c, a.t("button.send")).Clicked() {
				send()
			}
		})
	})
}

func (a *Desktop) exportChat(c *ui.Context, conv string, s core.Snapshot) {
	var b strings.Builder
	for _, m := range s.Messages[conv] {
		fmt.Fprintf(&b, "[%s] %s: %s\n",
			time.UnixMilli(m.Timestamp).Format("2006-01-02 15:04"),
			a.Core.DisplayName(m), m.Content)
	}
	if b.Len() == 0 {
		c.Toast(a.t("toast.nothing"))
		return
	}
	path := a.exportPath(conv + ".txt")
	if err := writeFile(path, []byte(b.String())); err != nil {
		c.Toast(err.Error())
		return
	}
	c.Toast(a.tf("toast.exported", path))
}

func (a *Desktop) contactsView(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Fill().Gap(8).Children(func() {
		ui.Row(c).Gap(8).Children(func() {
			ui.Text(c, a.t("section.contacts")).FontSize(18).Bold().Grow(1)
			if ui.Button(c, a.t("button.addContact")).Clicked() {
				a.showContact = true
			}
		})
		ui.TextInput(c, &a.search).Placeholder(a.t("label.search"))
		ui.Scroll(c).Grow(1).Children(func() {
			for _, ct := range s.Contacts {
				ct := ct
				if a.search != "" && !strings.Contains(strings.ToLower(ct.DisplayName()), strings.ToLower(a.search)) {
					continue
				}
				ui.Column(c).Padding(6, 4).Gap(2).Children(func() {
					ui.Text(c, ct.DisplayName()).Bold()
					ui.Textf(c, a.t("label.card"), ct.CardUUID, ct.Tag)
					if ct.LastMessage != "" {
						ui.Text(c, ct.LastMessage)
					}
					ui.Row(c).Gap(6).Children(func() {
						if ui.Button(c, a.t("button.chat")).Clicked() {
							a.screen = "private"
							a.contact = ct.InboxUUID
							a.Core.SetActiveConversation("private:" + ct.InboxUUID)
						}
						if ui.Button(c, a.t("button.remark")).Clicked() {
							a.remarkInbox = ct.InboxUUID
							a.remarkDraft = ct.Remark
						}
						blockText := a.t("button.block")
						if ct.IsBlocked {
							blockText = a.t("button.unblock")
						}
						if ui.Button(c, blockText).Clicked() {
							a.Core.ToggleBlock(ct.InboxUUID)
						}
						if ui.Button(c, a.t("button.delete")).Clicked() {
							a.Core.DeleteContact(ct.InboxUUID)
						}
					})
				})
				ui.Divider(c)
			}
			if len(s.Requests) > 0 {
				ui.Text(c, a.t("label.friendRequests")).Bold().Padding(8, 0, 2, 0)
				for _, req := range s.Requests {
					if req.Outgoing {
						rcard := req.TargetCard
						ui.Textf(c, a.t("label.sentTo"), rcard)
						if ui.Button(c, a.t("button.cancelRequest")).Clicked() {
							a.Core.CancelOutgoing(rcard)
						}
					}
				}
			}
		})
	})
}

// settingsView uses a two-pane layout: a compact section list on the left and
// one focused panel on the right. Each panel groups related controls so no
// long, mixed column of unrelated buttons is shown at once.
func (a *Desktop) settingsView(c *ui.Context, s core.Snapshot) {
	if a.settingsSection == "" {
		a.settingsSection = "general"
	}
	sections := []struct{ key, label string }{
		{"general", a.t("section.general")},
		{"identity", a.t("label.identity")},
		{"servers", a.t("label.servers")},
		{"backup", a.t("label.backup")},
	}
	ui.Row(c).Fill().Gap(16).AlignItems(ui.Stretch).Children(func() {
		ui.Column(c).Width(168).Gap(2).Children(func() {
			for _, sec := range sections {
				label := sec.label
				if a.settingsSection == sec.key {
					label = "› " + label
				}
				if ui.Button(c, label).FillWidth().Clicked() {
					a.settingsSection = sec.key
				}
			}
		})
		ui.Column(c).Grow(1).Children(func() {
			ui.Scroll(c).Grow(1).Children(func() {
				switch a.settingsSection {
				case "identity":
					a.settingsIdentity(c, s)
				case "servers":
					a.settingsServers(c, s)
				case "backup":
					a.settingsBackup(c, s)
				default:
					a.settingsGeneral(c, s)
				}
			})
		})
	})
}

func (a *Desktop) settingsGeneral(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Fill().Gap(8).Children(func() {
		ui.Text(c, a.t("section.general")).FontSize(18).Bold()
		ui.Divider(c)
		ui.Field(c, a.t("label.language"), func() {
			if a.langChoice == "" {
				a.langChoice = languageName(s.Language)
			}
			if ui.Select(c, &a.langChoice, []string{"English", "简体中文"}).Changed() {
				code := "en"
				if a.langChoice == "简体中文" {
					code = "zh"
				}
				a.lang = code
				a.Core.SetLanguage(code)
			}
		})
	})
}

func (a *Desktop) settingsIdentity(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Fill().Gap(6).Children(func() {
		ui.Text(c, a.t("label.identity")).FontSize(18).Bold()
		ui.Divider(c)
		settingRow(c, a.t("label.nickname"), s.Profile.Nickname)
		settingRow(c, a.t("label.fingerprint"), s.Profile.Tag)
		settingRow(c, a.t("field.inbox"), s.Profile.InboxUUID)
		settingRow(c, a.t("field.card"), s.Profile.CardUUID)
		settingRow(c, a.t("field.clientId"), s.Profile.ClientID)
		ui.Divider(c)
		ui.Text(c, a.t("label.keyExchange"))
	})
}

func settingRow(c *ui.Context, label, value string) {
	ui.Row(c).Gap(12).Children(func() {
		ui.Text(c, label).Width(110)
		ui.Text(c, value).Grow(1)
	})
}

func (a *Desktop) settingsServers(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Fill().Gap(8).Children(func() {
		ui.Text(c, a.t("label.servers")).FontSize(18).Bold()
		ui.Divider(c)
		for _, sv := range s.Servers {
			srv := sv
			ui.Column(c).Gap(4).Children(func() {
				title := srv.Name
				if srv.Active {
					title += a.t("label.active")
				}
				ui.Text(c, title).Bold()
				ui.Text(c, srv.URL)
				ui.Row(c).Gap(6).Children(func() {
					if ui.Button(c, a.t("button.use")).Clicked() {
						if err := a.Core.UseServer(srv.ID); err != nil {
							c.Toast(err.Error())
						}
					}
					if ui.Button(c, a.t("button.test")).Clicked() {
						if err := a.Core.TestServer(); err != nil {
							c.Toast(err.Error())
						} else {
							c.Toast(a.t("toast.ping"))
						}
					}
					if ui.Button(c, a.t("button.remove")).Clicked() {
						if err := a.Core.RemoveServer(srv.ID); err != nil {
							c.Toast(err.Error())
						}
					}
				})
			})
			ui.Divider(c)
		}
		if ui.Button(c, a.t("button.addServer")).Clicked() {
			a.showServer = true
		}
	})
}

func (a *Desktop) settingsBackup(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Fill().Gap(8).Children(func() {
		ui.Text(c, a.t("label.backup")).FontSize(18).Bold()
		ui.Divider(c)
		ui.Text(c, a.t("label.export")).Bold()
		ui.Row(c).Gap(6).Children(func() {
			if ui.Button(c, a.t("button.exportIdentity")).Clicked() {
				a.exportToFile("identity.json", func() ([]byte, error) { return a.Core.ExportIdentity() }, c)
			}
			if ui.Button(c, a.t("button.exportAll")).Clicked() {
				a.exportToFile("popo-backup.json", func() ([]byte, error) { return a.Core.ExportAll() }, c)
			}
		})
		ui.Divider(c)
		ui.Text(c, a.t("label.import")).Bold()
		ui.Row(c).Gap(6).Children(func() {
			ui.TextInput(c, &a.importPath).Grow(1).Placeholder(a.t("label.importHint"))
			if ui.Button(c, a.t("button.importAll")).Clicked() {
				b, err := readFile(a.importPath)
				if err != nil {
					c.Toast(err.Error())
				} else if err := a.Core.ImportAll(b); err != nil {
					c.Toast(err.Error())
				} else {
					c.Toast(a.t("toast.imported"))
				}
			}
		})
		if a.lastErr != "" {
			ui.Text(c, a.tf("label.lastError", a.lastErr))
		}
	})
}

func languageName(code string) string {
	if code == "zh" {
		return "简体中文"
	}
	return "English"
}

func (a *Desktop) dialogs(c *ui.Context, s core.Snapshot) {
	if a.showRoom {
		ui.Modal(c, &a.showRoom, func() {
			ui.Column(c).Width(360).Padding(16).Gap(10).Children(func() {
				ui.Text(c, a.t("dialog.createRoom")).Bold()
				ui.Field(c, a.t("label.roomId"), func() {
					ui.TextInput(c, &a.newRoom).Placeholder(a.t("label.roomHint"))
				})
				ui.Row(c).Gap(8).Children(func() {
					if ui.Button(c, a.t("button.cancel")).Clicked() {
						a.showRoom = false
					}
					if ui.PrimaryButton(c, a.t("button.create")).Clicked() {
						if err := a.Core.CreateRoom(a.newRoom); err != nil {
							c.Toast(err.Error())
						} else {
							a.room = strings.ToLower(a.newRoom)
							a.screen = "public"
							a.newRoom = ""
							a.showRoom = false
						}
					}
				})
			})
		})
	}
	if a.showContact {
		ui.Modal(c, &a.showContact, func() {
			ui.Column(c).Width(380).Padding(16).Gap(10).Children(func() {
				ui.Text(c, a.t("dialog.addContact")).Bold()
				ui.Text(c, a.t("dialog.addContactDesc"))
				ui.Field(c, a.t("label.cardUuid"), func() {
					ui.TextInput(c, &a.newCard).Placeholder(a.t("label.cardHint"))
				})
				ui.Row(c).Gap(8).Children(func() {
					if ui.Button(c, a.t("button.cancel")).Clicked() {
						a.showContact = false
					}
					if ui.PrimaryButton(c, a.t("button.sendRequest")).Clicked() {
						if err := a.Core.SendCardRequest(a.newCard); err != nil {
							c.Toast(err.Error())
						} else {
							a.newCard = ""
							a.showContact = false
							c.Toast(a.t("toast.requestSent"))
						}
					}
				})
			})
		})
	}
	if a.showServer {
		ui.Modal(c, &a.showServer, func() {
			ui.Column(c).Width(420).Padding(16).Gap(10).Children(func() {
				ui.Text(c, a.t("dialog.addServer")).Bold()
				ui.Field(c, a.t("label.name"), func() { ui.TextInput(c, &a.serverName) })
				ui.Field(c, a.t("label.url"), func() { ui.TextInput(c, &a.serverURL).Placeholder(a.t("label.urlHint")) })
				ui.Row(c).Gap(8).Children(func() {
					if ui.Button(c, a.t("button.cancel")).Clicked() {
						a.showServer = false
					}
					if ui.PrimaryButton(c, a.t("button.add")).Clicked() {
						if err := a.Core.AddServer(a.serverName, a.serverURL); err != nil {
							c.Toast(err.Error())
						} else {
							a.serverName, a.serverURL = "", ""
							a.showServer = false
						}
					}
				})
			})
		})
	}
	if a.remarkInbox != "" {
		open := true
		ui.Modal(c, &open, func() {
			ui.Column(c).Width(360).Padding(16).Gap(10).Children(func() {
				ui.Text(c, a.t("dialog.remark")).Bold()
				ui.TextInput(c, &a.remarkDraft).Placeholder(a.t("label.remarkHint"))
				ui.Row(c).Gap(8).Children(func() {
					if ui.Button(c, a.t("button.cancel")).Clicked() {
						a.remarkInbox = ""
					}
					if ui.PrimaryButton(c, a.t("button.save")).Clicked() {
						a.Core.SetRemark(a.remarkInbox, a.remarkDraft)
						a.remarkInbox = ""
					}
				})
			})
		})
	}
	if s.Incoming != nil {
		if a.shownRequestID != s.Incoming.MsgID {
			a.shownRequestID = s.Incoming.MsgID
			a.requestOpen = true
		}
		req := s.Incoming
		switch ui.AlertDialog(c, &a.requestOpen,
			a.t("dialog.requestTitle"),
			a.tf("dialog.requestMsg", req.FromName, req.FromTag),
			a.t("dialog.ignore"), a.t("dialog.accept")) {
		case 0:
			a.Core.RejectRequest(req.MsgID)
			a.requestOpen = false
		case 1:
			if err := a.Core.AcceptRequest(req.MsgID); err != nil {
				c.Toast(err.Error())
			}
			a.requestOpen = false
		}
	}
}

func contains(items []string, value string) bool {
	for _, item := range items {
		if item == value {
			return true
		}
	}
	return false
}
