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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.composeunstyled.Text
import org.jetbrains.compose.resources.stringResource
import org.spotube.spotube.core.ui.theming.AppTheme
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.welcome_app_name

/** Subtle sans-serif KIWI brand wordmark matching the app typography. */
@Composable
fun KiwiWordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 16.sp,
    color: Color = AppTheme.colors.onSurface.copy(alpha = 0.85f)
) {
    Text(
        text = stringResource(Res.string.welcome_app_name),
        modifier = modifier,
        style = AppTheme.typography.titleMedium.copy(
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.6.sp
        ),
        color = color
    )
}
