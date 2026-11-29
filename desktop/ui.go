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
	ui.Row(c).Fill().AlignItems(ui.Stretch).Children(func() {
		a.sidebar(c, s)
		ui.Column(c).Grow(1).Padding(16).Children(func() {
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

func (a *Desktop) sidebar(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Width(232).Padding(14, 12).Gap(2).Children(func() {
		ui.Text(c, "Popo").FontSize(20).Bold().Padding(0, 0, 10, 0)
		status := "● " + s.Status
		ui.Text(c, status).Padding(0, 0, 12, 0)

		ui.Text(c, "Nickname").FontSize(11)
		ui.Row(c).Gap(4).Children(func() {
			ui.TextInput(c, &a.nicknameDraft).Grow(1).Placeholder("2-20 characters")
			if ui.Button(c, "Save").Clicked() {
				if err := a.Core.SetNickname(a.nicknameDraft); err != nil {
					a.lastErr = err.Error()
					c.Toast(err.Error())
				} else {
					c.Toast("Nickname saved")
				}
			}
		})
		ui.Text(c, "#"+s.Profile.Tag).FontSize(11).Padding(0, 0, 12, 0)

		ui.Row(c).Children(func() {
			ui.Text(c, "Rooms").Bold().Grow(1)
			if ui.Button(c, "+").Width(28).Clicked() {
				a.showRoom = true
			}
		})
		for _, room := range s.Rooms {
			r := room
			if ui.Button(c, r).FillWidth().Clicked() {
				a.screen = "public"
				a.room = r
				a.Core.SetActiveConversation("public:" + r)
			}
			if n := s.Unread["public:"+r]; n > 0 {
				ui.Badge(c, fmt.Sprintf("%d", n))
			}
		}

		ui.Text(c, "Contacts").Bold().Padding(0, 0, 4, 0)
		if ui.Button(c, "All Contacts").FillWidth().Clicked() {
			a.screen = "contacts"
		}
		for _, ct := range s.Contacts {
			inbox := ct.InboxUUID
			if ui.Button(c, "  "+ct.DisplayName()).FillWidth().Clicked() {
				a.screen = "private"
				a.contact = inbox
				a.Core.SetActiveConversation("private:" + inbox)
			}
			if n := s.Unread["private:"+inbox]; n > 0 {
				ui.Badge(c, fmt.Sprintf("%d", n))
			}
		}

		ui.Spacer(c).Grow(1)
		if ui.Button(c, "Settings").FillWidth().Clicked() {
			a.screen = "settings"
		}
	})
}

func (a *Desktop) setupView(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Grow(1).Center().Gap(12).Children(func() {
		ui.Text(c, "Welcome to Popo").FontSize(26).Bold()
		ui.Text(c, "A decentralized chat client. Your identity and keys stay on this device.")
		ui.Field(c, "Nickname", func() {
			ui.TextInput(c, &a.setupName).Width(280).Placeholder("2-20 characters")
		})
		if a.setupError != "" {
			ui.Text(c, a.setupError)
		}
		if ui.PrimaryButton(c, "Create identity").Clicked() {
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
			title = "Unknown contact"
		}
	} else {
		if !contains(s.Rooms, a.room) {
			a.room = "default"
		}
		conv = "public:" + a.room
		title = "#" + a.room
	}
	a.Core.SetActiveConversation(conv)

	ui.Column(c).Fill().Gap(8).Children(func() {
		ui.Row(c).Gap(8).Children(func() {
			ui.Text(c, title).FontSize(18).Bold().Grow(1)
			if ui.Button(c, "History").Clicked() {
				a.exportChat(c, conv, s)
			}
			if ui.Button(c, "Clear").Clicked() {
				a.Core.ClearConversation(conv)
				c.Toast("Conversation cleared")
			}
			if a.screen == "public" && a.room != "default" {
				if ui.Button(c, "Leave").Clicked() {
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
				ui.Text(c, "No messages yet.").Padding(8)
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
			input := ui.TextInput(c, &a.draft).Grow(1).Placeholder("Type a message")
			if input.Submitted() {
				send()
			}
			if ui.PrimaryButton(c, "Send").Clicked() {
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
		c.Toast("Nothing to export")
		return
	}
	path := a.exportPath(conv)
	if err := writeFile(path, []byte(b.String())); err != nil {
		c.Toast(err.Error())
		return
	}
	c.Toast("Exported to " + path)
}

func (a *Desktop) contactsView(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Fill().Gap(8).Children(func() {
		ui.Row(c).Gap(8).Children(func() {
			ui.Text(c, "Contacts").FontSize(18).Bold().Grow(1)
			if ui.Button(c, "Add Contact").Clicked() {
				a.showContact = true
			}
		})
		ui.TextInput(c, &a.search).Placeholder("Search contacts")
		ui.Scroll(c).Grow(1).Children(func() {
			for _, ct := range s.Contacts {
				ct := ct
				if a.search != "" && !strings.Contains(strings.ToLower(ct.DisplayName()), strings.ToLower(a.search)) {
					continue
				}
				ui.Column(c).Padding(6, 4).Gap(2).Children(func() {
					ui.Text(c, ct.DisplayName()).Bold()
					ui.Textf(c, "Card: %s  Tag: #%s", ct.CardUUID, ct.Tag)
					if ct.LastMessage != "" {
						ui.Text(c, ct.LastMessage)
					}
					ui.Row(c).Gap(6).Children(func() {
						if ui.Button(c, "Chat").Clicked() {
							a.screen = "private"
							a.contact = ct.InboxUUID
							a.Core.SetActiveConversation("private:" + ct.InboxUUID)
						}
						if ui.Button(c, "Remark").Clicked() {
							a.remarkInbox = ct.InboxUUID
							a.remarkDraft = ct.Remark
						}
						blockText := "Block"
						if ct.IsBlocked {
							blockText = "Unblock"
						}
						if ui.Button(c, blockText).Clicked() {
							a.Core.ToggleBlock(ct.InboxUUID)
						}
						if ui.Button(c, "Delete").Clicked() {
							a.Core.DeleteContact(ct.InboxUUID)
						}
					})
				})
				ui.Divider(c)
			}
			if len(s.Requests) > 0 {
				ui.Text(c, "Friend requests").Bold().Padding(8, 0, 2, 0)
				for _, req := range s.Requests {
					if req.Outgoing {
						rcard := req.TargetCard
						ui.Textf(c, "Sent to %s", rcard)
						if ui.Button(c, "Cancel request").Clicked() {
							a.Core.CancelOutgoing(rcard)
						}
					}
				}
			}
		})
	})
}

func (a *Desktop) settingsView(c *ui.Context, s core.Snapshot) {
	ui.Scroll(c).Fill().Children(func() {
		ui.Text(c, "Settings").FontSize(18).Bold()
		ui.Divider(c)
		ui.Text(c, "Identity").Bold()
		ui.Textf(c, "Nickname: %s", s.Profile.Nickname)
		ui.Textf(c, "Fingerprint: #%s", s.Profile.Tag)
		ui.Textf(c, "Inbox: %s", s.Profile.InboxUUID)
		ui.Textf(c, "Card: %s", s.Profile.CardUUID)
		ui.Textf(c, "Client ID: %s", s.Profile.ClientID)
		ui.Textf(c, "Key exchange: RSA-2048 OAEP (SHA-256)")
		ui.Divider(c)

		ui.Text(c, "MQTT servers").Bold()
		for _, sv := range s.Servers {
			srv := sv
			ui.Row(c).Gap(6).Children(func() {
				flag := ""
				if srv.Active {
					flag = " (active)"
				}
				ui.Text(c, srv.Name+flag+" - "+srv.URL).Grow(1)
				if ui.Button(c, "Use").Clicked() {
					if err := a.Core.UseServer(srv.ID); err != nil {
						c.Toast(err.Error())
					}
				}
				if ui.Button(c, "Test").Clicked() {
					if err := a.Core.TestServer(); err != nil {
						c.Toast(err.Error())
					} else {
						c.Toast("Ping sent")
					}
				}
				if ui.Button(c, "Remove").Clicked() {
					if err := a.Core.RemoveServer(srv.ID); err != nil {
						c.Toast(err.Error())
					}
				}
			})
		}
		if ui.Button(c, "Add server").Clicked() {
			a.showServer = true
		}
		ui.Divider(c)

		ui.Text(c, "Backup").Bold()
		ui.Row(c).Gap(6).Children(func() {
			if ui.Button(c, "Export identity").Clicked() {
				a.exportToFile("identity.json", func() ([]byte, error) { return a.Core.ExportIdentity() }, c)
			}
			if ui.Button(c, "Export all data").Clicked() {
				a.exportToFile("popo-backup.json", func() ([]byte, error) { return a.Core.ExportAll() }, c)
			}
		})
		ui.Row(c).Gap(6).Children(func() {
			ui.TextInput(c, &a.importPath).Grow(1).Placeholder("Path to a JSON backup")
			if ui.Button(c, "Import all").Clicked() {
				b, err := readFile(a.importPath)
				if err != nil {
					c.Toast(err.Error())
				} else if err := a.Core.ImportAll(b); err != nil {
					c.Toast(err.Error())
				} else {
					c.Toast("Backup imported")
				}
			}
		})
		if a.lastErr != "" {
			ui.Text(c, "Last error: "+a.lastErr)
		}
	})
}

func (a *Desktop) dialogs(c *ui.Context, s core.Snapshot) {
	if a.showRoom {
		ui.Modal(c, &a.showRoom, func() {
			ui.Column(c).Width(360).Padding(16).Gap(10).Children(func() {
				ui.Text(c, "Create a room").Bold()
				ui.Field(c, "Room ID", func() {
					ui.TextInput(c, &a.newRoom).Placeholder("lowercase, numbers, - and _")
				})
				ui.Row(c).Gap(8).Children(func() {
					if ui.Button(c, "Cancel").Clicked() {
						a.showRoom = false
					}
					if ui.PrimaryButton(c, "Create").Clicked() {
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
				ui.Text(c, "Add a contact").Bold()
				ui.Text(c, "Enter the other person's card UUID. They must accept the request.")
				ui.Field(c, "Card UUID", func() {
					ui.TextInput(c, &a.newCard).Placeholder("card_...")
				})
				ui.Row(c).Gap(8).Children(func() {
					if ui.Button(c, "Cancel").Clicked() {
						a.showContact = false
					}
					if ui.PrimaryButton(c, "Send request").Clicked() {
						if err := a.Core.SendCardRequest(a.newCard); err != nil {
							c.Toast(err.Error())
						} else {
							a.newCard = ""
							a.showContact = false
							c.Toast("Friend request sent")
						}
					}
				})
			})
		})
	}
	if a.showServer {
		ui.Modal(c, &a.showServer, func() {
			ui.Column(c).Width(420).Padding(16).Gap(10).Children(func() {
				ui.Text(c, "Add MQTT server").Bold()
				ui.Field(c, "Name", func() { ui.TextInput(c, &a.serverName) })
				ui.Field(c, "URL", func() { ui.TextInput(c, &a.serverURL).Placeholder("wss://...") })
				ui.Row(c).Gap(8).Children(func() {
					if ui.Button(c, "Cancel").Clicked() {
						a.showServer = false
					}
					if ui.PrimaryButton(c, "Add").Clicked() {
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
				ui.Text(c, "Set remark").Bold()
				ui.TextInput(c, &a.remarkDraft).Placeholder("max 30 characters")
				ui.Row(c).Gap(8).Children(func() {
					if ui.Button(c, "Cancel").Clicked() {
						a.remarkInbox = ""
					}
					if ui.PrimaryButton(c, "Save").Clicked() {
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
			"Friend request",
			fmt.Sprintf("%s [#%s] wants to exchange cards.", req.FromName, req.FromTag),
			"Ignore", "Accept") {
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
