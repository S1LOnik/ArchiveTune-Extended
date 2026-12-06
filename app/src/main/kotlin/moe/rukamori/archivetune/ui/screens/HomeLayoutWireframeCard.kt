/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.HomeFeedStyle

@Composable
internal fun HomeLayoutWireframeCard(
    style: HomeFeedStyle,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val block = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    val accentBlock = primary.copy(alpha = 0.55f)
    val labelRes =
        when (style) {
            HomeFeedStyle.STANDARD -> R.string.home_feed_style_standard
            HomeFeedStyle.COMPACT -> R.string.home_feed_style_compact
            HomeFeedStyle.GALLERY -> R.string.home_feed_style_gallery
            HomeFeedStyle.NOW -> R.string.home_feed_style_now
            HomeFeedStyle.COVERS -> R.string.home_feed_style_covers
        }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier =
            Modifier
                .width(88.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (selected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                )
                .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(14.dp),
                )
                .clickable(onClick = onClick)
                .padding(8.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(54.dp)) {
            val w = size.width
            val h = size.height
            val gap = 4.dp.toPx()
            val cr = CornerRadius(4.dp.toPx())
            when (style) {
                HomeFeedStyle.STANDARD -> {
                    drawRoundRect(accentBlock, Offset.Zero, Size(w, h * 0.44f), cr)
                    drawRoundRect(block, Offset(0f, h * 0.52f), Size(w * 0.48f, h * 0.46f), cr)
                    drawRoundRect(block, Offset(w * 0.52f, h * 0.52f), Size(w * 0.48f, h * 0.46f), cr)
                }
                HomeFeedStyle.COMPACT -> {
                    repeat(4) { i ->
                        val top = i * (h / 4f)
                        drawRoundRect(
                            if (i == 0) accentBlock else block,
                            Offset(0f, top + 1f),
                            Size(w, h / 4f - gap),
                            cr,
                        )
                    }
                }
                HomeFeedStyle.GALLERY -> {
                    drawRoundRect(accentBlock, Offset.Zero, Size(w, h * 0.58f), cr)
                    drawRoundRect(block, Offset(0f, h * 0.68f), Size(w * 0.30f, h * 0.30f), cr)
                    drawRoundRect(block, Offset(w * 0.35f, h * 0.68f), Size(w * 0.30f, h * 0.30f), cr)
                    drawRoundRect(block, Offset(w * 0.70f, h * 0.68f), Size(w * 0.30f, h * 0.30f), cr)
                }
                HomeFeedStyle.NOW -> {
                    drawRoundRect(accentBlock, Offset.Zero, Size(w, h * 0.30f), cr)
                    drawRoundRect(block, Offset(0f, h * 0.36f), Size(w * 0.48f, h * 0.22f), cr)
                    drawRoundRect(block, Offset(w * 0.52f, h * 0.36f), Size(w * 0.48f, h * 0.22f), cr)
                    drawRoundRect(block, Offset(0f, h * 0.65f), Size(w, h * 0.14f), cr)
                    drawRoundRect(block, Offset(0f, h * 0.84f), Size(w, h * 0.14f), cr)
                }
                HomeFeedStyle.COVERS -> {
                    val leftW = w * 0.56f
                    drawRoundRect(accentBlock, Offset.Zero, Size(leftW, h * 0.68f), cr)
                    val rightX = leftW + gap
                    val rightW = w - rightX
                    val smallH = (h * 0.68f - gap) / 2f
                    drawRoundRect(block, Offset(rightX, 0f), Size(rightW, smallH), cr)
                    drawRoundRect(block, Offset(rightX, smallH + gap), Size(rightW, smallH), cr)
                    drawRoundRect(block, Offset(0f, h * 0.76f), Size(w * 0.46f, h * 0.22f), cr)
                    drawRoundRect(block, Offset(w * 0.52f, h * 0.76f), Size(w * 0.48f, h * 0.22f), cr)
                }
            }
        }
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) primary else MaterialTheme.colorScheme.onSurface,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
