package com.example.myandroidapp.security.selftest

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.myandroidapp.core.data.remote.Api
import kotlinx.coroutines.launch

/** Starea ecranului: ruleaza / pasul curent / ultimul raport. Supravietuieste rotirii ecranului. */
class SecuritySelfTestViewModel : ViewModel() {
    var running by mutableStateOf(false)
        private set
    var step by mutableStateOf("")
        private set
    var report by mutableStateOf<SelfTestReport?>(null)
        private set

    fun start() {
        if (running) return
        val token = Api.tokenInterceptor.token
        if (token.isNullOrBlank() || token.startsWith("local-")) {
            report = SelfTestReport(
                emptyList(), emptyList(), 0,
                error = "Sesiunea adminului nu e conectată la server. Conectează-te online și încearcă din nou."
            )
            return
        }
        running = true
        report = null
        viewModelScope.launch {
            report = SecuritySelfTest(adminToken = token).execute { step = it }
            running = false
            step = ""
        }
    }
}

/**
 * Tab-ul "Teste" din Administrare: aplicatia ataca serverul real si arata ce s-a intamplat.
 * Doar adminul il vede (AdminScreen e protejat de RoleGuard).
 */
@Composable
fun SecuritySelfTestPanel(enabled: Boolean, modifier: Modifier = Modifier) {
    val viewModel = viewModel<SecuritySelfTestViewModel>()
    val report = viewModel.report

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(shape = RoundedCornerShape(14.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Test de securitate pe serverul real", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    "Aplicația se comportă ca un atacator: creează conturi de test, încearcă fiecare operație cu " +
                        "fiecare rol, falsifică token-ul și trimite date periculoase. La final șterge postările de test " +
                        "și blochează conturile de test (rămân în Utilizatori ca „selftest-…”).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = viewModel::start,
                    enabled = enabled && !viewModel.running,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (viewModel.running) "Rulează…" else "Rulează testele")
                }
                if (!enabled) {
                    Text("Ai nevoie de conexiune la server.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (viewModel.running) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(viewModel.step, style = MaterialTheme.typography.bodyMedium)
        }

        report?.let { ReportView(it) }
    }
}

@Composable
private fun ReportView(report: SelfTestReport) {
    val ok = report.failed == 0 && report.error == null
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (ok) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (ok) Icons.Default.CheckCircle else Icons.Default.Error,
                contentDescription = null,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    when {
                        report.error != null && report.total == 0 -> "Testul nu a putut porni"
                        report.error != null -> "Testul s-a oprit la mijloc"
                        ok -> "Toate cele ${report.total} verificări au trecut"
                        else -> "${report.failed} din ${report.total} verificări au picat"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    report.error ?: "${report.matrix.size} operații × ${Actor.entries.size} roluri + ${report.checks.size} atacuri · " +
                        "%.1f s".format(report.durationMs / 1000.0),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }

    if (report.matrix.isNotEmpty()) {
        Text("Cine poate face ce", style = MaterialTheme.typography.titleMedium)
        Text(
            "Verde = serverul a permis, gri = a refuzat. Roșu = altceva decât era corect.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        MatrixTable(report.matrix)
    }

    if (report.checks.isNotEmpty()) {
        Text("Atacuri și token-uri", style = MaterialTheme.typography.titleMedium)
        Card(shape = RoundedCornerShape(14.dp)) {
            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                report.checks.forEachIndexed { index, check ->
                    if (index > 0) HorizontalDivider()
                    Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Icon(
                            if (check.passed) Icons.Default.CheckCircle else Icons.Default.Error,
                            contentDescription = if (check.passed) "trecut" else "picat",
                            tint = if (check.passed) Allow else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text("${check.group}: ${check.name}", style = MaterialTheme.typography.bodyMedium)
                            Text(check.detail, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

private val Allow = Color(0xFF1A7F37)

@Composable
private fun MatrixTable(rows: List<MatrixRow>) {
    val opWidth = 150.dp
    val cellWidth = 74.dp
    Card(shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.horizontalScroll(rememberScrollState()).padding(8.dp)) {
            Row {
                Text("Operație", modifier = Modifier.width(opWidth), style = MaterialTheme.typography.labelMedium)
                Actor.entries.forEach {
                    Text(it.label, modifier = Modifier.width(cellWidth), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
            rows.forEach { row ->
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(row.op, modifier = Modifier.width(opWidth), style = MaterialTheme.typography.bodySmall)
                    Actor.entries.forEach { actor ->
                        MatrixCell(actual = row.actual[actor], expected = row.expected[actor], width = cellWidth)
                    }
                }
            }
        }
    }
}

@Composable
private fun MatrixCell(actual: Int?, expected: Int?, width: androidx.compose.ui.unit.Dp) {
    val correct = actual == expected
    val allowed = actual != null && actual < 300
    val background = when {
        !correct -> MaterialTheme.colorScheme.errorContainer
        allowed -> Allow.copy(alpha = 0.15f)
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    Box(
        modifier = Modifier
            .width(width)
            .padding(2.dp)
            .background(background, RoundedCornerShape(6.dp))
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                when {
                    actual == null -> "–"
                    allowed -> "permis"
                    else -> "refuzat"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (allowed) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    !correct -> MaterialTheme.colorScheme.onErrorContainer
                    allowed -> Allow
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Text(
                if (correct) "${actual ?: ""}" else "$actual (corect: $expected)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
