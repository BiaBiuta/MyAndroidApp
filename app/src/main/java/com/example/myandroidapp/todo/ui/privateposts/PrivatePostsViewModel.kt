package com.example.myandroidapp.todo.ui.privateposts

import com.example.myandroidapp.core.logging.SafeLog
import com.example.myandroidapp.core.isoNow
import com.example.myandroidapp.todo.ui.post.PostViewModel
import com.example.myandroidapp.todo.data.Location
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.myandroidapp.MyApplication
import com.example.myandroidapp.auth.data.local.AuthProvider
import kotlinx.coroutines.delay
import com.example.myandroidapp.core.PasswordHasher
import com.example.myandroidapp.core.data.UserPreferencesRepository
import com.example.myandroidapp.todo.data.Post
import com.example.myandroidapp.todo.data.PostRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Sectiunea privata. ViewModel-ul traieste cat timp ecranul e in back stack:
 * cand utilizatorul iese din sectiune, se distruge, deci la urmatoarea intrare
 * se cere din nou autentificarea (amprenta sau e-mail + parola).
 */
class PrivatePostsViewModel(
    private val postRepository: PostRepository,
    private val userPreferencesRepository: UserPreferencesRepository
) : ViewModel() {

    var unlocked by mutableStateOf(false)
        private set
    var verifying by mutableStateOf(false)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    /**
     * Metoda de autentificare a sesiunii (AuthProvider). Conturile Google / Apple nu au parola,
     * deci varianta de rezerva e reconfirmarea contului la furnizor (simulata: adresa contului).
     */
    var sessionProvider by mutableStateOf(AuthProvider.EMAIL)
        private set

    val usesPassword: Boolean
        get() = sessionProvider == AuthProvider.EMAIL

    init {
        viewModelScope.launch {
            sessionProvider = userPreferencesRepository.userPreferencesStream.first().provider
        }
    }

    /** Doar postarile private ale utilizatorului logat acum. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val privatePosts: Flow<List<Post>> = userPreferencesRepository.userPreferencesStream
        .map { it.ownerKey }
        .distinctUntilChanged()
        .flatMapLatest { ownerKey ->
            if (ownerKey.isEmpty()) flowOf(emptyList())
            else postRepository.privateItemStream(ownerKey)
        }

    // ---------------------------------------------------------------------------
    // Detalii si editare: raman IN seif (decriptate doar aici, salvate doar pe telefon, criptat).
    // Ecranele obisnuite de detalii / editare nu sunt folosite: ar citi textul criptat din baza
    // de date si, la salvare, ar trimite postarea la server.
    // ---------------------------------------------------------------------------

    /** Postarea deschisa (null = lista). */
    var openedId by mutableStateOf<String?>(null)
        private set

    /** Formularul de editare (null = nu se editeaza). */
    var draft by mutableStateOf<PrivateDraft?>(null)
        private set
    private var editedPost: Post? = null

    var message by mutableStateOf<String?>(null)
        private set

    fun open(id: String) {
        openedId = id
    }

    fun closeDetail() {
        openedId = null
    }

    fun consumeMessage() {
        message = null
    }

    fun startEdit(post: Post) {
        editedPost = post
        draft = PrivateDraft(
            title = post.title,
            description = post.description,
            photos = post.allPhotos,
            rating = post.rating,
            visitDate = post.visit_date,
            place = post.place,
            location = post.location
        )
    }

    fun cancelEdit() {
        draft = null
        editedPost = null
    }

    /** Ceva din formular difera de postarea salvata (pentru confirmarea la iesire). */
    val hasChanges: Boolean
        get() {
            val d = draft ?: return false
            val p = editedPost ?: return false
            return d.title != p.title || d.description != p.description || d.photos != p.allPhotos ||
                    d.rating != p.rating || d.visitDate != p.visit_date || d.place != p.place || d.location != p.location
        }

    fun updateDraft(change: (PrivateDraft) -> PrivateDraft) {
        draft = draft?.let(change)?.copy(error = null)
    }

    /** Eroare de la alegerea pozelor (ex. prea multe), afisata in formular. */
    fun onPhotoError(text: String) {
        draft = draft?.copy(error = text)
    }

    fun saveEdit() {
        val d = draft ?: return
        val original = editedPost ?: return
        val error = when {
            d.title.isBlank() && d.description.isBlank() && d.photos.isEmpty() ->
                "Adaugă un titlu, câteva impresii sau o poză."
            d.title.length > PostViewModel.MAX_TITLE -> "Titlul poate avea cel mult ${PostViewModel.MAX_TITLE} caractere."
            d.description.length > PostViewModel.MAX_DESCRIPTION ->
                "Textul poate avea cel mult ${PostViewModel.MAX_DESCRIPTION} caractere."
            else -> null
        }
        if (error != null) {
            draft = d.copy(error = error)
            return
        }
        viewModelScope.launch {
            draft = d.copy(saving = true)
            try {
                // aceeasi postare (acelasi id "private-..."): savePrivate o rescrie, criptata, doar local
                postRepository.savePrivate(
                    original.withPhotos(d.photos).copy(
                        title = d.title.trim(),
                        description = d.description.trim(),
                        rating = d.rating,
                        visit_date = d.visitDate,
                        place = d.place,
                        location = d.location,
                        updated_at = isoNow()
                    )
                )
                draft = null
                editedPost = null
                message = "Postarea privată a fost salvată."
            } catch (e: Exception) {
                SafeLog.w("PrivatePostsViewModel", "salvare esuata", e)
                draft = d.copy(saving = false, error = "Postarea nu a putut fi salvată. Încearcă din nou.")
            }
        }
    }

    fun delete(post: Post) {
        viewModelScope.launch {
            postRepository.deletePrivate(post.id)
            openedId = null
            message = "Postarea privată a fost ștearsă."
        }
    }

    fun onBiometricSuccess() {
        viewModelScope.launch {
            // Vizitatorul anonim (sau nicio sesiune) nu are sectiune privata
            val prefs = userPreferencesRepository.userPreferencesStream.first()
            if (prefs.token.isEmpty() || prefs.provider == AuthProvider.ANONYMOUS) {
                errorMessage = NO_ACCOUNT_MESSAGE
            } else {
                errorMessage = null
                unlocked = true
            }
        }
    }

    fun showError(message: String) {
        errorMessage = message
    }

    /** E-mail-ul trebuie sa fie al sesiunii curente, iar parola sa corespunda hash-ului salvat. */
    fun verifyCredentials(email: String, password: String) {
        if (email.isBlank() || (usesPassword && password.isBlank())) {
            errorMessage = if (usesPassword) "Introduceți e-mailul și parola." else "Introduceți adresa contului."
            return
        }
        viewModelScope.launch {
            verifying = true
            errorMessage = null
            val prefs = userPreferencesRepository.userPreferencesStream.first()
            val ok = when {
                prefs.token.isEmpty() || prefs.provider == AuthProvider.ANONYMOUS -> {
                    errorMessage = NO_ACCOUNT_MESSAGE
                    false
                }
                // Google / Apple: reconfirmarea contului la furnizor (simulata) = aceeasi adresa
                prefs.provider == AuthProvider.GOOGLE || prefs.provider == AuthProvider.APPLE -> {
                    delay(500)
                    val same = email.trim().equals(prefs.email, ignoreCase = true)
                    if (!same) errorMessage = "Contul ${AuthProvider.label(prefs.provider)} nu corespunde sesiunii curente."
                    same
                }
                prefs.passwordHash.isEmpty() -> {
                    errorMessage = "Parola nu poate fi verificată pentru această sesiune. " +
                            "Deconectați-vă și conectați-vă din nou cu e-mail și parolă."
                    false
                }
                !email.trim().equals(prefs.email, ignoreCase = true) -> {
                    errorMessage = "E-mail sau parolă incorecte."
                    false
                }
                else -> {
                    val match = withContext(Dispatchers.Default) {
                        PasswordHasher.verify(password, prefs.passwordHash)
                    }
                    if (!match) errorMessage = "E-mail sau parolă incorecte."
                    match
                }
            }
            verifying = false
            if (ok) unlocked = true
        }
    }

    companion object {
        private const val NO_ACCOUNT_MESSAGE =
            "Secțiunea privată este disponibilă doar utilizatorilor cu cont (nu vizitatorilor anonimi)."

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app =
                    (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as MyApplication)
                PrivatePostsViewModel(
                    app.container.postRepository,
                    app.container.userPreferencesRepository
                )
            }
        }
    }
}

/** Formularul de editare al unei postari private (aceleasi campuri ca la creare, fara calatorie / ciorna). */
data class PrivateDraft(
    val title: String = "",
    val description: String = "",
    val photos: List<String> = emptyList(),
    val rating: Int = 0,
    val visitDate: Long = 0L,
    val place: String = "",
    val location: Location = Location(),
    val saving: Boolean = false,
    val error: String? = null
)
