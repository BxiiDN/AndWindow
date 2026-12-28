package io.github.bxiidn.andwindow.download

import android.content.Context
import android.util.Log
import io.github.bxiidn.andwindow.R
import io.github.bxiidn.andwindow.vm.Medium
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What to download; stored next to the partial file so it can go on after a restart. */
@Serializable
data class Job(val url: String, val name: String, val language: String, val windows: Boolean, val size: Long = 0, val sha256: String? = null) {
    val fileName get() = url.substringBefore('?').substringAfterLast('/').replace(Regex("[^A-Za-z0-9._()-]"), "_").takeLast(150)
}

data class DownloadState(val job: Job, val done: Long, val total: Long, val phase: Phase, val bytesPerSecond: Long = 0, val error: String? = null) {
    enum class Phase { RUNNING, VERIFYING, PAUSED, DONE, FAILED }
    val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/** Every ISO the app knows about, finished or not, keyed by file name. One transfer runs at a time. */
class Downloads(private val context: Context) {
    val dir = File(context.filesDir, "iso").apply { mkdirs() }
    private val flow = MutableStateFlow(restore())
    val states: StateFlow<Map<String, DownloadState>> = flow.asStateFlow()
    @Volatile private var running: String? = null
    @Volatile private var cancel = false

    private fun restore(): Map<String, DownloadState> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { meta ->
        runCatching {
            val job = Json.decodeFromString<Job>(meta.readText())
            val whole = File(dir, job.fileName)
            val part = File(whole.path + ".part")
            if (whole.exists()) DownloadState(job, whole.length(), whole.length(), DownloadState.Phase.DONE)
            else DownloadState(job, part.length(), job.size, DownloadState.Phase.PAUSED)
        }.getOrNull()
    }.associateBy { it.job.fileName }

    fun start(job: Job) {
        synchronized(this) {
            if (running != null) return
            running = job.fileName
            cancel = false
        }
        File(dir, job.fileName + ".json").writeText(Json.encodeToString(Job.serializer(), job))
        set(DownloadState(job, File(dir, job.fileName + ".part").length(), job.size, DownloadState.Phase.RUNNING))
        DownloadService.start(context)
        thread(name = "download") { work(job) }
    }

    val busy get() = running != null

    fun pause() { cancel = true }

    fun delete(fileName: String) {
        if (running == fileName) return
        for (suffix in listOf("", ".part", ".json")) File(dir, fileName + suffix).delete()
        flow.update { it - fileName }
    }

    fun medium(state: DownloadState) =
        Medium(state.job.name, path = File(dir, state.job.fileName).path, language = state.job.language, windows = state.job.windows)

    private fun work(job: Job) {
        val target = File(dir, job.fileName)
        var attempt = 0
        var speedAt = System.nanoTime()
        var speedBytes = -1L
        var speed = 0L
        var last = DownloadState(job, 0, job.size, DownloadState.Phase.RUNNING)
        try {
            while (true) {
                try {
                    Fetcher().fetch(job.url, target, job.size, job.sha256, { cancel }) { done, total ->
                        val now = System.nanoTime()
                        if (speedBytes < 0) { speedBytes = done; speedAt = now }
                        val finished = done == total
                        if (now - speedAt > 700_000_000 || finished) {
                            speed = (done - speedBytes) * 1_000_000_000 / maxOf(1, now - speedAt)
                            speedAt = now; speedBytes = done; attempt = 0
                            val phase = if (finished && job.sha256 != null) DownloadState.Phase.VERIFYING else DownloadState.Phase.RUNNING
                            last = DownloadState(job, done, total, phase, speed)
                            set(last)
                        }
                    }
                    set(if (cancel) paused(job, last) else DownloadState(job, target.length(), target.length(), DownloadState.Phase.DONE))
                    return
                } catch (e: PermanentException) {
                    throw e
                } catch (e: IOException) {
                    if (cancel) { set(paused(job, last)); return }
                    if (++attempt > MAX_RETRIES) throw e
                    speedBytes = -1
                    val wake = System.nanoTime() + minOf(30L, 1L shl attempt) * 1_000_000_000
                    while (System.nanoTime() < wake && !cancel) Thread.sleep(200)
                }
            }
        } catch (e: Exception) {
            Log.w("AndWindow", "download", e)
            val message = when (e.message) {
                Fetcher.NO_SPACE -> context.getString(R.string.error_space)
                Fetcher.BAD_HASH -> context.getString(R.string.error_hash)
                else -> e.message ?: e.javaClass.simpleName
            }
            set(paused(job, last).copy(phase = DownloadState.Phase.FAILED, error = message))
        } finally {
            running = null // the service notices and ends itself
        }
    }

    private fun paused(job: Job, last: DownloadState) =
        last.copy(done = File(dir, job.fileName + ".part").length(), phase = DownloadState.Phase.PAUSED, bytesPerSecond = 0)

    private fun set(state: DownloadState) = flow.update { it + (state.job.fileName to state) }

    private companion object { const val MAX_RETRIES = 8 }
}
