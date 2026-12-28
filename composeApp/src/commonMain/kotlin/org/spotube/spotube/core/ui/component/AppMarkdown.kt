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

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import org.spotube.spotube.core.ui.theming.AppTheme
import org.spotube.spotube.core.ui.theming.isLightAppearance

/**
 * Renders Markdown styled from [AppTheme] instead of Material3's unwrapped default light theme.
 * Prevents unreadable near-black text on dark dialogs and oversized 57sp default headings.
 */
@Composable
fun AppMarkdown(
    content: String,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val typography = AppTheme.typography
    val isDark = !isLightAppearance()

    val bodyStyle = typography.bodyMedium.copy(color = colors.onSurface)
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = colors.primary,
            textDecoration = TextDecoration.Underline,
            fontWeight = FontWeight.Medium,
        )
    )

    Markdown(
        content = content,
        modifier = modifier,
        colors = markdownColor(
            text = colors.onSurface,
            codeBackground = colors.surfaceVariant,
            inlineCodeBackground = colors.surfaceVariant,
            dividerColor = colors.outlineVariant,
            tableBackground = colors.surfaceVariant.copy(alpha = 0.5f),
            darkTheme = isDark,
            highlightText = colors.onPrimaryContainer,
            highlightBackground = colors.primary.copy(alpha = if (isDark) 0.24f else 0.14f),
        ),
        typography = markdownTypography(
            h1 = typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = colors.onSurface),
            h2 = typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = colors.onSurface),
            h3 = typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, color = colors.onSurface),
            h4 = typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, color = colors.onSurface),
            h5 = typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold, color = colors.onSurface),
            h6 = typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, color = colors.onSurface),
            text = bodyStyle,
            code = typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = colors.onSurface),
            inlineCode = typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = colors.onSurface),
            quote = bodyStyle.copy(fontStyle = FontStyle.Italic, color = colors.onSurfaceVariant),
            paragraph = bodyStyle,
            ordered = bodyStyle,
            bullet = bodyStyle,
            list = bodyStyle,
            textLink = linkStyles,
            table = typography.bodySmall.copy(color = colors.onSurface),
            alertTitle = typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, color = colors.onSurface),
        ),
    )
}
