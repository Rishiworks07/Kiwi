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

package org.spotube.spotube.modules.plugin

import org.jetbrains.compose.resources.DrawableResource
import spotube.composeapp.generated.resources.Res
import spotube.composeapp.generated.resources.plugin_logo_lrclib
import spotube.composeapp.generated.resources.plugin_logo_newpipe

val NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN = PluginEntry(
    name = "NewPipe YouTube",
    version = "0.1.0",
    apiVersion = PLUGIN_API_VERSION,
    description = "NewPipe's YouTube plugin for fetching audio streams.",
    // Keep author stable: PluginEntry.id hashes "$name:$author". Use displayAuthor for UI attribution.
    author = "KIWI Team",
    capabilities = listOf(
        PluginCapability.NETWORK_REQUESTS,
        PluginCapability.PERSISTENT_STORAGE
    ),
    abilities = listOf(PluginAbility.AUDIO),
    contact = "",
    repository = "",
    bugs = "",
    license = "")
val LRCLIB_BUILT_IN_PLUGIN = PluginEntry(
    name = "LRCLib Lyrics",
    version = "0.1.0",
    apiVersion = PLUGIN_API_VERSION,
    description = "LRCLib Lyrics plugin for fetching lyrics.",
    // Keep author stable: PluginEntry.id hashes "$name:$author". Use displayAuthor for UI attribution.
    author = "KIWI Team",
    capabilities = listOf(
        PluginCapability.NETWORK_REQUESTS),
    abilities = listOf(PluginAbility.LYRICS),
    contact = "",
    repository = "",
    bugs = "",
    license = "")
val BUILT_IN_PLUGINS = listOf(
    NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN,
    LRCLIB_BUILT_IN_PLUGIN)

/**
 * Attribution shown in the UI without altering [PluginEntry.author] (which is hashed into [PluginEntry.id]).
 */
val PluginEntry.displayAuthor: String
    get() = when (resolveBuiltInPluginById(id)?.id) {
        NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.id -> "TeamNewPipe / Built-in"
        LRCLIB_BUILT_IN_PLUGIN.id -> "LRCLib / Built-in"
        else -> author
    }

/**
 * Maps historical built-in IDs (including v6.4.0, which briefly hashed display attribution strings
 * into [PluginEntry.id]) back to the canonical built-in definitions so upgrades never break.
 */
private val LEGACY_BUILT_IN_ID_TO_PLUGIN: Map<String, PluginEntry> = mapOf(
    NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.copy(author = "TeamNewPipe / Built-in").id to NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN,
    LRCLIB_BUILT_IN_PLUGIN.copy(author = "LRCLib / Built-in").id to LRCLIB_BUILT_IN_PLUGIN,
)

private val BUILT_IN_BY_ID: Map<String, PluginEntry> =
    BUILT_IN_PLUGINS.associateBy { it.id } + LEGACY_BUILT_IN_ID_TO_PLUGIN

fun resolveBuiltInPluginById(id: String): PluginEntry? = BUILT_IN_BY_ID[id]

/**
 * The bundled placeholder logo for a built-in plugin, or `null` if it has none.
 *
 * Built-in plugins are not installed to disk, so they have no `logo.png`; these
 * resources (in `composeResources/drawable`) stand in as their logos.
 */
fun builtInPluginLogo(plugin: PluginEntry): DrawableResource? = when (resolveBuiltInPluginById(plugin.id)?.id) {
    NEWPIPE_YOUTUBE_BUILT_IN_PLUGIN.id -> Res.drawable.plugin_logo_newpipe
    LRCLIB_BUILT_IN_PLUGIN.id -> Res.drawable.plugin_logo_lrclib
    else -> null
}

/**
 * Whether this is one of [BUILT_IN_PLUGINS] (including legacy IDs from older builds). Matches by
 * [PluginEntry.id], not by equality: an entry saved by an older app version can differ from the
 * current built-in definition (version, description, new fields) and must still count as built-in.
 */
val PluginEntry.isBuiltIn: Boolean
    get() = id in BUILT_IN_BY_ID
