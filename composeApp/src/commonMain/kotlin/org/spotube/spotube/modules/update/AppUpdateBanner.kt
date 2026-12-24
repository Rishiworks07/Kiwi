package org.spotube.spotube.modules.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composeunstyled.Text
import org.jetbrains.compose.resources.stringResource
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxCloseSquare
import org.spotube.spotube.resources.iconsax.IconsaxRefreshArrow2
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.app_update_dialog_title
import spotube.composeapp.generated.resources.common_close
import spotube.composeapp.generated.resources.update_action_update

/**
 * Non-intrusive update banner displayed below the Home header when a newer GitHub release is
 * detected. Tapping the banner opens the release notes dialog; tapping Update opens the downloads page.
 */
@Composable
fun AppUpdateBanner(
    update: AvailableAppUpdate?,
    onOpenDetails: () -> Unit,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = update != null,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        val current = update ?: return@AnimatedVisibility
        val shape = RoundedCornerShape(16.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(shape)
                .background(AppTheme.colors.surfaceVariant)
                .border(1.dp, AppTheme.colors.primary.copy(alpha = 0.35f), shape)
                .clickable(onClick = onOpenDetails)
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(AppTheme.colors.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                AppIcon(
                    imageVector = Iconsax.IconsaxRefreshArrow2,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = AppTheme.colors.primary,
                )
            }
            Text(
                text = stringResource(Res.string.app_update_dialog_title, current.tag),
                style = AppTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = AppTheme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            MillenniumButton(
                onClick = onUpdate,
                padding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(stringResource(Res.string.update_action_update))
            }
            MillenniumIconButton(
                onClick = onDismiss,
                style = MillenniumIconButtonStyle.Quiet,
            ) {
                AppIcon(
                    imageVector = Iconsax.IconsaxCloseSquare,
                    contentDescription = stringResource(Res.string.common_close),
                    modifier = Modifier.size(18.dp),
                    tint = AppTheme.colors.onSurfaceVariant,
                )
            }
        }
    }
}
