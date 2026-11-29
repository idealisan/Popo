package main

import (
	"fmt"
	"strings"
	"time"

	"github.com/egoist/mygo/ui"
	"github.com/idealisan/Popo/desktop/internal/core"
)

var mutedColor = ui.RGB(145, 145, 145)

var gearIcon = ui.MustParseSVG([]byte(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 0 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 0 1-4 0v-.1a1.7 1.7 0 0 0-1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 0 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 0 1 0-4h.1a1.7 1.7 0 0 0 1.5-1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 0 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 0 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 0 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 0 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/></svg>`))

var plusIcon = ui.MustParseSVG([]byte(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path d="M12 5v14M5 12h14" fill="none" stroke="currentColor" stroke-width="2"/></svg>`))

// splitTag separates "Name [#ABC123]" into the name and the muted tag part.
func sameDay(a, b int64) bool {
	ta, tb := time.UnixMilli(a), time.UnixMilli(b)
	return ta.Year() == tb.Year() && ta.YearDay() == tb.YearDay()
}

func splitTag(full string) (string, string) {
	if i := strings.LastIndex(full, " [#"); i >= 0 {
		return full[:i], full[i+1:]
	}
	return full, ""
}

func (a *Desktop) statusView(c *ui.Context, s core.Snapshot, size float32) {
	dot := ui.RGB(150, 150, 150)
	label := a.t("status.offline")
	if s.Connected {
		dot = ui.RGB(38, 179, 97)
		label = a.t("status.online")
	} else if strings.Contains(s.Status, "Connecting") {
		dot = ui.RGB(230, 160, 40)
		label = a.t("status.connecting")
	}
	ui.RichText(c,
		ui.Span{Text: "● ", Size: size, Color: dot},
		ui.Span{Text: label, Size: size},
	)
}

