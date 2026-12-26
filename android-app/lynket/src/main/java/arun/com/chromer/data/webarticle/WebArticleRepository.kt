// Phase 8: Converted from RxJava to Kotlin Flows/Coroutines
/*
 *
 *  Lynket
 *
 *  Copyright (C) 2022 Arunkumar
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package arun.com.chromer.data.webarticle

import arun.com.chromer.data.webarticle.model.WebArticle
import arun.com.chromer.shared.Privacy
import kotlinx.coroutines.flow.Flow

/**
 * Phase 7: Converted from Java to Kotlin
 *
 * Repository interface for fetching web articles.
 */
interface WebArticleRepository {
    /**
     * The article of [url]: the stored copy, or the one read from the network. A network article is
     * stored only for a normal link while incognito is off; an incognito read stores nothing.
     */
    fun getWebArticle(url: String, privacy: Privacy): Flow<WebArticle>

    /** Deletes every stored article. */
    suspend fun clearCache()
}
