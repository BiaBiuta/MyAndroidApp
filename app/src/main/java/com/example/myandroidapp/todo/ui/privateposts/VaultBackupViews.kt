package com.example.myandroidapp.todo.ui.privateposts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.myandroidapp.todo.data.backup.VaultBackup

/**
 * Dialogul pentru parola backup-ului.
 *  - la EXPORT: parola de doua ori (o greseala de tastare ar face fisierul imposibil de deschis);
 *  - la IMPORT: parola o singura data.
 * Parola NU e parola contului: e aleasa acum si e singura cheie a fisierului.
 */
@Composable
fun BackupPasswordDialog(
    export: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (password: CharArray) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }

    val error = when {
        password.isNotEmpty() && password.length < VaultBackup.MIN_PASSWORD_LENGTH ->
            "Cel puțin ${VaultBackup.MIN_PASSWORD_LENGTH} caractere."
        export && repeat.isNotEmpty() && repeat != password -> "Parolele nu coincid."
        else -> null
    }
    val canConfirm = password.length >= VaultBackup.MIN_PASSWORD_LENGTH && (!export || repeat == password)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (export) "Exportă seiful" else "Importă un backup") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (export) "Postările private (cu poze) se salvează într-un fișier criptat. Alege o parolă: " +
                        "fără ea fișierul nu poate fi deschis, nici de tine, nici de altcineva."
                    else "Scrie parola aleasă la export. Dacă parola e greșită sau fișierul a fost modificat, nu se importă nimic.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Parola backup-ului") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                if (export) {
                    OutlinedTextField(
                        value = repeat,
                        onValueChange = { repeat = it },
                        label = { Text("Repetă parola") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(password.toCharArray()) }, enabled = canConfirm) {
                Text(if (export) "Alege unde salvez" else "Importă")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anulează") } }
    )
}
