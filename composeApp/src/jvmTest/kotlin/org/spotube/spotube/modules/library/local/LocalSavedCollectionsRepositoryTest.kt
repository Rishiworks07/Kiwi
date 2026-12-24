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

package org.spotube.spotube.modules.library.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbum
import org.spotube.plugin_interfaces.plugin_apis.metadata.album.MetadataAlbumType
import org.spotube.plugin_interfaces.plugin_apis.metadata.artist.MetadataArtist
import org.spotube.plugin_interfaces.plugin_apis.metadata.playlist.MetadataPlaylist
import org.spotube.spotube.core.db.DatabaseKeys
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalSavedCollectionsRepositoryTest {
    private fun createRepo(): Pair<LocalSavedCollectionsRepository, androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>> {
        val dir = Files.createTempDirectory("local-saved-collections-test").toFile()
        val file = File(dir, "saved_collections.preferences_pb")
        val store = PreferenceDataStoreFactory.createWithPath(produceFile = { file.absolutePath.toPath() })
        return LocalSavedCollectionsRepository(store) to store
    }

    private fun sampleAlbum(id: String, title: String = "Album $id") = MetadataAlbum.Detailed(
        releaseDate = "2024",
        genres = listOf("Indie"),
        trackCount = 10,
        id = id,
        title = title,
        description = null,
        thumbnails = emptyList(),
        albumType = MetadataAlbumType.Album,
        artists = listOf(MetadataArtist.Basic("ar-$id", "Artist $id", emptyList(), null)),
        externalUri = null
    )

    @Test
    fun startsEmptyAndPersistsAlbumsPlaylistsArtistsWithoutDuplicates() = runBlocking {
        val (repo, _) = createRepo()
        assertEquals(LocalSavedCollectionsState(), repo.stateFlow.first())

        val a1 = sampleAlbum("alb-1", "First")
        val a2 = sampleAlbum("alb-2", "Second")
        repo.saveAlbum(a1)
        repo.saveAlbum(a2)
        repo.saveAlbum(a1) // re-save deduplicates and moves to front

        assertEquals(listOf("alb-1", "alb-2"), repo.albumsFlow.first().map { it.id })

        val pl = MetadataPlaylist("pl-1", "Roadtrip", null, emptyList(), 12, null, null)
        repo.savePlaylist(pl)
        assertEquals(listOf("pl-1"), repo.playlistsFlow.first().map { it.id })

        val ar = MetadataArtist.Basic("ar-1", "Mac", emptyList(), null)
        repo.saveArtist(ar)
        assertEquals(listOf("ar-1"), repo.artistsFlow.first().map { it.id })

        repo.removeAlbums(setOf("alb-1"))
        repo.removePlaylists(setOf("pl-1"))
        repo.removeArtists(setOf("ar-1"))

        assertEquals(listOf("alb-2"), repo.albumsFlow.first().map { it.id })
        assertTrue(repo.playlistsFlow.first().isEmpty())
        assertTrue(repo.artistsFlow.first().isEmpty())
    }

    @Test
    fun corruptStoreDegradesToEmptyState() = runBlocking {
        val (repo, store) = createRepo()
        store.edit { prefs -> prefs[DatabaseKeys.LOCAL_SAVED_COLLECTIONS_STATE_KEY] = "{not-valid-json" }

        assertEquals(LocalSavedCollectionsState(), repo.stateFlow.first())
    }
}
