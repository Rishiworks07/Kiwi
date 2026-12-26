/*
 * Copyright (C) 2026 Kingkor Roy Tirtho and Spotube Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package org.spotube.spotube.core.ui.component


import org.spotube.spotube.core.ui.theming.engine.AppComponents
import org.spotube.spotube.core.ui.theming.engine.AppState
import org.spotube.spotube.core.ui.theming.engine.ContentSlots
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.height
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.millennium.composables.MillenniumCard
import org.spotube.spotube.core.ui.theming.AppIcon
import org.spotube.millennium.composables.MillenniumIconButton
import org.spotube.millennium.composables.MillenniumIconButtonStyle
import org.spotube.millennium.composables.MillenniumSeparator
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import com.composeunstyled.currentWindowWidthBreakpoint
import org.spotube.millennium.adaptive.WindowBreakpoints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.spotube.spotube.core.ui.theming.AppTheme
import com.composeunstyled.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import coil3.compose.AsyncImage
import org.spotube.spotube.core.ui.misc.TextWithShimmer
import org.spotube.spotube.core.ui.misc.cleanDisplayText
import org.spotube.spotube.core.ui.misc.shimmerApply
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxAddSquare
import org.spotube.spotube.resources.iconsax.IconsaxEdit
import org.spotube.spotube.resources.iconsax.IconsaxHeart
import org.spotube.spotube.resources.iconsax.IconsaxHeart2
import org.spotube.spotube.resources.iconsax.IconsaxPauseCircle
import org.spotube.spotube.resources.iconsax.IconsaxPlayCircle2
import org.spotube.spotube.resources.iconsax.IconsaxShuffle
import org.spotube.spotube.resources.iconsax.User
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import spotube.composeapp.generated.resources.*

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun CollectionDetails(
    modifier: Modifier = Modifier,
    title: String,
    description: String,
    imageURL: String,
    imageResource: DrawableResource? = null,
    ownerName: String,
    ownerImageURL: String?,
    onOwnerClick: () -> Unit,
    onPlay: () -> Unit,
    onShufflePlay: () -> Unit,
    onAddToQueue: () -> Unit,
    isPlaying: Boolean = false,
    /** Guest in a jam session: play/shuffle are replaced by Add to Jam. */
    isJamGuest: Boolean = false,
    onAddToJam: (() -> Unit)? = null,
    isFollowing: Boolean = false,
    isFollowLoading: Boolean = false,
    isPlayLoading: Boolean = false,
    isShuffleLoading: Boolean = false,
    isAddToQueueLoading: Boolean = false,
    onFollowClick: () -> Unit = { },
    showFollowButton: Boolean = true,
    onEdit: (() -> Unit)? = null,
    sharedElementKey: String? = null,
    /** Coil model for on-device artwork; an embedded ByteArray takes priority over [imageURL]. */
    imageModel: Any? = null,
    showOwner: Boolean = true,
    extraActions: (@Composable () -> Unit)? = null,
    artworkShape: androidx.compose.ui.graphics.Shape? = null,
    placeholderIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    previewArtworks: List<String> = emptyList()) {
    Box(modifier = modifier.fillMaxWidth()) {
        val isCompact = currentWindowWidthBreakpoint() isBelow WindowBreakpoints.Medium
        val look = AppComponents.slot(ContentSlots.CollectionHeader)[AppState.Default]

        val sharedTransitionScope = LocalSharedTransitionScope.current
        val animatedVisibilityScope = LocalAnimatedVisibilityScope.current

        val mainCoverSize = if (isCompact) 184.dp else 208.dp
        val mainCoverShape = artworkShape ?: RoundedCornerShape(24.dp)
        val sideCoverUrls = previewArtworks.filter { it.isNotBlank() && it != imageURL }
        val leftCover = sideCoverUrls.getOrNull(0) ?: imageURL
        val rightCover = sideCoverUrls.getOrNull(1) ?: sideCoverUrls.getOrNull(0) ?: imageURL

        val ownerPill = @Composable {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(AppTheme.colors.surfaceVariant)
                    .border(1.dp, AppTheme.colors.outline, CircleShape)
                    .clickable(onClick = onOwnerClick)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (ownerImageURL != null) {
                    AsyncImage(
                        model = ownerImageURL,
                        contentDescription = ownerName,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .shimmerApply(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    AppIcon(
                        imageVector = Iconsax.User,
                        contentDescription = ownerName,
                        modifier = Modifier.size(16.dp),
                        tint = AppTheme.colors.primary
                    )
                }
                TextWithShimmer(
                    text = ownerName,
                    style = AppTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        color = AppTheme.colors.onSurfaceVariant
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        val fannedArtwork = @Composable {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                // Left fanned neighbor card
                FannedCoverLayer(
                    url = leftCover,
                    size = mainCoverSize * 0.84f,
                    shape = RoundedCornerShape(20.dp),
                    offsetX = if (isCompact) (-46).dp else (-56).dp,
                    rotation = -10f
                )
                // Right fanned neighbor card
                FannedCoverLayer(
                    url = rightCover,
                    size = mainCoverSize * 0.84f,
                    shape = RoundedCornerShape(20.dp),
                    offsetX = if (isCompact) 46.dp else 56.dp,
                    rotation = 10f
                )
                // Center primary artwork
                Box(
                    modifier = Modifier
                        .size(mainCoverSize)
                        .shadow(14.dp, mainCoverShape, ambientColor = Color.Black.copy(alpha = 0.14f), spotColor = Color.Black.copy(alpha = 0.22f))
                        .clip(mainCoverShape)
                        .background(AppTheme.colors.surfaceVariant)
                        .border(1.dp, AppTheme.colors.outline.copy(alpha = 0.7f), mainCoverShape)
                        .sharedElementOrNone(
                            key = sharedElementKey,
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope
                        )
                        .shimmerApply(),
                    contentAlignment = Alignment.Center
                ) {
                    if (imageModel != null || imageURL.isNotBlank()) {
                        AsyncImage(
                            model = imageModel ?: imageURL,
                            contentDescription = title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else if (imageResource != null) {
                        androidx.compose.foundation.Image(
                            painter = painterResource(imageResource),
                            contentDescription = title,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else if (placeholderIcon != null) {
                        AppIcon(
                            imageVector = placeholderIcon,
                            contentDescription = null,
                            modifier = Modifier.size(if (isCompact) 44.dp else 56.dp),
                            tint = AppTheme.colors.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = title.take(1).ifBlank { "?" }.uppercase(),
                            style = look.placeholderStyle
                        )
                    }
                }
            }
        }

        val transportPill = @Composable {
            if (isJamGuest) {
                if (onAddToJam != null) {
                    MillenniumButton(onClick = onAddToJam!!) {
                        AppIcon(
                            imageVector = Iconsax.IconsaxAddSquare,
                            contentDescription = stringResource(Res.string.track_options_add_to_jam)
                        )
                        TextWithShimmer(text = stringResource(Res.string.track_options_add_to_jam))
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .shadow(4.dp, CircleShape, ambientColor = Color.Black.copy(alpha = 0.06f))
                        .clip(CircleShape)
                        .background(AppTheme.colors.surfaceVariant)
                        .border(1.dp, AppTheme.colors.outline, CircleShape)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MillenniumIconButton(
                        onClick = onShufflePlay,
                        loading = isShuffleLoading,
                        style = MillenniumIconButtonStyle.Quiet
                    ) {
                        AppIcon(
                            imageVector = Iconsax.IconsaxShuffle,
                            contentDescription = stringResource(Res.string.collection_details_shuffle_play)
                        )
                    }
                    MillenniumIconButton(
                        onClick = onPlay,
                        loading = isPlayLoading,
                        modifier = Modifier.size(44.dp),
                        style = MillenniumIconButtonStyle.Primary
                    ) {
                        AppIcon(
                            imageVector = if (isPlaying) Iconsax.IconsaxPauseCircle else Iconsax.IconsaxPlayCircle2,
                            contentDescription = if (isPlaying) stringResource(Res.string.player_pause_content_description)
                            else stringResource(Res.string.player_play_content_description)
                        )
                    }
                    MillenniumIconButton(
                        onClick = onAddToQueue,
                        loading = isAddToQueueLoading,
                        style = MillenniumIconButtonStyle.Quiet
                    ) {
                        AppIcon(
                            imageVector = Iconsax.IconsaxAddSquare,
                            contentDescription = stringResource(Res.string.player_add_to_queue_content_description)
                        )
                    }
                }
            }
        }

        val secondaryActions = @Composable {
            if (showFollowButton || onEdit != null || extraActions != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (showFollowButton) {
                        MillenniumIconButton(
                            onClick = onFollowClick,
                            loading = isFollowLoading,
                            style = MillenniumIconButtonStyle.Secondary
                        ) {
                            AppIcon(
                                imageVector = if (isFollowing) Iconsax.IconsaxHeart2 else Iconsax.IconsaxHeart,
                                contentDescription = stringResource(
                                    if (isFollowing) Res.string.collection_details_unfollow
                                    else Res.string.collection_details_follow
                                ),
                                tint = if (isFollowing) AppTheme.colors.primary else AppTheme.colors.onSurfaceVariant
                            )
                        }
                    }
                    if (onEdit != null) {
                        MillenniumIconButton(
                            onClick = onEdit,
                            style = MillenniumIconButtonStyle.Secondary
                        ) {
                            AppIcon(
                                imageVector = Iconsax.IconsaxEdit,
                                contentDescription = stringResource(Res.string.collection_details_edit_playlist)
                            )
                        }
                    }
                    extraActions?.invoke()
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showOwner) ownerPill()
            fannedArtwork()
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextWithShimmer(
                    text = title,
                    style = AppTheme.typography.headlineSmall.copy(
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = AppTheme.colors.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val cleanedDescription = cleanDisplayText(description)
                if (cleanedDescription.isNotBlank()) {
                    TextWithShimmer(
                        text = cleanedDescription,
                        style = AppTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = AppTheme.colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            transportPill()
            secondaryActions()
        }
    }
}

@Composable
private fun FannedCoverLayer(
    url: String,
    size: Dp,
    shape: RoundedCornerShape,
    offsetX: Dp,
    rotation: Float
) {
    Box(
        modifier = Modifier
            .offset(x = offsetX, y = 4.dp)
            .graphicsLayer { rotationZ = rotation }
            .size(size)
            .shadow(6.dp, shape, ambientColor = Color.Black.copy(alpha = 0.08f))
            .clip(shape)
            .background(AppTheme.colors.surfaceVariant)
            .border(1.dp, AppTheme.colors.outline, shape)
    ) {
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.14f))
            )
        }
    }
}

@Composable
@androidx.compose.ui.tooling.preview.Preview
fun CollectionDetailsPreview() {
    CollectionDetails(
        title = "My Playlist",
        description = "A collection of my favorite songs.",
        imageURL = "https://example.com/playlist.jpg",
        ownerName = "John Doe",
        ownerImageURL = "https://example.com/john.jpg",
        onOwnerClick = {},
        onPlay = {},
        onShufflePlay = {},
        onAddToQueue = {})
}
