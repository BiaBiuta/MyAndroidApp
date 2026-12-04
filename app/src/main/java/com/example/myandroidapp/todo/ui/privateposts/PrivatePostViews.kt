package com.example.myandroidapp.todo.ui.privateposts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.myandroidapp.todo.data.Post
import com.example.myandroidapp.todo.ui.post.GalleryPickerField
import com.example.myandroidapp.todo.ui.post.LocationPickerField
import com.example.myandroidapp.todo.ui.post.PostViewModel
import com.example.myandroidapp.todo.ui.post.RatingField
import com.example.myandroidapp.todo.ui.post.VisitDateField
import com.example.myandroidapp.todo.ui.post.formatVisitDate
import com.example.myandroidapp.todo.ui.post.isSet
import com.example.myandroidapp.todo.ui.posts.PostPhoto
import com.example.myandroidapp.todo.ui.posts.RatingStars
import com.example.myandroidapp.todo.ui.posts.formatPostDate

/**
 * Detaliile unei postari private, in seif: toate pozele, textul complet, locul, nota, data.
 * Fara aprecieri / comentarii / distribuire: postarea nu exista decat pe acest telefon.
 */
@Composable
fun PrivatePostDetail(post: Post, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        val photos = post.allPhotos
        if (photos.isNotEmpty()) {
            val pager = rememberPagerState(pageCount = { photos.size })
            Box {
                HorizontalPager(state = pager) { page ->
                    PostPhoto(photo = photos[page], height = 260.dp)
                }
                if (photos.size > 1) {
                    Surface(
                        color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.75f),
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                    ) {
                        Text(
                            "${pager.currentPage + 1}/${photos.size}",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }

        AssistChip(
            onClick = {},
            label = { Text("Privată · doar pe acest telefon, criptată") },
            leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp)) }
        )

        if (post.title.isNotBlank()) {
            Text(post.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        if (post.place.isNotBlank() || post.location.isSet) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Place, contentDescription = "Locul", modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Text(
                    post.place.ifBlank { "%.5f, %.5f".format(post.location.latitude, post.location.longitude) },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (post.rating > 0) {
                RatingStars(post.rating, size = 18.dp)
                Spacer(Modifier.width(8.dp))
            }
            if (post.visit_date > 0) {
                Text("Vizitat: ${formatVisitDate(post.visit_date)}", style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (post.description.isNotBlank()) {
            Text(post.description, style = MaterialTheme.typography.bodyLarge)
        }
        HorizontalDivider()
        Text(
            buildString {
                if (post.created_at.isNotBlank()) append("Creată: ${formatPostDate(post.created_at)}")
                if (post.updated_at.isNotBlank() && post.updated_at != post.created_at) {
                    if (isNotEmpty()) append(" · ")
                    append("modificată: ${formatPostDate(post.updated_at)}")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Formularul de editare al unei postari private: aceleasi campuri ca la creare. */
@Composable
fun PrivatePostEditForm(
    draft: PrivateDraft,
    onChange: ((PrivateDraft) -> PrivateDraft) -> Unit,
    onPhotoError: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val enabled = !draft.saving
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedTextField(
            value = draft.title,
            onValueChange = { v -> if (v.length <= PostViewModel.MAX_TITLE) onChange { it.copy(title = v) } },
            label = { Text("Titlu / destinație") },
            singleLine = true,
            enabled = enabled,
            supportingText = { Text("${draft.title.length}/${PostViewModel.MAX_TITLE}") },
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = draft.description,
            onValueChange = { v -> if (v.length <= PostViewModel.MAX_DESCRIPTION) onChange { it.copy(description = v) } },
            label = { Text("Impresii") },
            minLines = 3,
            enabled = enabled,
            supportingText = { Text("${draft.description.length}/${PostViewModel.MAX_DESCRIPTION}") },
            modifier = Modifier.fillMaxWidth()
        )
        GalleryPickerField(
            photos = draft.photos,
            enabled = enabled,
            onPhotosChange = { list -> onChange { it.copy(photos = list.take(PostViewModel.MAX_PHOTOS)) } },
            onError = onPhotoError
        )
        RatingField(rating = draft.rating, enabled = enabled, onRatingChange = { r -> onChange { it.copy(rating = r) } })
        VisitDateField(visitDate = draft.visitDate, enabled = enabled, onDateChange = { d -> onChange { it.copy(visitDate = d) } })
        LocationPickerField(
            place = draft.place,
            location = draft.location,
            enabled = enabled,
            onLocationChange = { place, location -> onChange { it.copy(place = place, location = location) } }
        )

        draft.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onCancel, enabled = enabled, modifier = Modifier.weight(1f)) { Text("Anulează") }
            Button(onClick = onSave, enabled = enabled, modifier = Modifier.weight(1f)) {
                if (draft.saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text("Salvează")
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun DeletePrivatePostDialog(post: Post, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ștergi postarea privată?") },
        text = {
            Text(
                "„${post.title.ifBlank { post.description.take(40).ifBlank { "Postarea" } }}” există doar pe acest " +
                        "telefon: după ștergere nu mai poate fi recuperată."
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text("Șterge") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Anulează") } }
    )
}
