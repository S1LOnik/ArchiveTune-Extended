/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.db.entities.Album
import moe.rukamori.archivetune.db.entities.Artist
import moe.rukamori.archivetune.db.entities.Playlist
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.home.HomeSpeedDialItem
import moe.rukamori.archivetune.home.artworkUrl
import moe.rukamori.archivetune.innertube.models.AlbumItem
import moe.rukamori.archivetune.innertube.models.ArtistItem
import moe.rukamori.archivetune.innertube.models.PlaylistItem
import moe.rukamori.archivetune.ui.utils.YtimgResizePolicy
import moe.rukamori.archivetune.ui.utils.resize

internal val SpeedDialTileShape = RoundedCornerShape(8.dp)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SpeedDialGridItem(
    tile: HomeSpeedDialItem,
    modifier: Modifier = Modifier,
    isActive: Boolean = false,
    isPlaying: Boolean = false,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val motionScheme = MaterialTheme.motionScheme
    val (title, fallbackIcon) =
        when (tile) {
            is HomeSpeedDialItem.Local ->
                tile.item.title to when (tile.item) {
                    is Song -> R.drawable.music_note
                    is Album -> R.drawable.album
                    is Artist -> R.drawable.artist
                    is Playlist -> R.drawable.playlist_play
                }

            is HomeSpeedDialItem.YouTube ->
                tile.item.title to when (tile.item) {
                    is SongItem -> R.drawable.music_note
                    is AlbumItem -> R.drawable.album
                    is ArtistItem -> R.drawable.artist
                    is PlaylistItem -> R.drawable.playlist_play
                    else -> R.drawable.music_note
                }

            is HomeSpeedDialItem.SpotifyPlaylistTile -> tile.playlist.name to R.drawable.playlist_play
            is HomeSpeedDialItem.SpotifyTrackTile -> tile.track.name to R.drawable.music_note
        }
    val artworkUrl = remember(tile) { tile.artworkUrl }
    val borderWidth by animateDpAsState(
        targetValue = if (!isActive) 0.dp else if (isPlaying) 3.dp else 2.dp,
        animationSpec = motionScheme.defaultSpatialSpec(),
        label = "speedDialBorderWidth",
    )
    val foregroundColor = Color.White
    val labelGradient =
        Brush.verticalGradient(
            colors =
                listOf(
                    Color.Transparent,
                    Color.Black.copy(alpha = 0.34f),
                    Color.Black.copy(alpha = 0.78f),
                ),
        )

    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = foregroundColor,
        shape = SpeedDialTileShape,
        border = BorderStroke(borderWidth, MaterialTheme.colorScheme.primary),
        modifier =
            modifier
                .fillMaxWidth()
                .aspectRatio(1f),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val widthPx = with(density) { maxWidth.roundToPx().coerceAtLeast(1) }
            val heightPx = with(density) { maxHeight.roundToPx().coerceAtLeast(1) }
            val request =
                remember(context, artworkUrl, widthPx, heightPx) {
                    ImageRequest
                        .Builder(context)
                        .data(
                            artworkUrl?.resize(
                                width = widthPx,
                                height = heightPx,
                                ytimgResizePolicy = YtimgResizePolicy.PreserveOriginal,
                            ),
                        ).size(widthPx, heightPx)
                        .build()
                }

            Icon(
                painter = painterResource(fallbackIcon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.align(Alignment.Center).size(28.dp),
            )

            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            Box(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(48.dp)
                        .background(labelGradient),
            )

            Row(
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(start = 7.dp, end = 4.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    color = foregroundColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                if (fallbackIcon != R.drawable.music_note) {
                    Icon(
                        painter = painterResource(R.drawable.navigate_next),
                        contentDescription = null,
                        tint = foregroundColor,
                        modifier = Modifier.size(17.dp),
                    )
                }
            }

            if (tile.isPinned) {
                Icon(
                    painter = painterResource(R.drawable.bookmark_filled),
                    contentDescription = null,
                    tint = foregroundColor,
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(7.dp)
                            .size(17.dp),
                )
            }
        }
    }
}
