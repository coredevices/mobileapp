package coredevices.ring.ui.components.recording

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coredevices.ring.ui.theme.IndexTheme
import coredevices.ring.ui.viewmodel.AssistantPart
import coredevices.ring.ui.viewmodel.CitedSite

/** A search answer with a chip for each site it cites. Long-press copies the answer; a chip opens its page. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchAnswerCard(
    answer: AssistantPart.Answer,
    onCopied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = IndexTheme.colors
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp))
            .background(colors.surfaceContainerLow)
            .combinedClickable(
                onClick = {},
                onLongClick = {
                    clipboard.setText(AnnotatedString(answer.text))
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onCopied()
                },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            answer.headline,
            color = colors.onSurface,
            fontSize = 15.5.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (answer.detail.isNotBlank()) {
            Text(
                answer.detail,
                color = colors.onSurface,
                fontSize = 14.5.sp,
                lineHeight = 21.sp,
            )
        }
        if (answer.sites.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                answer.sites.forEach { SiteChip(it) }
            }
        }
    }
}

@Composable
private fun SiteChip(site: CitedSite) {
    val colors = IndexTheme.colors
    val uriHandler = LocalUriHandler.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(colors.surface)
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(percent = 50))
            .clickable { uriHandler.openUri(site.url) }
            .padding(horizontal = 9.dp, vertical = 6.dp),
    ) {
        if (site.favicon != null) {
            AsyncImage(
                model = site.favicon,
                contentDescription = null,
                modifier = Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)),
            )
        } else {
            Icon(
                Icons.Outlined.Public,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
        }
        Spacer(Modifier.width(5.dp))
        Text(
            site.name,
            color = colors.onSurface,
            fontSize = 12.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 180.dp),
        )
    }
}
