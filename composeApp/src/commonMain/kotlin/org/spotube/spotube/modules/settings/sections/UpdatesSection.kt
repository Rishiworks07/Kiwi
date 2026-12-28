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

package org.spotube.spotube.modules.settings.sections

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.composeunstyled.Text
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import org.spotube.millennium.composables.MillenniumButton
import org.spotube.millennium.composables.MillenniumButtonStyle
import org.spotube.spotube.AppBuildInfo
import org.spotube.spotube.modules.settings.SettingsViewModel
import org.spotube.spotube.modules.settings.UserSettings
import org.spotube.spotube.modules.settings.components.SettingCardItem
import org.spotube.spotube.modules.settings.components.SwitchSettingCard
import org.spotube.spotube.modules.update.AppUpdateService
import org.spotube.spotube.openUrlInBrowser
import org.spotube.spotube.resources.iconsax.Iconsax
import org.spotube.spotube.resources.iconsax.IconsaxInformation
import org.spotube.spotube.resources.iconsax.IconsaxRefreshArrow2
import org.jetbrains.compose.resources.stringResource
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.settings_section_updates
import spotube.composeapp.generated.resources.settings_updates_auto_check_subtitle
import spotube.composeapp.generated.resources.settings_updates_auto_check_title

internal fun LazyListScope.updatesSection(
    settings: UserSettings,
    settingsViewModel: SettingsViewModel,
    includeHeader: Boolean = true) {
    if (includeHeader) {
        settingsSectionHeader(Res.string.settings_section_updates)
    }
    settingsSectionCard(
        items = listOf(
            {
                SwitchSettingCard(
                    title = stringResource(Res.string.settings_updates_auto_check_title),
                    subtitle = stringResource(Res.string.settings_updates_auto_check_subtitle),
                    icon = {
                        SettingsItemIcon(
                            Iconsax.IconsaxRefreshArrow2,
                            stringResource(Res.string.settings_updates_auto_check_title)
                        )
                    },
                    checked = settings.autoCheckForUpdates,
                    onCheckedChange = { enabled ->
                        settingsViewModel.updateSettings {
                            copy(autoCheckForUpdates = enabled)
                        }
                    }
                )
            },
            {
                val updateService = koinInject<AppUpdateService>()
                val scope = rememberCoroutineScope()
                var checking by remember { mutableStateOf(false) }
                var statusText by remember { mutableStateOf("Version ${AppBuildInfo.VERSION} (build ${AppBuildInfo.BUILD_NUMBER})") }
                SettingCardItem(
                    title = "Check for updates",
                    subtitle = statusText,
                    icon = { SettingsItemIcon(Iconsax.IconsaxRefreshArrow2, "Check for updates") },
                    trailingContent = {
                        MillenniumButton(
                            onClick = {
                                if (checking) return@MillenniumButton
                                checking = true
                                scope.launch {
                                    statusText = updateService.checkForUpdatesNow()
                                    checking = false
                                }
                            },
                            enabled = !checking,
                            loading = checking,
                            style = MillenniumButtonStyle.Secondary
                        ) {
                            Text("Check")
                        }
                    }
                )
            },
            {
                SettingCardItem(
                    title = "License & source code",
                    subtitle = "GNU AGPLv3 • Open repository on GitHub",
                    icon = { SettingsItemIcon(Iconsax.IconsaxInformation, "License & source code") },
                    onClick = { runCatching { openUrlInBrowser(AppBuildInfo.REPOSITORY_URL) } }
                )
            }
        )
    )
}

