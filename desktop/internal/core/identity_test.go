package core

import (
	"bytes"
	"strings"
	"testing"
)

func TestFingerprint(t *testing.T) {
	got := Fingerprint("inbox_test")
	if len(got) != 6 || got != strings.ToUpper(got) {
		t.Fatalf("fingerprint must be 6 uppercase hex chars, got %q", got)
	}
	if Fingerprint("inbox_test") != got {
		t.Fatal("fingerprint is not stable")
	}
}

func TestValidateNickname(t *testing.T) {
	for _, name := range []string{"Ada", "王小明", "  Ada  "} {
		if err := ValidateNickname(name); err != nil {
			t.Errorf("expected %q to be valid: %v", name, err)
		}
	}
	for _, name := range []string{"", "A", strings.Repeat("x", 21), `bad/name`, `a<b`, `a&b`} {
		if err := ValidateNickname(name); err == nil {
			t.Errorf("expected %q to be invalid", name)
		}
	}
}

func TestProfileKeyRoundTrip(t *testing.T) {
	p, err := NewProfile("Alice")
	if err != nil {
		t.Fatal(err)
	}
	if p.Tag != Fingerprint(p.InboxUUID) {
		t.Fatal("profile tag does not match inbox fingerprint")
	}
	pub, err := ParsePublicKey(p.PublicKey)
	if err != nil {
		t.Fatal(err)
	}
	if pub.N.BitLen() != 2048 {
		t.Fatalf("expected RSA-2048, got %d bits", pub.N.BitLen())
	}
	priv, err := ParsePrivateKey(p.PrivateKey)
	if err != nil {
		t.Fatal(err)
	}
	if priv.N.Cmp(pub.N) != 0 {
		t.Fatal("private/public key mismatch")
	}

	seed, err := RandomBytes(32)
	if err != nil {
		t.Fatal(err)
	}
	cipher, err := EncryptSeed(p.PublicKey, seed)
	if err != nil {
		t.Fatal(err)
	}
	plain, err := DecryptSeed(p.PrivateKey, cipher)
	if err != nil {
		t.Fatal(err)
	}
	if !bytes.Equal(seed, plain) {
		t.Fatal("seed round trip failed")
	}
	if !strings.HasPrefix(PairTopic(seed), "chat/pair/") || len(PairTopic(seed)) != len("chat/pair/")+64 {
		t.Fatalf("unexpected pair topic %q", PairTopic(seed))
	}
}

func TestAbsentPublicKeyIsRejected(t *testing.T) {
	if _, err := ParsePublicKey("not a pem"); err == nil {
		t.Fatal("expected a parse error")
	}
}
