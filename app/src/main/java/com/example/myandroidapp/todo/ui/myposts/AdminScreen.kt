package com.example.myandroidapp.todo.ui.admin

import androidx.compose.material.icons.filled.Search
import com.example.myapplication.network.MyNetworkStatusViewModel
import com.example.myandroidapp.todo.ui.posts.PostComponent
import com.example.myandroidapp.todo.data.remote.ServerStats
import com.example.myandroidapp.todo.data.Post
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalContext
import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.myandroidapp.auth.data.local.UserEntity
import com.example.myandroidapp.auth.data.local.isAdmin
import com.example.myandroidapp.todo.data.local.ReportEntity
import com.example.myandroidapp.todo.data.local.ReportedPost
import com.example.myandroidapp.todo.ui.posts.PostPhoto
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Place
import androidx.compose.foundation.layout.size
import java.text.DateFormat
import java.util.Date

/** Panoul de administrare (doar ADMIN): moderare + gestionare utilizatori. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminScreen(onBack: () -> Unit) {
    val viewModel = viewModel<AdminViewModel>(factory = AdminViewModel.Factory)
    val reported by viewModel.reportedPosts.collectAsStateWithLifecycle(initialValue = emptyList())
    val users by viewModel.users.collectAsStateWithLifecycle(initialValue = emptyList())
    val reportsByPost by viewModel.pendingReportsByPost.collectAsStateWithLifecycle(initialValue = emptyMap())
    val me by viewModel.currentUser.collectAsStateWithLifecycle()
    val posts by viewModel.allPosts.collectAsStateWithLifecycle(initialValue = emptyList())
    // moderarea schimba ce vad toti utilizatorii, deci cere conexiune (dezactivata offline)
    val network = viewModel<MyNetworkStatusViewModel>(
        factory = MyNetworkStatusViewModel.Factory(LocalContext.current.applicationContext as Application)
    )
    val isOnline = network.uiState
    // 0 = Postari (moderare), 1 = Raportari, 2 = Utilizatori, 3 = Teste de securitate
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var postToDelete by remember { mutableStateOf<Post?>(null) }
    // Dialogul de raspuns: postarea + decizia (sterge / ascunde / respinge)
    var answering by remember { mutableStateOf<Pair<ReportedPost, ReportDecision>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel.message) {
        viewModel.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Administrare") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Înapoi")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            // Protectie: daca rolul a fost schimbat intre timp, nu mai aratam nimic
            if (me != null && me?.isAdmin != true) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Nu mai aveți drepturi de administrator.")
                }
                return@Column
            }
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Postări") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = {
                    BadgedBox(badge = { if (reported.isNotEmpty()) Badge { Text("${reported.size}") } }) {
                        Text("Raportări")
                    }
                })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Utilizatori") })
                // aplicatia ataca serverul real si arata cine poate face ce (bonus "Security Testing")
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Teste") })
                // IP-urile care ghicesc parole (limita de login pe IP de pe server)
                Tab(selected = tab == 4, onClick = { tab = 4 }, text = { Text("IP-uri") })
            }
            if (viewModel.busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (!isOnline) {
                Text(
                    "Ești offline: vezi datele salvate, dar acțiunile de moderare sunt dezactivate până revine conexiunea.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.errorContainer)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            when (tab) {
                0 -> ModerationTab(
                    stats = viewModel.stats,
                    posts = posts,
                    enabled = !viewModel.busy && isOnline,
                    onRefresh = viewModel::refreshAll,
                    onToggleHidden = viewModel::toggleHidden,
                    onDelete = { postToDelete = it }
                )
                1 -> ReportedPostsList(
                    reported = reported,
                    reportsByPost = reportsByPost,
                    users = users,
                    enabled = !viewModel.busy && isOnline,
                    onDelete = { answering = it to ReportDecision.DELETE },
                    onHide = { answering = it to ReportDecision.HIDE },
                    onDismiss = { answering = it to ReportDecision.DISMISS }
                )
                2 -> UsersList(
                    users = users,
                    currentUserId = me?.email,
                    enabled = !viewModel.busy && isOnline,
                    onToggleRole = viewModel::toggleRole,
                    onToggleBlocked = viewModel::toggleBlocked
                )
                3 -> com.example.myandroidapp.security.selftest.SecuritySelfTestPanel(enabled = isOnline)
                else -> LoginAttemptsTab(
                    attempts = viewModel.loginAttempts,
                    error = viewModel.loginAttemptsError,
                    enabled = isOnline,
                    onRefresh = viewModel::refreshLoginAttempts,
                    onUnblock = viewModel::unblockIp
                )
            }
        }
    }

    postToDelete?.let { post ->
        AlertDialog(
            onDismissRequest = { postToDelete = null },
            title = { Text("Ștergi postarea?") },
            text = {
                Text(
                    "„${post.title.ifBlank { post.description.take(60) }}” va fi ștearsă pentru toți utilizatorii, " +
                            "iar autorul va primi un mesaj. Dacă vrei doar s-o scoți din feed, folosește „Ascunde”."
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteAsModerator(post)
                    postToDelete = null
                }) { Text("Șterge") }
            },
            dismissButton = { TextButton(onClick = { postToDelete = null }) { Text("Anulează") } }
        )
    }

    answering?.let { (item, decision) ->
        AnswerReportDialog(
            reported = item,
            decision = decision,
            onDismiss = { answering = null },
            onConfirm = { reply, authorMessage ->
                when (decision) {
                    ReportDecision.DELETE -> viewModel.deleteReportedPost(item, reply, authorMessage)
                    ReportDecision.HIDE -> viewModel.hideReportedPost(item, reply, authorMessage)
                    ReportDecision.DISMISS -> viewModel.dismissReports(item, reply)
                }
                answering = null
            }
        )
    }
}

/**
 * Adminul scrie raspunsul pentru cei care au raportat si, la stergere,
 * mesajul pentru autorul postarii.
 */
