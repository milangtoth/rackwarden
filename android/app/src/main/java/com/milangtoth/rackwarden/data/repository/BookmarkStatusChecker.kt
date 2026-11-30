package com.milangtoth.rackwarden.data.repository

import com.milangtoth.rackwarden.data.model.Bookmark
import com.milangtoth.rackwarden.data.remote.TlsClientSelector
import com.milangtoth.rackwarden.data.remote.access.AccessInterceptor
import com.milangtoth.rackwarden.data.remote.access.AccessProfileStore
import com.milangtoth.rackwarden.data.remote.access.ForwardAuthRequiredException
import com.milangtoth.rackwarden.data.remote.access.ProxyGuard
import com.milangtoth.rackwarden.domain.model.AccessOrigin
import com.milangtoth.rackwarden.domain.model.ServiceInstance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

sealed interface BookmarkStatus {
    data object Checking : BookmarkStatus
    data class Up(val code: Int, val milliseconds: Long) : BookmarkStatus
    /** [code] is null when nothing answered. */
    data class Down(val code: Int?) : BookmarkStatus

    companion object {
        /** Up is any answer below 500, a sign-in page included; down is a server error. */
        fun of(code: Int, milliseconds: Long): BookmarkStatus = if (code < 500) Up(code, milliseconds) else Down(code)
    }
}

/** Checks whether bookmarked addresses answer. The Bookmarks screen runs it only while it is shown. */
@Singleton
class BookmarkStatusChecker @Inject constructor(
    private val instances: ServiceInstancesRepository,
    private val profiles: AccessProfileStore,
    private val clients: TlsClientSelector
) {
    private val _statuses = MutableStateFlow<Map<String, BookmarkStatus>>(emptyMap())
    /** Results by bookmark id, kept in memory only. */
    val statuses: StateFlow<Map<String, BookmarkStatus>> = _statuses

    suspend fun checkAll(bookmarks: List<Bookmark>) = coroutineScope {
        val targets = bookmarks.filter { it.checksStatus && normalized(it.url) != null }
        val wanted = targets.map { it.id }.toSet()
        _statuses.update { current ->
            current.filterKeys { it in wanted } + targets.filter { it.id !in current }.associate { it.id to BookmarkStatus.Checking }
        }
        val known = instances.getAllInstances()
        val permits = Semaphore(PARALLEL)
        targets.map { bookmark ->
            async {
                val status = permits.withPermit { check(normalized(bookmark.url)!!, known) }
                _statuses.update { if (bookmark.id in it || bookmark.id in wanted) it + (bookmark.id to status) else it }
            }
        }.awaitAll()
    }

    /**
     * When the address belongs to a service set up in the app, its proxy access and certificate
     * setting are used, so the check reaches the service itself.
     */
    private suspend fun check(url: String, known: List<ServiceInstance>): BookmarkStatus = withContext(Dispatchers.IO) {
        val origin = AccessOrigin.from(url)
        val instance = origin?.let { target ->
            known.firstOrNull { AccessOrigin.from(it.url) == target || AccessOrigin.from(it.fallbackUrl) == target }
        }
        val allowSelfSigned = instance?.allowSelfSigned ?: false
        var request = Request.Builder().url(url).get().build()
        val match = if (instance != null && origin != null) profiles.match(instance.id, origin) else null
        if (match != null && origin != null) {
            request = runCatching { AccessInterceptor.prepare(request, match.profile, origin, allowSelfSigned) }.getOrNull()
                ?.newBuilder()?.tag(ProxyGuard::class.java, ProxyGuard(origin) {})?.build()
                ?: request
        }
        val start = System.nanoTime()
        try {
            client(allowSelfSigned).newCall(request).execute().use { response ->
                BookmarkStatus.of(response.code, (System.nanoTime() - start) / 1_000_000)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: ForwardAuthRequiredException) {
            // Sent to a sign-in page: the proxy answered.
            BookmarkStatus.Up(302, (System.nanoTime() - start) / 1_000_000)
        } catch (_: Exception) {
            BookmarkStatus.Down(null)
        }
    }

    /** Keeps TLS settings and the redirect guard, without the app's own interceptors. */
    private fun client(allowSelfSigned: Boolean): OkHttpClient = clients.forAllowSelfSigned(allowSelfSigned).newBuilder()
        .apply { interceptors().clear() }
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .callTimeout(TIMEOUT_SECONDS + 2, TimeUnit.SECONDS)
        .build()

    companion object {
        const val INTERVAL_MILLIS = 60_000L
        private const val TIMEOUT_SECONDS = 5L
        private const val PARALLEL = 6

        /** Adds `https://` when the address has no scheme; null when it is not a web address. */
        fun normalized(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null
            val url = if (trimmed.contains("://")) trimmed else "https://$trimmed"
            return url.takeIf { (it.startsWith("http://") || it.startsWith("https://")) && AccessOrigin.from(it) != null }
        }
    }
}
