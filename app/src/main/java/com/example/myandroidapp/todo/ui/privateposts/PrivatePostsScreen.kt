package com.example.myandroidapp.todo.ui.privateposts

import com.example.myandroidapp.todo.data.backup.VaultBackup
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FileDownload
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.biometric.BiometricManager
import com.example.myandroidapp.auth.data.local.AuthProvider
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.myandroidapp.auth.findFragmentActivity
import com.example.myandroidapp.todo.ui.posts.PostList

/**
 * Sectiunea privata: chiar daca utilizatorul e logat, cere din nou autentificare
 * (amprenta sau e-mail + parola) la fiecare intrare. Dupa deblocare arata doar
 * postarile private ale utilizatorului curent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivatePostsScreen(
    onBack: () -> Unit,
    onAddPrivatePost: () -> Unit,
    // adminul nu publica postari (nici private)
    canAddPost: Boolean = true
) {
    val viewModel = viewModel<PrivatePostsViewModel>(factory = PrivatePostsViewModel.Factory)
    val posts by viewModel.privatePosts.collectAsStateWithLifecycle(initialValue = emptyList())
    // postarea deschisa, luata din lista decriptata (se actualizeaza singura dupa editare)
    val opened = viewModel.openedId?.let { id -> posts.firstOrNull { it.id == id } }
    val draft = viewModel.draft
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    LaunchedEffect(viewModel.message) {
        viewModel.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    // Inapoi merge pas cu pas: editare -> detalii -> lista -> iesire din seif
    val goBack: () -> Unit = {
        when {
            draft != null -> if (viewModel.hasChanges) confirmDiscard = true else viewModel.cancelEdit()
            opened != null -> viewModel.closeDetail()
            else -> onBack()
        }
    }
    androidx.activity.compose.BackHandler(enabled = viewModel.unlocked && (draft != null || opened != null)) { goBack() }

    // ----- Backup criptat -----
    // null = niciun dialog, "export" / "import" = dialogul de parola deschis
    var backupDialog by remember { mutableStateOf<String?>(null) }
    var exportPassword by remember { mutableStateOf<CharArray?>(null) }
    var importFile by remember { mutableStateOf<android.net.Uri?>(null) }

    // Export: 1) parola  2) utilizatorul alege unde se salveaza fisierul  3) criptare si scriere
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = exportPassword
        exportPassword = null
        if (uri != null && password != null) viewModel.exportVault(uri, password) else password?.fill(' ')
    }
    // Import: 1) utilizatorul alege fisierul  2) parola  3) decriptare si salvare in seif
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importFile = uri
            backupDialog = "import"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            draft != null -> "Editează postarea privată"
                            opened != null -> opened.title.ifBlank { "Postare privată" }
                            else -> "Postări private"
                        },
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = goBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Înapoi")
                    }
                },
                actions = {
                    // in lista: exporta / importa backup-ul criptat al seifului
                    if (viewModel.unlocked && opened == null && draft == null) {
                        IconButton(
                            onClick = { backupDialog = "export" },
                            enabled = posts.isNotEmpty() && !viewModel.backupBusy
                        ) {
                            Icon(Icons.Default.FileUpload, contentDescription = "Exportă seiful (fișier criptat)")
                        }
                        IconButton(
                            onClick = { importLauncher.launch(arrayOf("*/*")) },
                            enabled = !viewModel.backupBusy
                        ) {
                            Icon(Icons.Default.FileDownload, contentDescription = "Importă un backup")
                        }
                    }
                    if (viewModel.unlocked && opened != null && draft == null) {
                        IconButton(onClick = { viewModel.startEdit(opened) }) {
                            Icon(Icons.Default.Edit, contentDescription = "Editează postarea")
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Default.Delete, contentDescription = "Șterge postarea")
                        }
                    }
                }
            )
        },
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
        floatingActionButton = {
            if (viewModel.unlocked && canAddPost && opened == null && draft == null) {
                FloatingActionButton(onClick = onAddPrivatePost) {
                    Icon(Icons.Default.Add, contentDescription = "Adaugă postare privată")
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            when {
                !viewModel.unlocked -> PrivateLockContent(viewModel)
                draft != null -> PrivatePostEditForm(
                    draft = draft,
                    onChange = viewModel::updateDraft,
                    onPhotoError = viewModel::onPhotoError,
                    onSave = viewModel::saveEdit,
                    onCancel = goBack,
                    modifier = Modifier.fillMaxSize()
                )
                opened != null -> PrivatePostDetail(post = opened, modifier = Modifier.fillMaxSize())
                posts.isEmpty() -> Text(
                    text = if (canAddPost) "Nu ai încă postări private.\nApasă + ca să adaugi una."
                    else "Nu ai postări private.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center)
                )
                else -> PostList(
                    posts = posts,
                    // apasarea pe o postare deschide detaliile, tot in seif
                    onPostClick = viewModel::open,
                    modifier = Modifier.fillMaxSize()
                )
            }
            // criptarea cu PBKDF2 dureaza ~1 secunda
            if (viewModel.backupBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
    }

    when (backupDialog) {
        "export" -> BackupPasswordDialog(
            export = true,
            onDismiss = { backupDialog = null },
            onConfirm = { password ->
                backupDialog = null
                exportPassword = password
                val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                exportLauncher.launch("wanderlog-seif-$today.${VaultBackup.FILE_EXTENSION}")
            }
        )
        "import" -> BackupPasswordDialog(
            export = false,
            onDismiss = {
                backupDialog = null
                importFile = null
            },
            onConfirm = { password ->
                backupDialog = null
                importFile?.let { viewModel.importVault(it, password) }
                importFile = null
            }
        )
    }

    if (confirmDelete && opened != null) {
        DeletePrivatePostDialog(
            post = opened,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                viewModel.delete(opened)
            }
        )
    }
    if (confirmDiscard) {
        com.example.myandroidapp.todo.ui.post.DiscardChangesDialog(
            onKeepEditing = { confirmDiscard = false },
            onDiscard = {
                confirmDiscard = false
                viewModel.cancelEdit()
            }
        )
    }
}

@Composable
private fun PrivateLockContent(viewModel: PrivatePostsViewModel) {
    val context = LocalContext.current
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    val biometricAvailable = remember(context) {
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS
    }

    fun launchBiometric() {
        val activity = context.findFragmentActivity()
        if (activity == null || !biometricAvailable) {
            viewModel.showError("Amprenta nu este disponibilă. Folosiți e-mail și parola.")
            return
        }
        val prompt = BiometricPrompt(
            activity,
            ContextCompat.getMainExecutor(context),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    viewModel.onBiometricSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                        errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_CANCELED
                    ) {
                        viewModel.showError(errString.toString())
                    }
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Secțiune privată")
            .setSubtitle("Confirmați identitatea pentru a vedea postările private")
            .setNegativeButtonText(
                if (viewModel.usesPassword) "Folosește e-mail și parola"
                else "Confirmă contul ${AuthProvider.label(viewModel.sessionProvider)}"
            )
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        prompt.authenticate(info)
    }

    // La intrarea in sectiune ridicam direct sheet-ul de amprenta (daca exista)
    LaunchedEffect(Unit) {
        if (biometricAvailable) launchBiometric()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp)
        )
        Text(
            "Secțiune privată",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            "Confirmați că sunteți dumneavoastră pentru a vedea postările private.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (biometricAvailable) {
            Button(
                onClick = { launchBiometric() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.Fingerprint, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Deblochează cu amprenta")
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
        }

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Adresă de e-mail") },
            leadingIcon = { Icon(Icons.Default.Email, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        )
        // Conturile Google / Apple nu au parola in aplicatie: se reconfirma contul la furnizor
        if (viewModel.usesPassword) {
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Parolă") },
                leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
        }

        viewModel.errorMessage?.let {
            Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }

        OutlinedButton(
            onClick = { viewModel.verifyCredentials(email, password) },
            enabled = !viewModel.verifying,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(12.dp)
        ) {
            if (viewModel.verifying) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            } else {
                Text(
                    if (viewModel.usesPassword) "Deblochează cu e-mail și parolă"
                    else "Confirmă contul ${AuthProvider.label(viewModel.sessionProvider)}"
                )
            }
        }
    }
}
