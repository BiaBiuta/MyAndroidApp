package com.example.myandroidapp.todo.data.backup

import com.example.myandroidapp.todo.data.backup.VaultBackup.BackupException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test

/** Exportul criptat al seifului: ce trebuie sa reziste si ce trebuie sa refuze. */
class VaultBackupTest {

    private val password = "Seiful#Meu2026".toCharArray()
    private val data = """{"posts":[{"title":"Cheile Turzii","description":"secret"}]}""".toByteArray()

    @Test
    fun `cu parola corecta datele revin exact la fel`() {
        val file = VaultBackup.encrypt(data, password)
        assertArrayEquals(data, VaultBackup.decrypt(file, password))
    }

    @Test
    fun `fisierul nu contine nimic in clar`() {
        val text = String(VaultBackup.encrypt(data, password), Charsets.ISO_8859_1)
        assertFalse(text.contains("Cheile Turzii"))
        assertFalse(text.contains("secret"))
    }

    @Test
    fun `doua exporturi ale acelorasi date arata complet diferit`() {
        // salt si iv noi la fiecare export: nu se poate afla ca doua fisiere au acelasi continut
        val a = VaultBackup.encrypt(data, password)
        val b = VaultBackup.encrypt(data, password)
        assertFalse(a.contentEquals(b))
    }

    @Test
    fun `parola gresita este refuzata`() {
        val file = VaultBackup.encrypt(data, password)
        val e = assertThrows(BackupException::class.java) {
            VaultBackup.decrypt(file, "Seiful#Meu2027".toCharArray())
        }
        assertEquals(VaultBackup.WRONG_PASSWORD_OR_MODIFIED, e.message)
    }

    @Test
    fun `un singur octet modificat in datele criptate este refuzat`() {
        val file = VaultBackup.encrypt(data, password)
        file[file.size - 20] = (file[file.size - 20].toInt() xor 1).toByte()
        val e = assertThrows(BackupException::class.java) { VaultBackup.decrypt(file, password) }
        assertEquals(VaultBackup.WRONG_PASSWORD_OR_MODIFIED, e.message)
    }

    @Test
    fun `un octet modificat in antet (salt) este refuzat`() {
        val file = VaultBackup.encrypt(data, password)
        file[15] = (file[15].toInt() xor 1).toByte() // in salt
        assertThrows(BackupException::class.java) { VaultBackup.decrypt(file, password) }
    }

    @Test
    fun `un fisier taiat este refuzat`() {
        val file = VaultBackup.encrypt(data, password)
        assertThrows(BackupException::class.java) {
            VaultBackup.decrypt(file.copyOf(file.size - 1), password)
        }
    }

    @Test
    fun `un fisier care nu e backup este refuzat cu mesaj clar`() {
        val e = assertThrows(BackupException::class.java) {
            VaultBackup.decrypt("nu sunt un backup, doar un text oarecare".toByteArray(), password)
        }
        assertEquals(VaultBackup.NOT_A_BACKUP, e.message)
    }

    @Test
    fun `un antet falsificat cu repetari uriase este refuzat (nu blocheaza telefonul)`() {
        val file = VaultBackup.encrypt(data, password)
        // repetarile sunt octetii 6..9; 0x7FFFFFFF = peste 2 miliarde
        file[6] = 0x7F; file[7] = -1; file[8] = -1; file[9] = -1
        val e = assertThrows(BackupException::class.java) { VaultBackup.decrypt(file, password) }
        assertEquals(VaultBackup.NOT_A_BACKUP, e.message)
    }
}
