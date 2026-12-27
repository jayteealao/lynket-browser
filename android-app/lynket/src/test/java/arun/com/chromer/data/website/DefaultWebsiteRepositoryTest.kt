package arun.com.chromer.data.website

import arun.com.chromer.data.StoreGuard
import android.app.Application
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.util.Pair
import arun.com.chromer.data.history.HistoryRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository
import arun.com.chromer.data.preferences.UserPreferencesRepository.UserPreferences
import arun.com.chromer.shared.Constants.NO_COLOR
import arun.com.chromer.shared.Privacy
import io.mockk.every
import io.mockk.mockk
import arun.com.chromer.data.website.model.WebColor
import arun.com.chromer.data.website.model.Website
import arun.com.chromer.data.website.stores.WebsiteDiskStore
import arun.com.chromer.data.website.stores.WebsiteStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import android.database.sqlite.SQLiteDiskIOException
import android.database.sqlite.SQLiteFullException
import android.util.Log
import timber.log.Timber
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * An incognito read leaves no history row and no cache entry; a normal read still writes both.
 * A lookup also tells a fetched page from one that no store and no network fetch gave. While
 * incognito is on, even a normal read stores nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DefaultWebsiteRepositoryTest {

  private val url = "https://example.com/page"
  private val site = Website(url).apply { title = "Example page" }

  private val cache = CountingStore()
  private val network = CountingStore()
  private val history = CountingHistory()
  private val settings = MutableStateFlow(UserPreferences())
  private val preferences = mockk<UserPreferencesRepository> { every { userPreferencesFlow } returns settings }
  private val repository = DefaultWebsiteRepository(cache, network, history, StoreGuard(preferences), Dispatchers.IO)

  private val errors = ErrorTree()
  private val uncaught: MutableList<Throwable> = Collections.synchronizedList(mutableListOf())
  private val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

  @Before
  fun setUp() {
    Timber.plant(errors)
    Thread.setDefaultUncaughtExceptionHandler { _, e -> uncaught += e }
  }

  @After
  fun tearDown() {
    Timber.uproot(errors)
    Thread.setDefaultUncaughtExceptionHandler(previousHandler)
  }

  /** Records every log line, and completes [firstError] with the first error's exception. */
  private class ErrorTree : Timber.Tree() {
    val firstError = CompletableDeferred<Throwable>()
    val messages: MutableList<String> = Collections.synchronizedList(mutableListOf())

    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
      messages += message
      if (priority == Log.ERROR && t != null) firstError.complete(t)
    }
  }

  @Test
  fun a_normal_read_while_incognito_is_on_stores_no_page_details() = runBlocking<Unit> {
    settings.value = UserPreferences(fullIncognitoMode = true)
    network.website = site

    val read = repository.getWebsite(url, privacy = Privacy.Normal).first()

    assertThat(read.title).isEqualTo("Example page")
    delay(SETTLE_MS)
    assertThat(cache.saves).isEmpty()
    assertThat(history.inserts).isEmpty()
  }

  @Test
  fun a_read_without_history_while_incognito_is_on_stores_nothing() = runBlocking<Unit> {
    settings.value = UserPreferences(fullIncognitoMode = true)
    network.website = site

    repository.getWebsiteWithoutHistory(url, privacy = Privacy.Normal).first()

    delay(SETTLE_MS)
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun a_normal_colour_is_stored_for_its_host() = runBlocking<Unit> {
    network.website = Website(url).apply { themeColor = "#FF0000" }

    repository.saveWebColor(url, privacy = Privacy.Normal)

    assertThat(cache.colourSaves).containsExactly("example.com")
  }

  @Test
  fun a_colour_whose_read_outlives_the_switch_to_incognito_is_not_stored() = runBlocking<Unit> {
    network.website = Website(url).apply { themeColor = "#FF0000" }
    network.onRead = { settings.value = UserPreferences(fullIncognitoMode = true) }

    val colour = repository.saveWebColor(url, privacy = Privacy.Normal)

    assertThat(colour.color).isEqualTo(NO_COLOR)
    assertThat(cache.colourSaves).isEmpty()
  }

  @Test
  fun a_page_read_during_a_delete_of_the_stored_pages_is_not_stored_after_it() = runBlocking<Unit> {
    network.website = site
    network.onRead = { runBlocking { repository.clearCache() } }

    repository.getWebsite(url, privacy = Privacy.Normal).first()

    delay(SETTLE_MS)
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun a_colour_read_during_a_delete_of_the_stored_pages_is_not_stored_after_it() = runBlocking<Unit> {
    network.website = Website(url).apply { themeColor = "#FF0000" }
    network.onRead = { runBlocking { repository.clearCache() } }

    repository.saveWebColor(url, privacy = Privacy.Normal)

    assertThat(cache.colourSaves).isEmpty()
  }

  @Test
  fun a_colour_while_incognito_is_on_is_neither_fetched_nor_stored() = runBlocking<Unit> {
    settings.value = UserPreferences(fullIncognitoMode = true)
    network.website = site

    val colour = repository.saveWebColor(url, privacy = Privacy.Normal)

    assertThat(colour.color).isEqualTo(NO_COLOR)
    assertThat(network.reads).isEqualTo(0)
    assertThat(cache.colourSaves).isEmpty()
  }

  @Test
  fun an_incognito_read_from_the_network_writes_no_history_and_no_cache() = runBlocking<Unit> {
    network.website = site

    val read = repository.getWebsiteWithoutSaving(url).first()

    assertThat(read.title).isEqualTo("Example page")
    delay(SETTLE_MS)
    assertThat(history.inserts).isEmpty()
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun an_incognito_read_from_the_cache_writes_no_history() = runBlocking<Unit> {
    cache.website = site

    val read = repository.getWebsiteWithoutSaving(url).first()

    assertThat(read.title).isEqualTo("Example page")
    delay(SETTLE_MS)
    assertThat(history.inserts).isEmpty()
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun an_incognito_read_from_history_writes_no_history() = runBlocking<Unit> {
    history.stored = site

    val read = repository.getWebsiteWithoutSaving(url).first()

    assertThat(read.title).isEqualTo("Example page")
    delay(SETTLE_MS)
    assertThat(history.inserts).isEmpty()
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun a_normal_read_from_the_network_writes_history_and_the_cache() = runBlocking<Unit> {
    network.website = site

    val read = repository.getWebsite(url, privacy = Privacy.Normal).first()

    assertThat(read.title).isEqualTo("Example page")
    withTimeout(5_000) {
      history.firstInsert.await()
      cache.firstSave.await()
    }
    assertThat(history.inserts.map { it.url }).containsExactly(url)
    assertThat(cache.saves.map { it.url }).containsExactly(url)
  }

  @Test
  fun a_normal_read_from_the_cache_writes_history() = runBlocking<Unit> {
    cache.website = site

    val read = repository.getWebsite(url, privacy = Privacy.Normal).first()

    assertThat(read.title).isEqualTo("Example page")
    withTimeout(5_000) { history.firstInsert.await() }
    assertThat(history.inserts.map { it.url }).containsExactly(url)
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun a_read_without_history_from_the_network_writes_only_the_cache() = runBlocking<Unit> {
    network.website = site

    val read = repository.getWebsiteWithoutHistory(url, privacy = Privacy.Normal).first()

    assertThat(read.title).isEqualTo("Example page")
    withTimeout(5_000) { cache.firstSave.await() }
    assertThat(cache.saves.map { it.url }).containsExactly(url)
    delay(SETTLE_MS)
    assertThat(history.inserts).isEmpty()
  }

  @Test
  fun a_lookup_from_the_network_is_fetched() = runBlocking<Unit> {
    network.website = site

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fetchFailed).isFalse()
    assertThat(lookup.website.title).isEqualTo("Example page")
  }

  @Test
  fun a_lookup_that_nothing_answers_is_failed_with_the_bare_address() = runBlocking<Unit> {
    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fetchFailed).isTrue()
    assertThat(lookup.website.url).isEqualTo(url)
    assertThat(lookup.website.title).isNull()
  }

  @Test
  fun a_failed_normal_lookup_keeps_the_visit_in_history_but_caches_nothing() = runBlocking<Unit> {
    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fetchFailed).isTrue()
    withTimeout(5_000) { history.firstInsert.await() }
    assertThat(history.inserts.map { it.url }).containsExactly(url)
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun a_failed_incognito_lookup_writes_no_history() = runBlocking<Unit> {
    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Incognito).first()

    assertThat(lookup.fetchFailed).isTrue()
    delay(SETTLE_MS)
    assertThat(history.inserts).isEmpty()
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun a_lookup_from_the_cache_says_it_did_not_read_the_network() = runBlocking<Unit> {
    cache.website = site

    assertThat(repository.lookUpWebsite(url, privacy = Privacy.Incognito).first().fromNetwork).isFalse()
  }

  @Test
  fun a_fetch_skips_the_cache_and_reads_the_network() = runBlocking<Unit> {
    cache.website = site

    val fetch = repository.fetchWebsite(url, privacy = Privacy.Incognito).first()

    assertThat(fetch.fromNetwork).isTrue()
    assertThat(fetch.fetchFailed).isTrue()
  }

  @Test
  fun a_lookup_whose_network_store_throws_is_failed() = runBlocking<Unit> {
    network.failure = IllegalStateException("offline")

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Incognito).first()

    assertThat(lookup.fetchFailed).isTrue()
    assertThat(lookup.website.url).isEqualTo(url)
  }

  @Test
  fun a_lookup_from_the_cache_or_history_is_fetched() = runBlocking<Unit> {
    cache.website = site
    assertThat(repository.lookUpWebsite(url, privacy = Privacy.Normal).first().fetchFailed).isFalse()

    cache.website = null
    history.stored = site
    assertThat(repository.lookUpWebsite(url, privacy = Privacy.Normal).first().fetchFailed).isFalse()
  }

  @Test
  fun an_incognito_lookup_from_the_network_writes_no_history_and_no_cache() = runBlocking<Unit> {
    network.website = site

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Incognito).first()

    assertThat(lookup.fetchFailed).isFalse()
    delay(SETTLE_MS)
    assertThat(history.inserts).isEmpty()
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun a_normal_lookup_from_the_network_writes_history_and_the_cache() = runBlocking<Unit> {
    network.website = site

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fetchFailed).isFalse()
    withTimeout(5_000) {
      history.firstInsert.await()
      cache.firstSave.await()
    }
    assertThat(history.inserts.map { it.url }).containsExactly(url)
    assertThat(cache.saves.map { it.url }).containsExactly(url)
  }

  @Test
  fun a_page_whose_first_lookup_failed_is_read_from_the_network_again() = runBlocking<Unit> {
    history.stored = Website(url)
    network.website = site

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fromNetwork).isTrue()
    assertThat(lookup.fetchFailed).isFalse()
    assertThat(lookup.website.title).isEqualTo("Example page")
    withTimeout(5_000) {
      history.firstInsert.await()
      cache.firstSave.await()
    }
    assertThat(history.inserts.map { it.title }).containsExactly("Example page")
    assertThat(cache.saves.map { it.url }).containsExactly(url)
  }

  @Test
  fun a_page_that_fails_again_is_still_failed_and_counts_one_visit() = runBlocking<Unit> {
    history.stored = Website(url)

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fetchFailed).isTrue()
    delay(SETTLE_MS)
    assertThat(history.inserts.map { it.url }).containsExactly(url)
    assertThat(cache.saves).isEmpty()
  }

  @Test
  fun a_fetched_page_without_a_title_is_known_from_history() = runBlocking<Unit> {
    history.stored = Website(url).apply { canonicalUrl = url }

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fromNetwork).isFalse()
    assertThat(lookup.fetchFailed).isFalse()
  }

  @Test
  fun a_fetch_after_the_lookup_of_a_known_site_adds_no_second_visit() = runBlocking<Unit> {
    history.stored = site
    network.website = site

    repository.lookUpWebsite(url, privacy = Privacy.Normal).first()
    repository.fetchWebsite(url, privacy = Privacy.Normal).first()

    withTimeout(5_000) { cache.firstSave.await() }
    delay(SETTLE_MS)
    assertThat(history.inserts).hasSize(1)
    assertThat(cache.saves).hasSize(1)
  }

  @Test
  fun a_fetch_that_fails_after_the_lookup_adds_no_second_visit() = runBlocking<Unit> {
    history.stored = site

    repository.lookUpWebsite(url, privacy = Privacy.Normal).first()
    val fetch = repository.fetchWebsite(url, privacy = Privacy.Normal).first()

    assertThat(fetch.fetchFailed).isTrue()
    delay(SETTLE_MS)
    assertThat(history.inserts).hasSize(1)
  }

  @Test
  fun a_site_colour_stored_before_a_start_is_used_without_a_network_read() = runBlocking<Unit> {
    val app = ApplicationProvider.getApplicationContext<Application>()
    WebsiteDiskStore(app).saveWebsiteColor("example.com", GREEN)
    val afterStart = DefaultWebsiteRepository(WebsiteDiskStore(app), network, history, StoreGuard(preferences), Dispatchers.IO)

    val colour = withContext(Dispatchers.IO) {
      afterStart.getWebsiteColorSync("https://example.com/other", Privacy.Normal)
    }

    assertThat(colour).isEqualTo(GREEN)
    delay(SETTLE_MS)
    assertThat(network.reads).isEqualTo(0)
  }

  @Test
  fun a_slow_colour_store_does_not_hold_the_caller() = runBlocking<Unit> {
    val slow = CountingStore().apply { colourDelayMs = 5_000 }
    val slowRepository = DefaultWebsiteRepository(slow, network, history, StoreGuard(preferences), Dispatchers.IO)

    val started = System.nanoTime()
    val colour = withContext(Dispatchers.IO) { slowRepository.getWebsiteColorSync(url, Privacy.Normal) }
    val waitedMs = (System.nanoTime() - started) / 1_000_000

    assertThat(colour).isEqualTo(NO_COLOR)
    assertThat(waitedMs).isLessThan(2_000L)
  }

  @Test
  fun a_visit_fetched_from_the_network_saves_the_colour_the_page_declares() = runBlocking<Unit> {
    network.website = Website(url).apply { themeColor = "#FF0000" }

    repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    withTimeout(5_000) { history.firstInsert.await() }
    assertThat(cache.colourSaves).containsExactly("example.com")
  }

  @Test
  fun a_fresh_read_of_a_known_page_saves_the_colour_the_page_declares() = runBlocking<Unit> {
    network.website = Website(url).apply { themeColor = "#FF0000" }

    repository.fetchWebsite(url, privacy = Privacy.Normal).first()

    withTimeout(5_000) { cache.firstColourSave.await() }
    assertThat(cache.colourSaves).containsExactly("example.com")
  }

  @Test
  fun an_incognito_visit_saves_no_colour() = runBlocking<Unit> {
    network.website = Website(url).apply { themeColor = "#FF0000" }

    repository.lookUpWebsite(url, privacy = Privacy.Incognito).first()

    delay(SETTLE_MS)
    assertThat(cache.colourSaves).isEmpty()
  }

  @Test
  fun a_history_write_that_fails_for_a_stored_page_is_logged_and_the_page_opens() = runBlocking<Unit> {
    history.insertFailure = SQLiteFullException("database or disk is full")
    cache.website = site

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.website.title).isEqualTo("Example page")
    assertThat(withTimeout(5_000) { errors.firstError.await() }).isInstanceOf(SQLiteFullException::class.java)
    assertThat(uncaught).isEmpty()
    assertThat(errors.messages.none { it.contains(url) }).isTrue()
  }

  @Test
  fun a_history_write_that_fails_for_a_fetched_page_is_logged_and_the_page_opens() = runBlocking<Unit> {
    history.insertFailure = SQLiteFullException("database or disk is full")
    network.website = site

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fetchFailed).isFalse()
    assertThat(withTimeout(5_000) { errors.firstError.await() }).isInstanceOf(SQLiteFullException::class.java)
    assertThat(cache.saves.map { it.url }).containsExactly(url)
    assertThat(uncaught).isEmpty()
    assertThat(errors.messages.none { it.contains(url) }).isTrue()
  }

  @Test
  fun a_visit_write_that_fails_for_a_failed_page_is_logged() = runBlocking<Unit> {
    history.insertFailure = SQLiteFullException("database or disk is full")

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fetchFailed).isTrue()
    assertThat(withTimeout(5_000) { errors.firstError.await() }).isInstanceOf(SQLiteFullException::class.java)
    assertThat(uncaught).isEmpty()
  }

  @Test
  fun a_history_that_cannot_be_read_falls_through_to_the_network() = runBlocking<Unit> {
    history.getFailure = SQLiteDiskIOException("disk I/O error")
    network.website = site

    val lookup = repository.lookUpWebsite(url, privacy = Privacy.Normal).first()

    assertThat(lookup.fetchFailed).isFalse()
    assertThat(lookup.website.title).isEqualTo("Example page")
    assertThat(errors.messages.none { it.contains(url) }).isTrue()
  }

  @Test
  fun concurrent_reads_of_one_page_fetch_it_once() = runTest {
    network.gate = CompletableDeferred()
    network.website = Website(url).apply {
      title = "Example page"
      themeColor = "#FF0000"
    }
    val shared = DefaultWebsiteRepository(cache, network, history, StoreGuard(preferences), StandardTestDispatcher(testScheduler))

    val lookup = async { shared.lookUpWebsite(url, Privacy.Normal).first() }
    val colour = async { shared.saveWebColor(url, Privacy.Normal) }
    advanceUntilIdle()

    assertThat(network.reads).isEqualTo(1)
    network.gate!!.complete(Unit)
    advanceUntilIdle()
    assertThat(lookup.await().website.title).isEqualTo("Example page")
    assertThat(colour.await().color).isEqualTo(0xFFFF0000.toInt())
    assertThat(cache.colourSaves).isNotEmpty()
    assertThat(cache.colourSaves.toSet()).containsExactly("example.com")
  }

  @Test
  fun a_read_after_the_shared_read_ended_fetches_the_page_again() = runTest {
    network.website = site
    val shared = DefaultWebsiteRepository(cache, network, history, StoreGuard(preferences), StandardTestDispatcher(testScheduler))

    shared.lookUpWebsite(url, Privacy.Normal).first()
    advanceUntilIdle()
    val second = shared.lookUpWebsite(url, Privacy.Normal).first()

    assertThat(second.website.title).isEqualTo("Example page")
    assertThat(network.reads).isEqualTo(2)
  }

  @Test
  fun a_store_that_answers_at_once_is_read_for_each_lookup() = runTest {
    network.website = site
    val shared = DefaultWebsiteRepository(cache, network, history, StoreGuard(preferences), UnconfinedTestDispatcher(testScheduler))

    val first = shared.lookUpWebsite(url, Privacy.Incognito).first()
    val second = shared.lookUpWebsite(url, Privacy.Incognito).first()

    assertThat(first.fetchFailed).isFalse()
    assertThat(second.fetchFailed).isFalse()
    assertThat(network.reads).isEqualTo(2)
  }

  @Test
  fun a_shared_read_that_fails_fails_every_waiter() = runTest {
    network.gate = CompletableDeferred()
    network.failure = IllegalStateException("offline")
    val shared = DefaultWebsiteRepository(cache, network, history, StoreGuard(preferences), StandardTestDispatcher(testScheduler))

    val first = async { shared.lookUpWebsite(url, Privacy.Incognito).first() }
    val second = async { shared.lookUpWebsite(url, Privacy.Incognito).first() }
    advanceUntilIdle()
    network.gate!!.complete(Unit)
    advanceUntilIdle()

    assertThat(network.reads).isEqualTo(1)
    assertThat(first.await().fetchFailed).isTrue()
    assertThat(second.await().fetchFailed).isTrue()
  }

  private class CountingStore : WebsiteStore {
    @Volatile var website: Website? = null
    @Volatile var failure: Throwable? = null
    val saves: MutableList<Website> = Collections.synchronizedList(mutableListOf())
    val firstSave = CompletableDeferred<Unit>()
    val colourSaves: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val firstColourSave = CompletableDeferred<Unit>()
    @Volatile var reads = 0
    @Volatile var onRead: () -> Unit = {}
    @Volatile var colourDelayMs = 0L
    @Volatile var gate: CompletableDeferred<Unit>? = null

    override fun getWebsite(url: String): Flow<Website?> {
      reads++
      onRead()
      val waitFor = gate
      if (waitFor != null) {
        return flow {
          waitFor.await()
          failure?.let { throw it }
          emit(website)
        }
      }
      return failure?.let { error -> flow { throw error } } ?: flowOf(website)
    }

    override suspend fun saveWebsite(website: Website): Website {
      saves += website
      firstSave.complete(Unit)
      return website
    }

    override suspend fun clearCache() = Unit

    override suspend fun getWebsiteColor(url: String): WebColor {
      if (colourDelayMs == 0L) throw UnsupportedOperationException()
      delay(colourDelayMs)
      return WebColor("example.com", NO_COLOR)
    }

    override suspend fun saveWebsiteColor(host: String, color: Int): WebColor {
      colourSaves += host
      firstColourSave.complete(Unit)
      return WebColor(host, color)
    }

    override fun getWebsiteIconAndColor(website: Website, privacy: Privacy): Pair<Bitmap, Int> =
      throw UnsupportedOperationException()

    override fun getWebsiteRoundIconAndColor(website: Website, privacy: Privacy): Pair<Drawable, Int> =
      throw UnsupportedOperationException()

    override fun getWebsiteIconWithPlaceholderAndColor(website: Website, privacy: Privacy): Pair<Bitmap, Int> =
      throw UnsupportedOperationException()
  }

  private class CountingHistory : HistoryRepository {
    @Volatile var stored: Website? = null
    @Volatile var insertFailure: Throwable? = null
    @Volatile var getFailure: Throwable? = null
    val inserts: MutableList<Website> = Collections.synchronizedList(mutableListOf())
    val firstInsert = CompletableDeferred<Unit>()

    override suspend fun get(website: Website): Website? {
      getFailure?.let { throw it }
      return stored
    }

    override suspend fun insert(website: Website) {
      insertFailure?.let { throw it }
      inserts += website
      firstInsert.complete(Unit)
    }

    override suspend fun search(text: String): List<Website> = emptyList()
  }

  private companion object {
    /** The repository writes on its own background scope; this window lets a late write land. */
    const val SETTLE_MS = 300L

    val GREEN = 0xFF0B6E4F.toInt()
  }
}
