package io.github.bxiidn.andwindow.download

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class PermanentException(message: String) : IOException(message)

/** One resumable HTTP download. Bytes go to `<target>.part`; the final name appears only once verified. */
class Fetcher(
    private val open: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
) {
    /** Returns when done; throws [IOException] if it is worth retrying and [PermanentException] if not. */
    fun fetch(url: String, target: File, size: Long, sha256: String?, cancelled: () -> Boolean, progress: (done: Long, total: Long) -> Unit) {
        val part = File(target.path + ".part")
        var have = part.length()
        if (size > 0 && have > size) { part.delete(); have = 0 }
        if (size <= 0 || have < size) {
            val http = open(url)
            try {
                http.connectTimeout = 20_000
                http.readTimeout = 30_000
                http.setRequestProperty("Accept-Encoding", "identity")
                if (have > 0) http.setRequestProperty("Range", "bytes=$have-")
                val code = http.responseCode
                when {
                    code == 206 -> Unit
                    code == 200 -> have = 0 // the server ignored the range: start over
                    code == 416 && size <= 0 && have > 0 -> Unit
                    code == 408 || code == 429 || code >= 500 -> throw IOException("HTTP $code")
                    else -> throw PermanentException("HTTP $code")
                }
                if (code != 416) {
                    val total = if (http.contentLengthLong >= 0) have + http.contentLengthLong else size
                    if (size > 0 && total != size) throw PermanentException("The server offers $total bytes, expected $size")
                    if (total > 0 && target.parentFile!!.usableSpace < total - have + RESERVE) throw PermanentException(NO_SPACE)
                    RandomAccessFile(part, "rw").use { out ->
                        out.setLength(have)
                        out.seek(have)
                        val buffer = ByteArray(1 shl 18)
                        http.inputStream.use { input ->
                            while (true) {
                                if (cancelled()) return
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                have += n
                                progress(have, total)
                            }
                        }
                    }
                    if (total > 0 && have < total) throw IOException("The connection closed early")
                }
            } finally {
                http.disconnect()
            }
        }
        if (sha256 != null) {
            val actual = sha256(part, cancelled) ?: return
            if (!actual.equals(sha256, ignoreCase = true)) { part.delete(); throw PermanentException(BAD_HASH) }
        }
        if (!part.renameTo(target)) throw IOException("rename ${part.name}")
    }

    companion object {
        const val NO_SPACE = "no-space"
        const val BAD_HASH = "bad-hash"
        private const val RESERVE = 512L shl 20

        fun sha256(file: File, cancelled: () -> Boolean = { false }): String? {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 20)
            file.inputStream().use { input ->
                while (true) {
                    if (cancelled()) return null
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
