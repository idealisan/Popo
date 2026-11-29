package core

import (
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"sync"

	_ "modernc.org/sqlite" // pure Go SQLite driver, no CGO
)

// Store keeps the identity in a small profile.json (needed to know which
// database to open) and everything else in a SQLite database whose filename is
// derived from the identity. Multiple identities can therefore share one data
// directory without sharing messages or contacts.
type Store struct {
	Dir     string
	dbPath  string
	db      *sql.DB
	mu      sync.Mutex
	Profile *Profile
	Data    Data
}

var unsafeFileChars = regexp.MustCompile(`[^a-zA-Z0-9_-]`)

func DefaultDataDir() (string, error) {
	// POPO_DATA_DIR lets us run isolated instances for local testing.
	if dir := os.Getenv("POPO_DATA_DIR"); dir != "" {
		return dir, nil
	}
	base, err := os.UserConfigDir()
	if err != nil {
		return "", err
	}
	return filepath.Join(base, "PopoDesktop"), nil
}

func dbNameFor(p *Profile) string {
	if p == nil || p.InboxUUID == "" {
		return "popo_no-identity.db"
	}
	return "popo_" + unsafeFileChars.ReplaceAllString(p.InboxUUID, "_") + ".db"
}

func OpenStore(dir string) (*Store, error) {
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return nil, fmt.Errorf("create data directory: %w", err)
	}
	s := &Store{Dir: dir}
	profilePath := filepath.Join(dir, "profile.json")
	b, err := os.ReadFile(profilePath)
	if err == nil {
		var p Profile
		if err := json.Unmarshal(b, &p); err != nil {
			return nil, fmt.Errorf("parse profile: %w", err)
		}
		s.Profile = &p
	} else if !os.IsNotExist(err) {
		return nil, err
	}

	if err := s.openDB(); err != nil {
		return nil, err
	}
	empty, err := s.isEmpty()
	if err != nil {
		return nil, err
	}
	if empty {
		legacy := filepath.Join(dir, "data.json")
		if b, err := os.ReadFile(legacy); err == nil {
			var d Data
			if err := json.Unmarshal(b, &d); err != nil {
				return nil, fmt.Errorf("parse legacy data.json: %w", err)
			}
			s.Data = normalizeData(d)
			if err := s.save(s.Data); err != nil {
				return nil, err
			}
		} else {
			s.Data = newData()
			if err := s.save(s.Data); err != nil {
				return nil, err
			}
		}
	} else {
		d, err := s.load()
		if err != nil {
			return nil, err
		}
		s.Data = normalizeData(d)
	}
	return s, nil
}

func (s *Store) openDB() error {
	s.dbPath = filepath.Join(s.Dir, dbNameFor(s.Profile))
	db, err := sql.Open("sqlite", s.dbPath)
	if err != nil {
		return err
	}
	if _, err := db.Exec("PRAGMA journal_mode=WAL"); err != nil {
		db.Close()
		return err
	}
	schema := []string{
		`CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS contacts (inbox_uuid TEXT PRIMARY KEY, data TEXT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS rooms (name TEXT PRIMARY KEY)`,
		`CREATE TABLE IF NOT EXISTS servers (id TEXT PRIMARY KEY, data TEXT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS messages (msg_id TEXT PRIMARY KEY, conversation TEXT NOT NULL, timestamp INTEGER NOT NULL, data TEXT NOT NULL)`,
		`CREATE INDEX IF NOT EXISTS idx_messages_conv ON messages(conversation, timestamp)`,
		`CREATE TABLE IF NOT EXISTS pending (msg_id TEXT PRIMARY KEY, data TEXT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS requests (key TEXT PRIMARY KEY, data TEXT NOT NULL)`,
		`CREATE TABLE IF NOT EXISTS people (kind TEXT NOT NULL, key TEXT NOT NULL, data TEXT NOT NULL, PRIMARY KEY(kind, key))`,
	}
	for _, stmt := range schema {
		if _, err := db.Exec(stmt); err != nil {
			db.Close()
			return err
		}
	}
	if s.db != nil {
		_ = s.db.Close()
	}
	s.db = db
	return nil
}

func (s *Store) isEmpty() (bool, error) {
	var n int
	if err := s.db.QueryRow(`SELECT count(*) FROM meta`).Scan(&n); err != nil {
		return false, err
	}
	return n == 0, nil
}

func (s *Store) Close() error {
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.db != nil {
		return s.db.Close()
	}
	return nil
}