func (a *Desktop) view(c *ui.Context) {
	a.inView = true
	defer func() { a.inView = false }()

	s := a.Core.Snapshot()
	a.lang = s.Language
	a.syncNav()

	if a.showSetup {
		ui.Column(c).Fill().Children(func() { a.setupView(c) })
		return
	}

	ui.Row(c).Fill().AlignItems(ui.Stretch).Children(func() {
		ui.Column(c).Width(236).AlignItems(ui.Stretch).Children(func() {
			nav := ui.Sidebar(c, &a.navSelection, func() {
				ui.SidebarSection(c, a.t("label.identity"), nil, func() {
					// Identity is display-only, not an entry into settings.
					ui.Row(c).Gap(8).Padding(6, 8).Children(func() {
						ui.Avatar(c, s.Profile.Nickname, nil)
						ui.Column(c).Gap(2).Children(func() {
							ui.Text(c, s.Profile.Nickname).Bold()
							ui.Text(c, "#"+s.Profile.Tag).TextColor(mutedColor)
						})
					})
				})
				ui.SidebarSection(c, a.t("section.rooms"), nil, func() {
					ui.ButtonBase(c).OnClick(func() { a.showRoom = true }).Children(func() {
						ui.Text(c, a.t("button.add")+" "+a.t("section.rooms")).TextColor(mutedColor).Grow(1)
						ui.Icon(c, plusIcon).FontSize(12).TextColor(mutedColor)
					})
					for _, room := range s.Rooms {
						r := room
						ui.SidebarItem(c, "room:"+r, nil, "#"+r).Children(func() {
							if n := s.Unread["public:"+r]; n > 0 {
								ui.Badge(c, fmt.Sprint(n))
							}
						})
					}
				})
				// A section title that is also the entry to contact management:
				// no border, no background, just the title and a small gear.
				ui.ButtonBase(c).OnClick(func() {
					a.screen = "contacts"
					a.navSelection = "contacts"
				}).Children(func() {
					ui.Text(c, a.t("section.contacts")).Bold().Grow(1)
					ui.Icon(c, gearIcon).FontSize(13).TextColor(c.Theme().TextMuted)
				})
				for _, ct := range s.Contacts {
					inbox := ct.InboxUUID
					ui.SidebarItem(c, "contact:"+inbox, nil, ct.BaseName()).Children(func() {
						if ct.Tag != "" {
							tag := ui.Text(c, "[#"+ct.Tag+"]")
							// When selected, inherit the item's text color so the
							// tag stays legible on both the accent and pressed
							// backgrounds. Mute it only when unselected.
							if a.navSelection != "contact:"+inbox {
								tag = tag.TextColor(c.Theme().TextMuted)
							}
						}
						if n := s.Unread["private:"+inbox]; n > 0 {
							ui.Badge(c, fmt.Sprint(n))
						}
					})
				}
			}).Width(236).Grow(1)
			if nav.Changed() {
				a.applyNav()
			}
			ui.Divider(c)
			bottomNav := ui.Sidebar(c, &a.navSelection, func() {
				ui.SidebarItem(c, "settings", nil, a.t("button.settings"))
			}).Width(236)
			if bottomNav.Changed() {
				a.applyNav()
			}
		})

		ui.Column(c).Grow(1).FillHeight().Padding(18, 14).Children(func() {
			if a.showSetup {
				a.setupView(c)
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

func (a *Desktop) syncNav() {
	switch a.screen {
	case "public":
		a.navSelection = "room:" + a.room
	case "private":
		a.navSelection = "contact:" + a.contact
	case "contacts":
		a.navSelection = "contacts"
	case "settings":
		a.navSelection = "settings"
	}
}

func (a *Desktop) applyNav() {
	switch {
	case a.navSelection == "contacts":
		a.screen = "contacts"
		return
	case a.navSelection == "settings":
		a.screen = "settings"
		return
	}
	if strings.HasPrefix(a.navSelection, "room:") {
		a.screen = "public"
		a.room = strings.TrimPrefix(a.navSelection, "room:")
		a.Core.SetActiveConversation("public:" + a.room)
	} else if strings.HasPrefix(a.navSelection, "contact:") {
		a.screen = "private"
		a.contact = strings.TrimPrefix(a.navSelection, "contact:")
		a.Core.SetActiveConversation("private:" + a.contact)
	}
}

func (a *Desktop) setupView(c *ui.Context) {
	ui.Column(c).Grow(1).Center().Gap(14).Children(func() {
		ui.Avatar(c, a.setupName, nil)
		ui.Text(c, a.t("setup.title")).FontSize(26).Bold()
		ui.Text(c, a.t("setup.desc"))
		ui.Form(c, func() {
			ui.Field(c, a.t("label.nickname"), func() {
				ui.TextInput(c, &a.setupName).Width(260)
			})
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
	if a.draftConv != conv {
		if a.draftConv != "" && a.drafts != nil {
			a.drafts[a.draftConv] = a.draft
		}
		a.draft = ""
		if a.drafts != nil {
			a.draft = a.drafts[conv]
		}
		a.draftConv = conv
	}

	msgs := s.Messages[conv]
	if len(msgs) > 500 {
		msgs = msgs[len(msgs)-500:]
	}
	if a.searchOpen && a.messageQuery != "" {
		q := strings.ToLower(a.messageQuery)
		filtered := []core.Message{}
		for _, m := range msgs {
			if strings.Contains(strings.ToLower(m.Content), q) ||
				strings.Contains(strings.ToLower(a.Core.DisplayName(m)), q) {
				filtered = append(filtered, m)
			}
		}
		msgs = filtered
	}

	ui.Column(c).Fill().AlignItems(ui.Stretch).Gap(8).Children(func() {
		ui.Toolbar(c, func() {
			ui.Avatar(c, title, nil)
			ui.Column(c).Gap(0).Children(func() {
				ui.Text(c, title).Bold()
				a.statusView(c, s, 11)
			})
			ui.Spacer(c).Grow(1)
			ui.MenuButton(c, "⋯", func(menu *ui.Menu) {
				if a.screen == "public" && menu.Item(a.t("menu.copyRoom")).Chosen() {
					c.WriteClipboard(a.room)
					c.Toast(a.t("toast.copied"))
				}
				if a.screen == "private" && menu.Item(a.t("menu.copyCard")).Chosen() {
					if inbox := a.contact; inbox != "" {
						for _, ct := range s.Contacts {
							if ct.InboxUUID == inbox {
								c.WriteClipboard(ct.CardUUID)
								c.Toast(a.t("toast.copied"))
								break
							}
						}
					}
				}
				if menu.Item(a.t("button.search")).Chosen() {
					a.searchOpen = !a.searchOpen
				}
				if menu.Item(a.t("button.history")).Chosen() {
					a.exportChat(c, conv, s)
				}
				if menu.Item(a.t("button.clear")).Chosen() {
					a.Core.ClearConversation(conv)
					c.Toast(a.t("toast.cleared"))
				}
				if a.screen == "public" && a.room != "default" {
					if menu.Item(a.t("button.leave")).Chosen() {
						a.Core.LeaveRoom(a.room)
						a.room = "default"
					}
				}
			})
		})
		ui.Divider(c)

		if a.searchOpen {
			ui.Row(c).Gap(8).Children(func() {
				ui.SearchField(c, &a.messageQuery).Grow(1)
				if ui.Button(c, a.t("button.cancel")).Clicked() {
					a.searchOpen = false
					a.messageQuery = ""
				}
			})
		}
		if a.screen == "public" && s.Stranger != nil {
			stranger := s.Stranger
			ui.Row(c).Gap(8).Padding(8, 10).Children(func() {
				ui.Avatar(c, stranger.Name, nil)
				ui.Textf(c, a.t("label.stranger"), stranger.Name, stranger.Tag).Grow(1)
				if ui.Button(c, a.t("button.addContact")).Clicked() {
					if err := a.Core.SendCardRequest(stranger.CardUUID); err != nil {
						c.Toast(err.Error())
					} else {
						a.Core.DismissStranger()
					}
				}
				if ui.Button(c, a.t("dialog.ignore")).Clicked() {
					a.Core.DismissStranger()
				}
			})
		}

		if len(msgs) == 0 {
			ui.Column(c).Grow(1).Center().Gap(8).Children(func() {
				ui.Avatar(c, title, nil)
				if a.searchOpen && a.messageQuery != "" {
					ui.Text(c, a.t("label.noResults"))
				} else {
					ui.Text(c, a.t("label.noMessages"))
				}
			})
		} else {
			a.messageList.FollowEnd = true
			a.messageList.Key = func(i int) any { return msgs[i].MsgID }
			ui.List(c, &a.messageList, len(msgs), func(i int) {
				m := msgs[i]
				if i == 0 || !sameDay(msgs[i-1].Timestamp, m.Timestamp) {
					ui.Text(c, time.UnixMilli(m.Timestamp).Format("2006-01-02")).Center().TextColor(mutedColor)
				}
				ui.Row(c).Gap(10).Padding(8, 12).AlignItems(ui.Center).Children(func() {
					ui.Avatar(c, a.Core.DisplayName(m), nil)
					ui.Box(c).Grow(1).Background(c.Theme().Surface).Radius(8).Padding(8, 10).Gap(2).Children(func() {
						name, tag := splitTag(a.Core.DisplayName(m))
						ui.RichText(c,
							ui.Span{Text: name, Weight: 600},
							ui.Span{Text: " " + tag, Color: mutedColor},
							ui.Span{Text: "  " + time.UnixMilli(m.Timestamp).Format("01-02 15:04"), Size: 11, Color: mutedColor},
						)
						ui.Text(c, m.Content)
					})
				})
			}).Grow(1)
		}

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
				if a.drafts != nil {
					delete(a.drafts, conv)
				}
			}
			ui.TextInput(c, &a.draft).Grow(1).Placeholder(a.t("label.typeHint")).OnSubmit(send)
			ui.PrimaryButton(c, a.t("button.send")).OnClick(send)
		})
	})
}

func (a *Desktop) connectionText(s core.Snapshot) string {
	if s.Connected {
		return a.t("status.online")
	}
	if strings.Contains(s.Status, "Connecting") {
		return a.t("status.connecting")
	}
	return a.t("status.offline")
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
	ui.Column(c).Fill().Gap(10).Children(func() {
		ui.Toolbar(c, func() {
			ui.Text(c, a.t("section.contacts")).FontSize(18).Bold().Grow(1)
			selectLabel := a.t("button.select")
			if a.selectionMode {
				selectLabel = a.t("button.done")
			}
			if ui.Button(c, selectLabel).Clicked() {
				a.selectionMode = !a.selectionMode
				if !a.selectionMode {
					a.selectedContacts = map[string]bool{}
				}
			}
			if ui.Button(c, a.t("button.addContact")).Clicked() {
				a.showContact = true
			}
		})
		if a.selectionMode {
			ui.Row(c).Gap(8).Children(func() {
				selected := selectedInboxes(a.selectedContacts)
				if ui.Button(c, a.t("button.batchBlock")).Disabled(len(selected) == 0).Clicked() {
					a.Core.BulkBlock(selected, true)
					a.selectedContacts = map[string]bool{}
				}
				if ui.Button(c, a.t("button.batchUnblock")).Disabled(len(selected) == 0).Clicked() {
					a.Core.BulkBlock(selected, false)
					a.selectedContacts = map[string]bool{}
				}
				if ui.Button(c, a.t("button.batchDelete")).Disabled(len(selected) == 0).Clicked() {
					a.Core.BulkDelete(selected)
					a.selectedContacts = map[string]bool{}
				}
			})
		}
		ui.SearchField(c, &a.search)
		if len(s.Contacts) == 0 {
			ui.Column(c).Grow(1).Center().Gap(10).Children(func() {
				ui.Avatar(c, s.Profile.Nickname, nil)
				ui.Text(c, a.t("label.noContacts"))
			})
			return
		}
		ui.List(c, &a.contactList, len(s.Contacts), func(i int) {
			ct := s.Contacts[i]
			if a.search != "" && !strings.Contains(strings.ToLower(ct.DisplayName()), strings.ToLower(a.search)) {
				return
			}
			ui.Row(c).Gap(10).Padding(8, 4).Children(func() {
				ui.Avatar(c, ct.DisplayName(), nil)
				ui.Column(c).Grow(1).Gap(2).Children(func() {
					tagText := ""
					if ct.Tag != "" {
						tagText = " [#" + ct.Tag + "]"
					}
					ui.RichText(c,
						ui.Span{Text: ct.BaseName(), Weight: 600},
						ui.Span{Text: tagText, Color: mutedColor},
					)
					if ct.LastMessage != "" {
						ui.Text(c, ct.LastMessage)
					}
				})
				if n := s.Unread["private:"+ct.InboxUUID]; n > 0 {
					ui.Badge(c, fmt.Sprint(n))
				}
				if a.selectionMode {
					checked := a.selectedContacts[ct.InboxUUID]
					c.Key("sel-" + ct.InboxUUID)
					if ui.Checkbox(c, &checked, "").Changed() {
						a.selectedContacts[ct.InboxUUID] = checked
					}
					return
				}
				ui.MenuButton(c, "⋯", func(m *ui.Menu) {
					if m.Item(a.t("button.chat")).Chosen() {
						a.screen = "private"
						a.contact = ct.InboxUUID
						a.Core.SetActiveConversation("private:" + ct.InboxUUID)
					}
					if m.Item(a.t("button.remark")).Chosen() {
						a.remarkInbox = ct.InboxUUID
						a.remarkDraft = ct.Remark
					}
					block := a.t("button.block")
					if ct.IsBlocked {
						block = a.t("button.unblock")
					}
					if m.Item(block).Chosen() {
						a.Core.ToggleBlock(ct.InboxUUID)
					}
					if m.Item(a.t("button.delete")).Chosen() {
						a.Core.DeleteContact(ct.InboxUUID)
					}
				})
			})
		}).Grow(1)

		pending := 0
		for _, req := range s.Requests {
			if req.Outgoing {
				pending++
			}
		}
		if pending > 0 {
			ui.Text(c, a.t("label.friendRequests")).Bold()
			for _, req := range s.Requests {
				if !req.Outgoing {
					continue
				}
				card := req.TargetCard
				ui.Row(c).Gap(8).Children(func() {
					ui.Textf(c, a.t("label.sentTo"), card).Grow(1)
					if ui.Button(c, a.t("button.cancelRequest")).Clicked() {
						a.Core.CancelOutgoing(card)
					}
				})
			}
		}
	})
}

// settingsView uses tabs so only one group of controls is visible at a time.
func (a *Desktop) settingsView(c *ui.Context, s core.Snapshot) {
	labels := []string{a.t("section.general"), a.t("label.identity"), a.t("label.servers"), a.t("label.backup")}
	ui.Column(c).Fill().Gap(10).Children(func() {
		ui.Text(c, a.t("button.settings")).FontSize(18).Bold()
		ui.Tabs(c, &a.settingsTab, labels...)
		ui.Divider(c)
		ui.Scroll(c).Grow(1).Children(func() {
			switch a.settingsTab {
			case 1:
				a.settingsIdentity(c, s)
			case 2:
				a.settingsServers(c, s)
			case 3:
				a.settingsBackup(c, s)
			default:
				a.settingsGeneral(c, s)
			}
		})
	})
}

func (a *Desktop) settingsGeneral(c *ui.Context, s core.Snapshot) {
	ui.Form(c, func() {
		ui.Field(c, a.t("label.language"), func() {
			if a.langChoice == "" {
				a.langChoice = languageName(s.Language)
			}
			ui.Row(c).Width(180).Children(func() {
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
	})
}

func (a *Desktop) settingsIdentity(c *ui.Context, s core.Snapshot) {
	ui.Row(c).Gap(12).Padding(0, 0, 10, 0).Children(func() {
		ui.Avatar(c, s.Profile.Nickname, nil)
		ui.Column(c).Gap(2).Children(func() {
			ui.Text(c, s.Profile.Nickname).Bold()
			ui.Textf(c, "#%s", s.Profile.Tag)
		})
	})
	ui.Form(c, func() {
		ui.Field(c, a.t("label.nickname"), func() {
			ui.Row(c).Gap(8).Children(func() {
				ui.TextInput(c, &a.nicknameDraft).Width(220)
				if ui.Button(c, a.t("button.save")).Clicked() {
					if err := a.Core.SetNickname(a.nicknameDraft); err != nil {
						c.Toast(err.Error())
					} else {
						c.Toast(a.t("toast.nickname"))
					}
				}
			})
		})
	})
	ui.Divider(c)
	a.settingRow(c, a.t("field.inbox"), s.Profile.InboxUUID, true)
	a.settingRow(c, a.t("field.card"), s.Profile.CardUUID, true)
	a.settingRow(c, a.t("field.clientId"), s.Profile.ClientID, true)
	a.settingRow(c, a.t("field.keyExchange"), "RSA-2048 OAEP (SHA-256)", false)
}

// settingRow renders a label/value pair. Copyable values are clickable text;
// the UI only reads the data snapshot and never edits it directly.
func (a *Desktop) settingRow(c *ui.Context, label, value string, copyable bool) {
	ui.Row(c).Gap(8).AlignItems(ui.Center).Children(func() {
		ui.Text(c, label).Width(110)
		if copyable {
			v := value
			// ButtonBase has no border or background: the UID simply reads as
			// plain text, but clicking it copies the value.
			ui.ButtonBase(c).OnClick(func() {
				c.WriteClipboard(v)
				c.Toast(a.t("toast.copied"))
			}).Children(func() {
				ui.Text(c, v).Tooltip(a.t("toast.copied"))
			})
		} else {
			ui.Text(c, value)
		}
		ui.Spacer(c).Grow(1)
	})
}

func (a *Desktop) settingsServers(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Gap(8).Children(func() {
		for _, sv := range s.Servers {
			srv := sv
			ui.Row(c).Gap(10).Padding(8, 4).Children(func() {
				ui.Column(c).Grow(1).Gap(2).Children(func() {
					title := srv.Name
					if srv.Active {
						title += a.t("label.active")
					}
					ui.Text(c, title).Bold()
					ui.Text(c, srv.URL)
				})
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
			ui.Divider(c)
		}
		ui.Row(c).Children(func() {
			if ui.Button(c, a.t("button.addServer")).Clicked() {
				a.showServer = true
			}
		})
	})
}

func (a *Desktop) settingsBackup(c *ui.Context, s core.Snapshot) {
	ui.Column(c).Gap(10).Children(func() {
		ui.Text(c, a.t("label.export")).Bold()
		ui.Row(c).Gap(8).Children(func() {
			if ui.Button(c, a.t("button.exportIdentity")).Clicked() {
				a.exportToFile("identity.json", func() ([]byte, error) { return a.Core.ExportIdentity() }, c)
			}
			if ui.Button(c, a.t("button.exportContacts")).Clicked() {
				a.exportToFile("contacts.json", func() ([]byte, error) { return a.Core.ExportContacts() }, c)
			}
			if ui.Button(c, a.t("button.exportAll")).Clicked() {
				a.exportToFile("popo-backup.json", func() ([]byte, error) { return a.Core.ExportAll() }, c)
			}
		})
		ui.Divider(c)
		ui.Text(c, a.t("label.import")).Bold()
		ui.Row(c).Gap(8).Children(func() {
			if ui.Button(c, a.t("button.importIdentity")).Clicked() {
				a.importKind = "identity"
				a.showImport = true
			}
			if ui.Button(c, a.t("button.importContacts")).Clicked() {
				a.importKind = "contacts"
				a.showImport = true
			}
			if ui.Button(c, a.t("button.importAll")).Clicked() {
				a.importKind = "all"
				a.showImport = true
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
			ui.Text(c, a.t("dialog.createRoom")).Bold()
			ui.Form(c, func() {
				ui.Field(c, a.t("label.roomId"), func() {
					ui.TextInput(c, &a.newRoom).Placeholder(a.t("label.roomHint"))
				})
			})
			ui.Row(c).Gap(8).Children(func() {
				joinRoom := func() {
					if err := a.Core.CreateRoom(a.newRoom); err != nil {
						c.Toast(err.Error())
					} else {
						a.room = strings.ToLower(a.newRoom)
						a.screen = "public"
						a.newRoom = ""
						a.showRoom = false
					}
				}
				if ui.Button(c, a.t("button.cancel")).Clicked() {
					a.showRoom = false
				}
				if ui.Button(c, a.t("button.join")).Clicked() {
					joinRoom()
				}
				if ui.PrimaryButton(c, a.t("button.create")).Clicked() {
					joinRoom()
				}
			})
		})
	}
	if a.showContact {
		ui.Modal(c, &a.showContact, func() {
			ui.Column(c).Gap(10).Children(func() {
				ui.Text(c, a.t("dialog.addContact")).Bold()
				ui.Text(c, a.t("dialog.addContactDesc"))
				ui.Form(c, func() {
					ui.Field(c, a.t("label.cardUuid"), func() {
						ui.TextInput(c, &a.newCard).Placeholder(a.t("label.cardHint"))
					})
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
			ui.Text(c, a.t("dialog.addServer")).Bold()
			ui.Form(c, func() {
				ui.Field(c, a.t("label.name"), func() { ui.TextInput(c, &a.serverName) })
				ui.Field(c, a.t("label.url"), func() { ui.TextInput(c, &a.serverURL).Placeholder(a.t("label.urlHint")) })
			})
			ui.Row(c).Gap(8).Children(func() {
				if ui.Button(c, a.t("button.cancel")).Clicked() {
					a.showServer = false
				}
				if ui.PrimaryButton(c, a.t("button.addAction")).Clicked() {
					if err := a.Core.AddServer(a.serverName, a.serverURL); err != nil {
						c.Toast(err.Error())
					} else {
						a.serverName, a.serverURL = "", ""
						a.showServer = false
					}
				}
			})
		})
	}
	if a.showImport {
		ui.Modal(c, &a.showImport, func() {
			ui.Column(c).Gap(10).Children(func() {
				ui.Text(c, a.t("dialog.import")).Bold()
				ui.Form(c, func() {
					ui.Field(c, a.t("label.importHint"), func() {
						ui.TextInput(c, &a.importPath).Placeholder(a.t("label.importHint"))
					})
				})
				ui.Row(c).Gap(8).Children(func() {
					if ui.Button(c, a.t("button.cancel")).Clicked() {
						a.showImport = false
					}
					if ui.PrimaryButton(c, a.t("button.importAll")).Clicked() {
						b, err := readFile(a.importPath)
						if err != nil {
							c.Toast(err.Error())
						} else {
							switch a.importKind {
							case "identity":
								err = a.Core.ImportIdentity(b)
							case "contacts":
								err = a.Core.ImportContacts(b)
							default:
								err = a.Core.ImportAll(b)
							}
							if err != nil {
								c.Toast(err.Error())
							} else {
								a.importPath = ""
								a.showImport = false
								c.Toast(a.t("toast.imported"))
							}
						}
					}
				})
			})
		})
	}
	if a.remarkInbox != "" {
		open := true
		ui.Modal(c, &open, func() {
			ui.Column(c).Gap(10).Children(func() {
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

func selectedInboxes(m map[string]bool) []string {
	out := []string{}
	for inbox, on := range m {
		if on {
			out = append(out, inbox)
		}
	}
	return out
}

func contains(items []string, value string) bool {
	for _, item := range items {
		if item == value {
			return true
		}
	}
	return false
}