/** Ce decide adminul pentru o postare raportata. */
private enum class ReportDecision { DELETE, HIDE, DISMISS }

@Composable
private fun AnswerReportDialog(
    reported: ReportedPost,
    decision: ReportDecision,
    onDismiss: () -> Unit,
    onConfirm: (reply: String, authorMessage: String) -> Unit
) {
    // la stergere si la ascundere, autorul primeste si el un mesaj
    val deletePost = decision != ReportDecision.DISMISS
    var reply by rememberSaveable {
        mutableStateOf(
            when (decision) {
                ReportDecision.DELETE -> AdminViewModel.DEFAULT_RESOLVED_REPLY
                ReportDecision.HIDE -> AdminViewModel.DEFAULT_HIDDEN_REPLY
                ReportDecision.DISMISS -> AdminViewModel.DEFAULT_REJECTED_REPLY
            }
        )
    }
    var authorMessage by rememberSaveable {
        mutableStateOf(
            if (decision == ReportDecision.HIDE) AdminViewModel.DEFAULT_HIDDEN_AUTHOR_MESSAGE
            else AdminViewModel.DEFAULT_AUTHOR_MESSAGE
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (decision) {
                    ReportDecision.DELETE -> "Șterge postarea"
                    ReportDecision.HIDE -> "Ascunde postarea"
                    ReportDecision.DISMISS -> "Respinge raportările"
                }
            )
        },
        text = {
            Column {
                Text(
                    when (decision) {
                        ReportDecision.DELETE -> "Postarea va fi eliminată pentru toți, iar raportările marcate ca rezolvate."
                        ReportDecision.HIDE -> "Postarea dispare din feed. Autorul o păstrează (o vede doar el), dar nu o mai poate publica. Doar un administrator o poate reafișa."
                        ReportDecision.DISMISS -> "Postarea rămâne, iar raportările sunt marcate ca respinse."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = reply,
                    onValueChange = { if (it.length <= 300) reply = it },
                    label = { Text("Mesaj pentru cei care au raportat") },
                    supportingText = {
                        Text("${reported.reportCount} utilizatori îl vor vedea în „Raportările mele”.")
                    },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                if (deletePost) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = authorMessage,
                        onValueChange = { if (it.length <= 300) authorMessage = it },
                        label = { Text("Mesaj pentru autorul postării") },
                        supportingText = { Text("Autorul îl va vedea la următoarea intrare în aplicație.") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(reply, authorMessage) },
                enabled = reply.isNotBlank() && (!deletePost || authorMessage.isNotBlank())
            ) {
                Text(
                    when (decision) {
                        ReportDecision.DELETE -> "Șterge și trimite"
                        ReportDecision.HIDE -> "Ascunde și trimite"
                        ReportDecision.DISMISS -> "Respinge și trimite"
                    }
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anulează") } }
    )
}

private fun formatTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(millis))

/**
 * Postarile raportate, afisate complet: autorul, data, textul intreg, poza, locatia,
 * apoi fiecare raportare (cine a raportat, motivul, cand) si actiunile adminului.
 */
@Composable
private fun ReportedPostsList(
    reported: List<ReportedPost>,
    reportsByPost: Map<String, List<ReportEntity>>,
    users: List<UserEntity>,
    enabled: Boolean,
    onDelete: (ReportedPost) -> Unit,
    onHide: (ReportedPost) -> Unit,
    onDismiss: (ReportedPost) -> Unit
) {
    if (reported.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "Nicio postare raportată.\nRaportările utilizatorilor apar aici în timp real.",
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        items(reported, key = { it.post.id }) { item ->
            val post = item.post
            val reports = reportsByPost[post.id].orEmpty()
            // autorul: e-mailul contului care are acest ownerKey, altfel numele de pe postare
            val authorEmail = users.firstOrNull { it.ownerKey == post.user_id }?.email
            val authorName = "${post.user_first_name} ${post.user_last_name}".trim()
            val author = authorEmail ?: authorName.ifBlank { post.user_id.ifBlank { "necunoscut" } }

            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    // Antet: autorul postarii + numarul de raportari
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Postarea lui $author",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (post.created_at.isNotBlank()) {
                                Text(
                                    "Publicată: ${post.created_at.take(16).replace('T', ' ')}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Badge(containerColor = MaterialTheme.colorScheme.error) {
                            Text("${item.reportCount} raportări")
                        }
                    }

                    // Continutul complet al postarii
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = post.description.ifBlank { "(fără descriere)" },
                        style = MaterialTheme.typography.bodyLarge
                    )
                    if (post.displayPhoto.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        PostPhoto(photo = post.displayPhoto)
                    }
                    if (post.location.latitude != 0.0 || post.location.longitude != 0.0) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Place,
                                contentDescription = "Locație",
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "%.4f, %.4f".format(post.location.latitude, post.location.longitude),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Raportarile: cine, de ce, cand
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))
                    Text("Raportări", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (reports.isEmpty()) {
                        Text(
                            "Motive: ${item.reasons.orEmpty()}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    reports.forEach { report ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                Icons.Default.Flag,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp).padding(top = 2.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("„${report.reason}”", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "de ${report.reporterId} · ${formatTime(report.createdAt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { onDismiss(item) }, enabled = enabled) { Text("Respinge") }
                        Spacer(Modifier.width(4.dp))
                        // varianta blanda: scoasa din feed, autorul o pastreaza dar nu o mai poate publica
                        OutlinedButton(onClick = { onHide(item) }, enabled = enabled) {
                            Icon(Icons.Default.VisibilityOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Ascunde")
                        }
                        Spacer(Modifier.width(4.dp))
                        Button(onClick = { onDelete(item) }, enabled = enabled) { Text("Șterge") }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsersList(
    users: List<UserEntity>,
    currentUserId: String?,
    enabled: Boolean,
    onToggleRole: (UserEntity) -> Unit,
    onToggleBlocked: (UserEntity) -> Unit
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        items(users, key = { it.email }) { user ->
            val isMe = user.email == currentUserId
            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                user.email + if (isMe) " (tu)" else "",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                (if (user.isBlocked) "BLOCAT · " else "") +
                                        "Conectare: ${com.example.myandroidapp.auth.data.local.AuthProvider.label(user.provider)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (user.isBlocked) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        AssistChip(
                            onClick = {},
                            label = { Text(if (user.isAdmin) "Admin" else "Utilizator") }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = { onToggleRole(user) }, enabled = enabled) {
                            Text(if (user.isAdmin) "Retrogradează" else "Fă administrator")
                        }
                        if (!isMe) {
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(onClick = { onToggleBlocked(user) }, enabled = enabled) {
                                Text(if (user.isBlocked) "Deblochează" else "Blochează")
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Moderarea postarilor: statisticile de pe server, apoi fiecare postare (inclusiv cele ascunse)
 * cu "Ascunde" / "Reafișează" si "Șterge".
 */
@Composable
private fun ModerationTab(
    stats: ServerStats?,
    posts: List<Post>,
    enabled: Boolean,
    onRefresh: () -> Unit,
    onToggleHidden: (Post) -> Unit,
    onDelete: (Post) -> Unit
) {
    // cautare (titlu, loc, text, autor) si filtru dupa vizibilitate, ca in propunere (ecranul 3)
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var visibility by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) } // 0 toate, 1 vizibile, 2 ascunse
    val words = query.trim().lowercase().split(" ").filter { it.isNotEmpty() }
    val shown = posts.filter { post ->
        (visibility == 0 || (visibility == 1 && !post.hidden) || (visibility == 2 && post.hidden)) &&
                words.all { w ->
                    "${post.title} ${post.place} ${post.description} ${post.user_first_name}".lowercase().contains(w)
                }
    }
    LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        item {
            StatsRow(stats = stats, onRefresh = onRefresh)
        }
        item {
            androidx.compose.material3.OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Caută după titlu, loc sau autor") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Toate (${posts.size})", "Vizibile", "Ascunse (${posts.count { it.hidden }})").forEachIndexed { index, label ->
                    androidx.compose.material3.FilterChip(
                        selected = visibility == index,
                        onClick = { visibility = index },
                        label = { Text(label) }
                    )
                }
            }
        }
        if (shown.isEmpty()) {
            item {
                Text(
                    if (posts.isEmpty()) "Nicio postare de moderat." else "Nicio postare nu se potrivește căutării.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
        }
        items(shown, key = { it.id }) { post ->
            PostComponent(
                dep = post,
                onClick = {},
                actions = {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { onToggleHidden(post) }, enabled = enabled) {
                            Icon(
                                if (post.hidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (post.hidden) "Reafișează" else "Ascunde")
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { onDelete(post) }, enabled = enabled) { Text("Șterge") }
                    }
                }
            )
        }
    }
}

/** Statisticile sistemului (de pe server). */
@Composable
private fun StatsRow(stats: ServerStats?, onRefresh: () -> Unit) {
    Column(modifier = Modifier.padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Statistici", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text("Actualizează") }
        }
        if (stats == null) {
            Text(
                "Statisticile vin de pe server; nu sunt disponibile acum.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            StatCard("Utilizatori activi", "${stats.users.active}", "din ${stats.users.total}", Modifier.weight(1f))
            StatCard("Postări publice", "${stats.posts.active}", "sincronizate", Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            StatCard("Ascunse", "${stats.posts.hidden}", "de moderatori", Modifier.weight(1f))
            StatCard("Ciorne", "${stats.posts.drafts}", "nepublicate", Modifier.weight(1f))
            StatCard("Șterse", "${stats.posts.deletedByModerators}", "de moderatori", Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCard(label: String, value: String, detail: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
