package app.tunz.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.SubcomposeAsyncImage
import java.io.File

/** Convertit un chemin local ou une URL en modèle Coil. */
fun artworkModel(value: String?): Any? = when {
    value == null -> null
    value.startsWith("/") -> File(value)
    else -> value
}

@Composable
fun Artwork(
    model: String?,
    modifier: Modifier = Modifier,
    size: Dp? = 48.dp,
    shape: Shape = RoundedCornerShape(8.dp),
    contentScale: ContentScale = ContentScale.Crop,
    placeholderIcon: ImageVector = Icons.Default.MusicNote,
) {
    val base = (if (size != null) modifier.size(size) else modifier).clip(shape)
    SubcomposeAsyncImage(
        model = artworkModel(model),
        contentDescription = null,
        contentScale = contentScale,
        modifier = base,
        loading = { Placeholder(placeholderIcon) },
        error = { Placeholder(placeholderIcon) },
    )
}

@Composable
private fun Placeholder(icon: ImageVector) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Pochette de playlist : image choisie, ou mosaïque des 4 premières pochettes. */
@Composable
fun PlaylistCover(
    coverPath: String?,
    mosaic: List<String>,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    shape: Shape = RoundedCornerShape(8.dp),
) {
    when {
        coverPath != null -> Artwork(coverPath, modifier, size, shape, placeholderIcon = Icons.Default.QueueMusic)
        mosaic.size >= 4 -> Column(modifier.size(size).clip(shape)) {
            for (row in 0..1) {
                Row(Modifier.weight(1f)) {
                    for (col in 0..1) {
                        Artwork(mosaic[row * 2 + col], Modifier.weight(1f).fillMaxSize(), size = null, shape = RoundedCornerShape(0.dp))
                    }
                }
            }
        }
        mosaic.isNotEmpty() -> Artwork(mosaic.first(), modifier, size, shape, placeholderIcon = Icons.Default.QueueMusic)
        else -> Artwork(null, modifier, size, shape, placeholderIcon = Icons.Default.QueueMusic)
    }
}
