package io.github.sebytzr16.stockwidget.core.backup

import org.json.JSONObject
import java.nio.CharBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal object BackupEncryption {
    private const val VERSION = 2
    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 600_000
    const val MIN_PASSPHRASE_LENGTH = 15
    private const val MAX_ITERATIONS = 1_000_000
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private val random = SecureRandom()

    fun acceptablePassphrase(passphrase: CharSequence): Boolean {
        // Index scan only: no trim(), so no extra String or copy of the passphrase is created.
        var start = 0
        var end = passphrase.length
        while (start < end && passphrase[start].isWhitespace()) start++
        while (end > start && passphrase[end - 1].isWhitespace()) end--
        return Character.codePointCount(passphrase, start, end) >= MIN_PASSPHRASE_LENGTH
    }

    fun encrypt(plaintext: ByteArray, passphrase: CharArray): ByteArray {
        if (!acceptablePassphrase(CharBuffer.wrap(passphrase))) throw BackupException(BackupProblem.WEAK_PASSPHRASE)
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val base64 = Base64.getEncoder()
        val encodedSalt = base64.encodeToString(salt)
        val cipher = cipher(Cipher.ENCRYPT_MODE, passphrase, salt, iv, ITERATIONS)
        cipher.updateAAD(header(Backup.ENCRYPTED_FORMAT, VERSION, KDF, ITERATIONS, encodedSalt))
        return JSONObject()
            .put("format", Backup.ENCRYPTED_FORMAT)
            .put("v", VERSION)
            .put("kdf", KDF)
            .put("iter", ITERATIONS)
            .put("salt", encodedSalt)
            .put("iv", base64.encodeToString(iv))
            .put("ct", base64.encodeToString(cipher.doFinal(plaintext)))
            .toString().toByteArray(Charsets.UTF_8)
    }

    fun decrypt(envelope: JSONObject, passphrase: CharArray?): ByteArray {
        checkVersion(envelope)
        val format = (envelope.opt("format") as? String)?.takeIf { it == Backup.ENCRYPTED_FORMAT } ?: Backup.invalid()
        val kdf = (envelope.opt("kdf") as? String)?.takeIf { it == KDF } ?: Backup.invalid()
        val iterations = envelope.opt("iter") as? Int ?: Backup.invalid()
        if (iterations !in ITERATIONS..MAX_ITERATIONS) Backup.invalid()
        val encodedSalt = envelope.opt("salt") as? String ?: Backup.invalid()
        val salt = decode(envelope, "salt")
        val iv = decode(envelope, "iv")
        val ciphertext = decode(envelope, "ct")
        if (salt.size != SALT_BYTES || iv.size != IV_BYTES || ciphertext.size < TAG_BITS / 8) Backup.invalid()
        if (passphrase == null || passphrase.isEmpty()) throw BackupException(BackupProblem.AUTHENTICATION)
        return try {
            val cipher = cipher(Cipher.DECRYPT_MODE, passphrase, salt, iv, iterations)
            cipher.updateAAD(header(format, VERSION, kdf, iterations, encodedSalt))
            cipher.doFinal(ciphertext)
        } catch (_: AEADBadTagException) {
            throw BackupException(BackupProblem.AUTHENTICATION)
        }
    }

    fun checkVersion(envelope: JSONObject) = Backup.checkVersion(envelope, "v", VERSION)

    // v2 AAD is UTF-8, with these five fields in order and LF separators.
    private fun header(format: String, version: Int, kdf: String, iterations: Int, salt: String): ByteArray =
        "$format\n$version\n$kdf\n$iterations\n$salt".toByteArray(Charsets.UTF_8)

    private fun cipher(mode: Int, passphrase: CharArray, salt: ByteArray, iv: ByteArray, iterations: Int): Cipher {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        val key = try {
            SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            }
        } finally {
            key.fill(0)
        }
    }

    private fun decode(envelope: JSONObject, key: String): ByteArray = try {
        Base64.getDecoder().decode(envelope.opt(key) as? String ?: Backup.invalid())
    } catch (_: IllegalArgumentException) {
        Backup.invalid()
    }
}