func normalizeData(d Data) Data {
	base := newData()
	if d.Language != "en" && d.Language != "zh" {
		d.Language = base.Language
	}
	if d.Contacts == nil {
		d.Contacts = base.Contacts
	}
	if d.Rooms == nil || len(d.Rooms) == 0 {
		d.Rooms = base.Rooms
	}
	hasDefault := false
	for _, r := range d.Rooms {
		if r == "default" {
			hasDefault = true
		}
	}
	if !hasDefault {
		d.Rooms = append([]string{"default"}, d.Rooms...)
	}
	if d.Unread == nil {
		d.Unread = map[string]int{}
	}
	if len(d.Servers) == 0 {
		d.Servers = base.Servers
	}
	if d.Messages == nil {
		d.Messages = map[string][]Message{}
	}
	if d.Pending == nil {
		d.Pending = []*Pending{}
	}
	if d.Requests == nil {
		d.Requests = map[string]*CardRequest{}
	}
	if d.People.ByCard == nil {
		d.People.ByCard = map[string]PeopleEntry{}
	}
	if d.People.ByInbox == nil {
		d.People.ByInbox = map[string]PeopleEntry{}
	}
	return d
}

func marshalRow(v any) ([]byte, error) { return json.Marshal(v) }

func (s *Store) load() (Data, error) {
	d := newData()
	// The database is the source of truth: clear the defaults from newData
	// before filling from rows, then normalizeData restores them if empty.
	d.Contacts = nil
	d.Rooms = nil
	d.Servers = nil
	d.Messages = map[string][]Message{}
	d.Pending = nil
	d.Requests = map[string]*CardRequest{}
	d.People = PeopleCache{ByCard: map[string]PeopleEntry{}, ByInbox: map[string]PeopleEntry{}}
	rows, err := s.db.Query(`SELECT value FROM meta WHERE key='language'`)
	if err != nil {
		return d, err
	}
	if rows.Next() {
		var lang string
		if err := rows.Scan(&lang); err != nil {
			rows.Close()
			return d, err
		}
		d.Language = lang
	}
	rows.Close()

	scanJSON := func(query string, each func([]byte) error) error {
		r, err := s.db.Query(query)
		if err != nil {
			return err
		}
		defer r.Close()
		for r.Next() {
			var b []byte
			if err := r.Scan(&b); err != nil {
				return err
			}
			if err := each(b); err != nil {
				return err
			}
		}
		return r.Err()
	}

	err = scanJSON(`SELECT data FROM contacts ORDER BY rowid`, func(b []byte) error {
		var c Contact
		if err := json.Unmarshal(b, &c); err != nil {
			return err
		}
		d.Contacts = append(d.Contacts, &c)
		return nil
	})
	if err != nil {
		return d, err
	}
	rr, err := s.db.Query(`SELECT name FROM rooms ORDER BY rowid`)
	if err != nil {
		return d, err
	}
	for rr.Next() {
		var name string
		if err := rr.Scan(&name); err != nil {
			rr.Close()
			return d, err
		}
		d.Rooms = append(d.Rooms, name)
	}
	rr.Close()

	err = scanJSON(`SELECT data FROM servers ORDER BY rowid`, func(b []byte) error {
		var sv Server
		if err := json.Unmarshal(b, &sv); err != nil {
			return err
		}
		d.Servers = append(d.Servers, &sv)
		return nil
	})
	if err != nil {
		return d, err
	}
	err = scanJSON(`SELECT data FROM messages ORDER BY timestamp`, func(b []byte) error {
		var m Message
		if err := json.Unmarshal(b, &m); err != nil {
			return err
		}
		d.Messages[m.Conversation] = append(d.Messages[m.Conversation], m)
		return nil
	})
	if err != nil {
		return d, err
	}
	err = scanJSON(`SELECT data FROM pending ORDER BY rowid`, func(b []byte) error {
		var p Pending
		if err := json.Unmarshal(b, &p); err != nil {
			return err
		}
		d.Pending = append(d.Pending, &p)
		return nil
	})
	if err != nil {
		return d, err
	}
	rq, err := s.db.Query(`SELECT key, data FROM requests ORDER BY rowid`)
	if err != nil {
		return d, err
	}
	for rq.Next() {
		var key string
		var b []byte
		if err := rq.Scan(&key, &b); err != nil {
			rq.Close()
			return d, err
		}
		var r CardRequest
		if err := json.Unmarshal(b, &r); err != nil {
			rq.Close()
			return d, err
		}
		d.Requests[key] = &r
	}
	rq.Close()
	if err != nil {
		return d, err
	}
	err = scanJSON(`SELECT data FROM people ORDER BY rowid`, func(b []byte) error {
		var p PeopleEntry
		if err := json.Unmarshal(b, &p); err != nil {
			return err
		}
		// Reconstruct keys from the entry itself.
		if p.CardUUID != "" {
			d.People.ByCard[p.CardUUID] = p
		}
		if p.InboxUUID != "" {
			d.People.ByInbox[p.InboxUUID] = p
		}
		return nil
	})
	return d, err
}

