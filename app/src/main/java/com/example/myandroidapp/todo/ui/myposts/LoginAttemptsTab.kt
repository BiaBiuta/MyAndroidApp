package com.example.myandroidapp.todo.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.myandroidapp.todo.data.remote.IpAttempts
import com.example.myandroidapp.todo.data.remote.LoginAttempts
import kotlinx.coroutines.delay

/**
 * Tab-ul "IP-uri" din Administrare: ce vede serverul cand cineva ghiceste parole.
 * Lista se reincarca singura la 3 secunde, ca in demo sa se vada atacul "in direct".
 */
@Composable
fun LoginAttemptsTab(
    attempts: LoginAttempts?,
    error: String?,
    enabled: Boolean,
    onRefresh: () -> Unit,
    onUnblock: (String) -> Unit
) {
    // se reincarca la 3 s; si cand aplicatia se crede offline incercam (cererea spune singura daca nu merge)
    LaunchedEffect(Unit) {
        while (true) {
            onRefresh()
            delay(REFRESH_MS)
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Încercări de login pe IP", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (attempts == null) "Datele vin de pe server; nu sunt disponibile acum."
                    else "După ${attempts.maxAttempts} parole greșite în ${attempts.windowMinutes} min (pe orice conturi), adresa e blocată.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onRefresh) { Text("Actualizează") }
        }
        if (error != null) {
            Text(
                error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }

        val ips = attempts?.ips.orEmpty()
        if (attempts != null && ips.isEmpty()) {
            Text(
                "Nicio încercare greșită. Totul e liniștit.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 24.dp).align(Alignment.CenterHorizontally)
            )
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ips, key = { it.ip }) { ip -> IpCard(ip, enabled, onUnblock) }
        }
    }
}

@Composable
private fun IpCard(ip: IpAttempts, enabled: Boolean, onUnblock: (String) -> Unit) {
    val blocked = ip.lockedSeconds > 0
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = if (blocked) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        else CardDefaults.cardColors()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ip.ip, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text(
                    when {
                        blocked -> "BLOCAT ${ip.lockedSeconds} s"
                        ip.failures == 0 && ip.lockouts > 0 -> "deblocat (a fost blocat)"
                        else -> "${ip.failures}/${ip.maxAttempts} greșeli"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (blocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            // bara: cat de aproape e adresa de blocare
            LinearProgressIndicator(
                progress = { if (blocked) 1f else ip.failures.toFloat() / ip.maxAttempts.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth(),
                color = if (blocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Blocată de ${ip.lockouts} ori · ultima greșeală: ${ip.lastFailure.take(19).replace('T', ' ')} (UTC)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (blocked) {
                OutlinedButton(onClick = { onUnblock(ip.ip) }, enabled = enabled, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Deblochează")
                }
            }
        }
    }
}

private const val REFRESH_MS = 3_000L
