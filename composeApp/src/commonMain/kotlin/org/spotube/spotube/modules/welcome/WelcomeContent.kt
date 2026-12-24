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

package org.spotube.spotube.modules.welcome

import org.jetbrains.compose.resources.StringResource
import org.spotube.spotube.modules.support.donationOptions
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.settings_section_appearance
import spotube.composeapp.generated.resources.welcome_get_started
import spotube.composeapp.generated.resources.welcome_lets_go
import spotube.composeapp.generated.resources.welcome_next
import spotube.composeapp.generated.resources.welcome_step_guide
import spotube.composeapp.generated.resources.welcome_step_plugins
import spotube.composeapp.generated.resources.welcome_step_support
import spotube.composeapp.generated.resources.welcome_step_welcome

internal enum class WelcomeStep {
    Welcome,
    Support,
    Appearance,
    Plugins,
    Guide,
}

/** Onboarding steps in display order; skips Support when no donation links are configured. */
internal val welcomeSteps: List<WelcomeStep> = buildList {
    add(WelcomeStep.Welcome)
    if (donationOptions.isNotEmpty()) add(WelcomeStep.Support)
    add(WelcomeStep.Appearance)
    add(WelcomeStep.Plugins)
    add(WelcomeStep.Guide)
}

internal val welcomePrimaryLabels: List<StringResource> = welcomeSteps.map { step ->
    when (step) {
        WelcomeStep.Welcome -> Res.string.welcome_lets_go
        WelcomeStep.Guide -> Res.string.welcome_get_started
        else -> Res.string.welcome_next
    }
}

/** Short labels for the step switcher. */
internal val welcomeStepLabels: List<StringResource> = welcomeSteps.map { step ->
    when (step) {
        WelcomeStep.Welcome -> Res.string.welcome_step_welcome
        WelcomeStep.Support -> Res.string.welcome_step_support
        WelcomeStep.Appearance -> Res.string.settings_section_appearance
        WelcomeStep.Plugins -> Res.string.welcome_step_plugins
        WelcomeStep.Guide -> Res.string.welcome_step_guide
    }
}
