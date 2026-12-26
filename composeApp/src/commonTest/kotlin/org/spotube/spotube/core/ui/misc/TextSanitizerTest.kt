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

package org.spotube.spotube.core.ui.misc

import kotlin.test.Test
import kotlin.test.assertEquals

class TextSanitizerTest {
    @Test
    fun stripsHtmlTagsAndPreservesBlockBreaksAsSpaces() {
        val raw = "<p>Welcome to the <b>show</b>!</p><br/><div>Second paragraph.</div>"
        assertEquals("Welcome to the show! Second paragraph.", cleanDisplayText(raw))
    }

    @Test
    fun decodesNamedAndNumericEntities() {
        val raw = "Rock &amp; Roll &mdash; Episode &#35;12 &#x2022; &ldquo;Live&rdquo;"
        assertEquals("Rock & Roll — Episode #12 • “Live”", cleanDisplayText(raw))
    }

    @Test
    fun keepsLiteralAngleBracketsFromEntities() {
        assertEquals("2 < 3 & 4 > 1", cleanDisplayText("2 &lt; 3 &amp; 4 &gt; 1"))
    }

    @Test
    fun collapsesWhitespaceAndHandlesEmptyInput() {
        assertEquals("", cleanDisplayText(""))
        assertEquals("", cleanDisplayText("   <p>  \n\t </p>  "))
        assertEquals("One Two Three", cleanDisplayText("One\n\n  Two\tThree"))
    }
}
