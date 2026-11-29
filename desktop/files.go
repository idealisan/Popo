package main

import (
	"os"
	"path/filepath"

	"github.com/egoist/mygo/ui"
	"github.com/idealisan/Popo/desktop/internal/core"
)

func coreDataDir() (string, error) { return core.DefaultDataDir() }

func (a *Desktop) exportPath(name string) string {
	dir, err := coreDataDir()
	if err != nil {
		return name
	}
	return filepath.Join(dir, name)
}

func (a *Desktop) exportToFile(name string, build func() ([]byte, error), c *ui.Context) {
	b, err := build()
	if err != nil {
		c.Toast(err.Error())
		return
	}
	path := a.exportPath(name)
	if err := writeFile(path, b); err != nil {
		c.Toast(err.Error())
		return
	}
	c.Toast("Saved to " + path)
}

func writeFile(path string, b []byte) error {
	return os.WriteFile(path, b, 0o600)
}

func readFile(path string) ([]byte, error) {
	return os.ReadFile(path)
}
