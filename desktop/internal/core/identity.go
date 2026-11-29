package core

import (
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/hex"
	"encoding/pem"
	"errors"
	"fmt"
	"strings"
	"time"
)

// NewUUID returns a lowercase RFC 4122 version 4 UUID without braces.
func NewUUID() (string, error) {
	b := make([]byte, 16)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	b[6] = (b[6] & 0x0f) | 0x40
	b[8] = (b[8] & 0x3f) | 0x80
	return fmt.Sprintf("%x-%x-%x-%x-%x", b[:4], b[4:6], b[6:8], b[8:10], b[10:]), nil
}

// Fingerprint is the first six uppercase hex digits of SHA-256(inboxUuid).
func Fingerprint(inbox string) string {
	sum := sha256.Sum256([]byte(inbox))
	return strings.ToUpper(hex.EncodeToString(sum[:])[:6])
}

// ValidateNickname applies the same rule as web identity.js.
func ValidateNickname(name string) error {
	name = strings.TrimSpace(name)
	n := len([]rune(name))
	if n < 2 || n > 20 {
		return errors.New("nickname must be 2-20 characters")
	}
	if strings.ContainsAny(name, `<>&"'/\\`) {
		return errors.New("nickname contains a forbidden character")
	}
	return nil
}

// NewProfile generates a complete web-compatible identity with RSA-2048 keys.
func NewProfile(nickname string) (*Profile, error) {
	if err := ValidateNickname(nickname); err != nil {
		return nil, err
	}
	inbox, err := NewUUID()
	if err != nil {
		return nil, err
	}
	card, err := NewUUID()
	if err != nil {
		return nil, err
	}
	client, err := NewUUID()
	if err != nil {
		return nil, err
	}
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		return nil, err
	}
	pubDER, err := x509.MarshalPKIXPublicKey(&key.PublicKey)
	if err != nil {
		return nil, err
	}
	privDER, err := x509.MarshalPKCS8PrivateKey(key)
	if err != nil {
		return nil, err
	}
	return &Profile{
		Version:    "1.0",
		Nickname:   strings.TrimSpace(nickname),
		Tag:        Fingerprint("inbox_" + inbox),
		InboxUUID:  "inbox_" + inbox,
		CardUUID:   "card_" + card,
		ClientID:   "client_" + client,
		PublicKey:  string(pem.EncodeToMemory(&pem.Block{Type: "PUBLIC KEY", Bytes: pubDER})),
		PrivateKey: string(pem.EncodeToMemory(&pem.Block{Type: "PRIVATE KEY", Bytes: privDER})),
		CreatedAt:  time.Now().UnixMilli(),
	}, nil
}

func (p *Profile) Normalize() error {
	if p.InboxUUID == "" || p.CardUUID == "" || p.ClientID == "" {
		return errors.New("identity is missing inboxUuid, cardUuid or clientId")
	}
	p.Tag = Fingerprint(p.InboxUUID)
	if p.Version == "" {
		p.Version = "1.0"
	}
	if p.Nickname == "" {
		p.Nickname = "ImportedUser"
	}
	if p.CreatedAt == 0 {
		p.CreatedAt = time.Now().UnixMilli()
	}
	if p.PublicKey == "" || p.PrivateKey == "" {
		key, err := rsa.GenerateKey(rand.Reader, 2048)
		if err != nil {
			return err
		}
		pubDER, err := x509.MarshalPKIXPublicKey(&key.PublicKey)
		if err != nil {
			return err
		}
		privDER, err := x509.MarshalPKCS8PrivateKey(key)
		if err != nil {
			return err
		}
		p.PublicKey = string(pem.EncodeToMemory(&pem.Block{Type: "PUBLIC KEY", Bytes: pubDER}))
		p.PrivateKey = string(pem.EncodeToMemory(&pem.Block{Type: "PRIVATE KEY", Bytes: privDER}))
	}
	return nil
}

func ParsePublicKey(pemText string) (*rsa.PublicKey, error) {
	block, _ := pem.Decode([]byte(pemText))
	if block == nil {
		return nil, errors.New("invalid public key PEM")
	}
	parsed, err := x509.ParsePKIXPublicKey(block.Bytes)
	if err != nil {
		return nil, err
	}
	key, ok := parsed.(*rsa.PublicKey)
	if !ok {
		return nil, errors.New("public key is not RSA")
	}
	return key, nil
}

func ParsePrivateKey(pemText string) (*rsa.PrivateKey, error) {
	block, _ := pem.Decode([]byte(pemText))
	if block == nil {
		return nil, errors.New("invalid private key PEM")
	}
	parsed, err := x509.ParsePKCS8PrivateKey(block.Bytes)
	if err != nil {
		return nil, err
	}
	key, ok := parsed.(*rsa.PrivateKey)
	if !ok {
		return nil, errors.New("private key is not RSA")
	}
	return key, nil
}

// EncryptSeed uses RSA-OAEP with SHA-256 for both the hash and MGF1, matching
// WebCrypto and the Android client.
func EncryptSeed(pubPEM string, seed []byte) ([]byte, error) {
	pub, err := ParsePublicKey(pubPEM)
	if err != nil {
		return nil, err
	}
	return rsa.EncryptOAEP(sha256.New(), rand.Reader, pub, seed, nil)
}

func DecryptSeed(privPEM string, ciphertext []byte) ([]byte, error) {
	priv, err := ParsePrivateKey(privPEM)
	if err != nil {
		return nil, err
	}
	return rsa.DecryptOAEP(sha256.New(), rand.Reader, priv, ciphertext, nil)
}

// PairTopic derives chat/pair/<lowercase sha256 hex> from raw seed bytes.
func PairTopic(seed []byte) string {
	sum := sha256.Sum256(seed)
	return "chat/pair/" + hex.EncodeToString(sum[:])
}

func RandomBytes(n int) ([]byte, error) {
	b := make([]byte, n)
	_, err := rand.Read(b)
	return b, err
}

func EncodeSeed(ciphertext []byte) string {
	return base64.StdEncoding.EncodeToString(ciphertext)
}

func DecodeSeed(s string) ([]byte, error) {
	return base64.StdEncoding.DecodeString(s)
}