func (s *Store) save(d Data) error {
	if s.db == nil {
		return errors.New("database not open")
	}
	tx, err := s.db.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, table := range []string{"meta", "contacts", "rooms", "servers", "messages", "pending", "requests", "people"} {
		if _, err := tx.Exec(`DELETE FROM ` + table); err != nil {
			return err
		}
	}
	put := func(query string, args ...any) error {
		_, err := tx.Exec(query, args...)
		return err
	}
	if err := put(`INSERT INTO meta(key,value) VALUES('language',?)`, d.Language); err != nil {
		return err
	}
	for _, c := range d.Contacts {
		b, err := marshalRow(c)
		if err != nil {
			return err
		}
		if err := put(`INSERT INTO contacts(inbox_uuid,data) VALUES(?,?)`, c.InboxUUID, b); err != nil {
			return err
		}
	}
	for _, r := range d.Rooms {
		if err := put(`INSERT INTO rooms(name) VALUES(?)`, r); err != nil {
			return err
		}
	}
	for _, sv := range d.Servers {
		b, err := marshalRow(sv)
		if err != nil {
			return err
		}
		if err := put(`INSERT INTO servers(id,data) VALUES(?,?)`, sv.ID, b); err != nil {
			return err
		}
	}
	keys := make([]string, 0, len(d.Messages))
	for k := range d.Messages {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	for _, k := range keys {
		for _, m := range d.Messages[k] {
			b, err := marshalRow(m)
			if err != nil {
				return err
			}
			if err := put(`INSERT INTO messages(msg_id,conversation,timestamp,data) VALUES(?,?,?,?)`,
				m.MsgID, m.Conversation, m.Timestamp, b); err != nil {
				return err
			}
		}
	}
	for _, p := range d.Pending {
		b, err := marshalRow(p)
		if err != nil {
			return err
		}
		if err := put(`INSERT INTO pending(msg_id,data) VALUES(?,?)`, p.MsgID, b); err != nil {
			return err
		}
	}
	for k, r := range d.Requests {
		b, err := marshalRow(r)
		if err != nil {
			return err
		}
		if err := put(`INSERT INTO requests(key,data) VALUES(?,?)`, k, b); err != nil {
			return err
		}
	}
	for _, p := range d.People.ByCard {
		b, err := marshalRow(p)
		if err != nil {
			return err
		}
		if err := put(`INSERT INTO people(kind,key,data) VALUES('card',?,?)`, p.CardUUID, b); err != nil {
			return err
		}
	}
	for _, p := range d.People.ByInbox {
		b, err := marshalRow(p)
		if err != nil {
			return err
		}
		if err := put(`INSERT INTO people(kind,key,data) VALUES('inbox',?,?)`, p.InboxUUID, b); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// Rebind switches the database after the identity changes (e.g. import).
func (s *Store) Rebind(p *Profile) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.Profile = p
	return s.openDB()
}

func (s *Store) SaveProfile(p *Profile) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.Profile = p
	b, err := json.MarshalIndent(p, "", "  ")
	if err != nil {
		return err
	}
	if err := writeAtomic(filepath.Join(s.Dir, "profile.json"), b); err != nil {
		return err
	}
	if s.db == nil || s.dbPath != filepath.Join(s.Dir, dbNameFor(p)) {
		if err := s.openDB(); err != nil {
			return err
		}
		if empty, err := s.isEmpty(); err == nil && empty {
			if err := s.save(s.Data); err != nil {
				return err
			}
		}
	}
	return nil
}

func (s *Store) DBPath() string { return s.dbPath }

func (s *Store) SaveData(d Data) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.Data = d
	return s.save(d)
}

func writeAtomic(path string, b []byte) error {
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}
