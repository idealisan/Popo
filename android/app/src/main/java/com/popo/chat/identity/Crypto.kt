package com.popo.chat.identity

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * Crypto helpers matching the web app:
 *  - RSA-OAEP 2048 with SHA-256 hash AND SHA-256 MGF1 (matches WebCrypto RSA-OAEP/SHA-256).
 *  - fingerprint = first 6 hex chars of SHA-256(inboxUuid), uppercase.
 *  - PEM export/import (PKCS8 private, SPKI public) compatible with the browser.
 */
object Crypto {
    private const val OAEP = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
    private val OAEP_PARAMS = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)

    fun generateKeyPair(): KeyPair {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(2048)
        return gen.generateKeyPair()
    }

    fun exportPublicKeyPem(pub: PublicKey): String =
        pemEncode("PUBLIC KEY", pub.encoded)

    fun exportPrivateKeyPem(priv: PrivateKey): String =
        pemEncode("PRIVATE KEY", priv.encoded)

    fun importPublicKey(pem: String): PublicKey {
        val b64 = pem.replace("-----BEGIN PUBLIC KEY-----", "")
            .replace("-----END PUBLIC KEY-----", "")
            .replace("\n", "")
        val spec = X509EncodedKeySpec(Base64.getDecoder().decode(b64))
        return KeyFactory.getInstance("RSA").generatePublic(spec)
    }

    fun importPrivateKey(pem: String): PrivateKey {
        val b64 = pem.replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("\n", "")
        val spec = PKCS8EncodedKeySpec(Base64.getDecoder().decode(b64))
        return KeyFactory.getInstance("RSA").generatePrivate(spec)
    }

    /** Encrypt seed with recipient's public key (RSA-OAEP SHA-256/MGF1-SHA-256). */
    fun encryptWithPublicKey(pub: PublicKey, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(OAEP)
        cipher.init(Cipher.ENCRYPT_MODE, pub, OAEP_PARAMS)
        return cipher.doFinal(data)
    }

    /** Decrypt seed with our private key. */
    fun decryptWithPrivateKey(priv: PrivateKey, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(OAEP)
        cipher.init(Cipher.DECRYPT_MODE, priv, OAEP_PARAMS)
        return cipher.doFinal(data)
    }

    fun sha256Hex(input: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        return digest.digest(input).joinToString("") { "%02x".format(it) }
    }

    fun fingerprint(inboxUuid: String): String =
        sha256Hex(inboxUuid.toByteArray(Charsets.UTF_8)).take(6).uppercase()

    private fun pemEncode(type: String, bytes: ByteArray): String {
        val b64 = Base64.getEncoder().encodeToString(bytes)
        val lines = b64.chunked(64).joinToString("\n")
        return "-----BEGIN $type-----\n$lines\n-----END $type-----"
    }
}
