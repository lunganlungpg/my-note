package com.example.data

import com.example.model.NotePageData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Saves pages in the background. While you write, the newest version of each page is stored every [intervalMs];
 * [flush] stores everything at once and is called before a note is opened, closed, exported or the app is left.
 * It runs in a scope that outlives the screen, so leaving quickly never drops the last strokes.
 */
class PageSaveQueue(
    private val save: suspend (NotePageData) -> Boolean,
    private val scope: CoroutineScope,
    private val intervalMs: Long = 400L,
) {
    private val waiting = LinkedHashMap<String, NotePageData>()
    private val writing = Mutex()
    private var timer: Job? = null

    /** Called when a page could not be stored, for example because the phone is full. The page stays queued. */
    @Volatile
    var onError: ((Throwable) -> Unit)? = null

    val hasUnsavedPages: Boolean get() = synchronized(waiting) { waiting.isNotEmpty() }

    fun submit(page: NotePageData) {
        synchronized(waiting) {
            waiting[page.id] = page
            if (timer?.isActive != true) {
                timer = scope.launch {
                    delay(intervalMs)
                    drain()
                }
            }
        }
    }

    /** Forget a page that is about to be deleted, so it isn't written back. */
    fun discard(pageId: String) {
        synchronized(waiting) { waiting.remove(pageId) }
    }

    /**
     * Runs in the queue's own scope: it finishes even when the caller is cancelled, and a caller on the main thread
     * never holds the lock that another one is waiting for.
     *
     * @return true when nothing is left unsaved.
     */
    suspend fun flush(): Boolean {
        scope.launch { drain() }.join()
        return !hasUnsavedPages
    }

    private suspend fun drain() = writing.withLock {
        while (true) {
            val page = synchronized(waiting) {
                waiting.keys.firstOrNull()?.let { waiting.remove(it) }
            } ?: return@withLock
            try {
                save(page)
            } catch (e: CancellationException) {
                putBack(page)
                throw e
            } catch (e: Exception) {
                putBack(page)
                onError?.invoke(e)
                return@withLock
            }
        }
    }

    private fun putBack(page: NotePageData) {
        synchronized(waiting) { if (page.id !in waiting) waiting[page.id] = page }
    }
}
