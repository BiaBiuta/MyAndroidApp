package com.example.myandroidapp.todo.data.backup

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Criptarea fisierului de backup al seifului (postarile private exportate).
 *
 * Pasii:
 *  1. Din PAROLA aleasa de utilizator se obtine o cheie AES de 256 de biti (PBKDF2, 310.000 de
 *     repetari, cu un "salt" aleator). Repetarile fac ghicirea parolei foarte lenta.
 *  2. Datele se cripteaza cu AES-GCM. GCM adauga la final o "eticheta" (tag) de 16 octeti:
 *     daca se schimba un singur octet din fisier sau parola e gresita, decriptarea esueaza.
 *  3. Fisierul = ANTET (in clar) + DATE CRIPTATE. Antetul e si el protejat de tag (AAD),
 *     deci nici el nu poate fi modificat fara sa se observe.
 *
 * Formatul fisierului (.wlbackup):
 *   "WLBK" | versiune (1 octet) | algoritm (1 octet) | repetari (4 octeti) | salt (16) | iv (12) | date criptate + tag
 *
 * Nu depinde de Android, ca sa poata fi verificat cu teste unitare (VaultBackupTest).
 */
object VaultBackup {

    const val FILE_EXTENSION = "wlbackup"
    const val MIN_PASSWORD_LENGTH = 8

    const val NOT_A_BACKUP = "Fișierul ales nu este un backup WanderLog."
    const val WRONG_PASSWORD_OR_MODIFIED =
        "Parolă greșită sau fișier modificat. Nu s-a importat nimic."

    private val MAGIC = "WLBK".toByteArray(Charsets.US_ASCII)
    private const val VERSION: Byte = 1
    private const val ALGORITHM_SHA256: Byte = 1
    private const val ALGORITHM_SHA1: Byte = 2 // doar pe Android 7, unde SHA256 lipseste pentru PBKDF2
    private const val ITERATIONS = 310_000
    private const val SALT_SIZE = 16
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128
    private const val HEADER_SIZE = 4 + 1 + 1 + 4 + SALT_SIZE + IV_SIZE // 38 de octeti

    /** Eroare cu mesaj pentru utilizator. */
    class BackupException(message: String) : Exception(message)

    /** Cripteaza [data] cu [password]. Rezultatul e continutul fisierului .wlbackup. */
    fun encrypt(data: ByteArray, password: CharArray): ByteArray {
        val algorithm = bestAlgorithm()
        val salt = randomBytes(SALT_SIZE)
        val iv = randomBytes(IV_SIZE)

        val header = ByteBuffer.allocate(HEADER_SIZE)
            .put(MAGIC)
            .put(VERSION)
            .put(algorithm)
            .putInt(ITERATIONS)
            .put(salt)
            .put(iv)
            .array()

        val key = deriveKey(password, salt, algorithm, ITERATIONS)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(header) // antetul e verificat odata cu datele
        return header + cipher.doFinal(data)
    }

    /**
     * Decripteaza un fisier .wlbackup. Arunca [BackupException] daca nu e un backup, daca parola e
     * gresita sau daca fisierul a fost modificat (GCM nu spune care dintre ultimele doua: intentionat,
     * ca un atacator sa nu afle nimic).
     */
    fun decrypt(file: ByteArray, password: CharArray): ByteArray {
        if (file.size < HEADER_SIZE + TAG_BITS / 8) throw BackupException(NOT_A_BACKUP)

        val buffer = ByteBuffer.wrap(file)
        val magic = ByteArray(4).also { buffer.get(it) }
        val version = buffer.get()
        val algorithm = buffer.get()
        val iterations = buffer.int
        val salt = ByteArray(SALT_SIZE).also { buffer.get(it) }
        val iv = ByteArray(IV_SIZE).also { buffer.get(it) }

        if (!magic.contentEquals(MAGIC) || version != VERSION) throw BackupException(NOT_A_BACKUP)
        if (algorithm != ALGORITHM_SHA256 && algorithm != ALGORITHM_SHA1) throw BackupException(NOT_A_BACKUP)
        // un fisier fals cu un numar urias de repetari ar bloca telefonul minute in sir
        if (iterations !in 10_000..2_000_000) throw BackupException(NOT_A_BACKUP)

        val header = file.copyOfRange(0, HEADER_SIZE)
        val encrypted = file.copyOfRange(HEADER_SIZE, file.size)
        val key = deriveKey(password, salt, algorithm, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(header)
        return try {
            cipher.doFinal(encrypted)
        } catch (e: AEADBadTagException) {
            throw BackupException(WRONG_PASSWORD_OR_MODIFIED)
        }
    }

    /** Parola -> cheie AES de 256 de biti. */
    private fun deriveKey(password: CharArray, salt: ByteArray, algorithm: Byte, iterations: Int): SecretKeySpec {
        val name = if (algorithm == ALGORITHM_SHA256) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val keyBytes = SecretKeyFactory.getInstance(name).generateSecret(spec).encoded
            return SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun bestAlgorithm(): Byte = try {
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        ALGORITHM_SHA256
    } catch (e: Exception) {
        ALGORITHM_SHA1
    }

    private fun randomBytes(size: Int) = ByteArray(size).also { SecureRandom().nextBytes(it) }
}
