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

package org.spotube.spotube.modules.podcast

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toPath
import org.spotube.spotube.core.network.HttpClientFactory
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PodcastRepositoryTest {
    private fun createRepo(): Pair<PodcastRepository, File> {
        val dir = Files.createTempDirectory("kiwi-podcasts-test").toFile()
        val file = File(dir, "kiwi_podcasts.preferences_pb")
        val store = PreferenceDataStoreFactory.createWithPath(produceFile = { file.absolutePath.toPath() })
        return PodcastRepository(store, HttpClientFactory()) to file
    }

    @Test
    fun subscribeUpdatesDeduplicatesAndUnsubscribes() = runBlocking {
        val (repo, _) = createRepo()
        assertTrue(repo.subscriptionsFlow.first().isEmpty())

        val show = PodcastShow(
            feedUrl = "https://feeds.example.com/show.xml",
            title = "Example Show",
            author = "Host",
        )
        repo.subscribe(show)
        assertTrue(repo.isSubscribed(show.feedUrl).first())
        assertEquals(1, repo.subscriptionsFlow.first().size)

        // Subscribing again updates in place without duplicating.
        repo.subscribe(show.copy(title = "Example Show Updated"))
        val afterUpdate = repo.subscriptionsFlow.first()
        assertEquals(1, afterUpdate.size)
        assertEquals("Example Show Updated", afterUpdate.single().title)

        // Unsafe URLs are rejected.
        repo.subscribe(show.copy(feedUrl = "file:///tmp/evil.xml"))
        assertEquals(1, repo.subscriptionsFlow.first().size)

        repo.unsubscribe(show.feedUrl)
        assertFalse(repo.isSubscribed(show.feedUrl).first())
        assertTrue(repo.subscriptionsFlow.first().isEmpty())
    }

    @Test
    fun corruptStoreDegradesToEmptyList() = runBlocking {
        val (repo, file) = createRepo()
        file.writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x7F, 0x42))
        assertTrue(repo.subscriptionsFlow.first().isEmpty())
    }
}
