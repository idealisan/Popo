package core

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"sync"
)

// Store persists the identity and all local chat data as JSON files in the
// user's application data directory. No database and no CGO are involved.
type Store struct {
	Dir     string
	mu      sync.Mutex
	Profile *Profile
	Data    Data
}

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

	dataPath := filepath.Join(dir, "data.json")
	b, err = os.ReadFile(dataPath)
	if err == nil {
		var d Data
		if err := json.Unmarshal(b, &d); err != nil {
			return nil, fmt.Errorf("parse data: %w", err)
		}
		s.Data = normalizeData(d)
	} else if !os.IsNotExist(err) {
		return nil, err
	} else {
		s.Data = newData()
	}
	return s, nil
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

func (s *Store) SaveProfile(p *Profile) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.Profile = p
	b, err := json.MarshalIndent(p, "", "  ")
	if err != nil {
		return err
	}
	return writeAtomic(filepath.Join(s.Dir, "profile.json"), b)
}

func (s *Store) SaveData(d Data) error {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.Data = d
	b, err := json.MarshalIndent(d, "", "  ")
	if err != nil {
		return err
	}
	return writeAtomic(filepath.Join(s.Dir, "data.json"), b)
}

func writeAtomic(path string, b []byte) error {
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}
