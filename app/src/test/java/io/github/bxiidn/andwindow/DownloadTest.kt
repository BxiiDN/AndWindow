package io.github.bxiidn.andwindow

import io.github.bxiidn.andwindow.download.*
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadTest {
    @get:Rule val folder = TemporaryFolder()
    private val data = ByteArray(700_000) { (it * 31 % 256).toByte() }
    private lateinit var server: ServerSocket
    private val ranges = mutableListOf<String?>()
    private var honourRange = true
    private var cutAt = -1
    private var status = 0
    private val url get() = "http://127.0.0.1:${server.localPort}/a.iso"

    /** Just enough HTTP for one request per connection; the JDK's own server is hidden from Android tests. */
    @Before fun up() {
        server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val headers = socket.getInputStream().bufferedReader().lineSequence().takeWhile { it.isNotEmpty() }.toList()
                    val range = headers.firstOrNull { it.startsWith("Range: ") }?.removePrefix("Range: ")
                    ranges += range
                    val out = socket.getOutputStream()
                    if (status != 0) { out.write("HTTP/1.1 $status X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return@use }
                    val from = if (honourRange && range != null) range.removePrefix("bytes=").removeSuffix("-").toInt() else 0
                    out.write("HTTP/1.1 ${if (from > 0) 206 else 200} OK\r\nContent-Length: ${data.size - from}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(data, from, (if (cutAt > 0) cutAt else data.size) - from)
                }
            }
        }
    }
    @After fun down() = server.close()

    private fun fetch(target: File, size: Long = data.size.toLong(), sha: String? = null, cancelled: () -> Boolean = { false }) = Fetcher().fetch(url, target, size, sha, cancelled) { _, _ -> }
    private val hash by lazy { File(folder.root, "ref").apply { writeBytes(data) }.let { Fetcher.sha256(it)!! } }

    @Test fun downloadsAndVerifies() {
        val t = File(folder.root, "a.iso"); fetch(t, sha = hash.uppercase())
        assertArrayEquals(data, t.readBytes()); assertFalse(File(t.path + ".part").exists())
    }

    @Test fun resumesAfterACut() {
        val t = File(folder.root, "a.iso"); cutAt = 300_000
        assertThrows(IOException::class.java) { fetch(t) }
        val have = File(t.path + ".part").length(); assertTrue(have in 1..300_000); assertFalse(t.exists())
        cutAt = -1; fetch(t, sha = hash)
        assertEquals("bytes=$have-", ranges.last()); assertArrayEquals(data, t.readBytes())
    }

    @Test fun startsOverWhenTheServerIgnoresRanges() {
        val t = File(folder.root, "a.iso"); File(t.path + ".part").writeBytes(ByteArray(1000)); honourRange = false
        fetch(t, sha = hash); assertArrayEquals(data, t.readBytes())
    }

    @Test fun completePartNeedsNoNetwork() {
        val t = File(folder.root, "a.iso"); File(t.path + ".part").writeBytes(data)
        fetch(t, sha = hash); assertTrue(ranges.isEmpty()); assertTrue(t.exists())
    }

    @Test fun damagedFileIsDeleted() {
        val t = File(folder.root, "a.iso")
        assertEquals(Fetcher.BAD_HASH, assertThrows(PermanentException::class.java) { fetch(t, sha = "00") }.message)
        assertFalse(t.exists()); assertFalse(File(t.path + ".part").exists())
    }

    @Test fun wrongSizeAndMissingFileAreFinal() {
        val t = File(folder.root, "a.iso")
        assertThrows(PermanentException::class.java) { fetch(t, size = 5) }
        status = 404; assertThrows(PermanentException::class.java) { fetch(t) }
        status = 503; assertFalse(assertThrows(IOException::class.java) { fetch(t) } is PermanentException)
    }

    @Test fun cancellingKeepsThePart() {
        val t = File(folder.root, "a.iso"); var n = 0
        fetch(t, cancelled = { n++ > 0 }); assertFalse(t.exists()); assertTrue(File(t.path + ".part").length() > 0)
    }

    private val catalog = Catalog.parse(File("src/main/assets/catalog.json").readText())

    @Test fun catalogIsSane() {
        assertEquals(catalog.entries.size, catalog.entries.map { it.id }.distinct().size)
        for (e in catalog.entries) {
            assertTrue(e.about.keys.containsAll(setOf("en", "in"))); assertTrue(e.page != null || e.files.isNotEmpty())
            for (u in e.files.map { it.url } + listOfNotNull(e.page)) {
                assertTrue(u.startsWith("https://")); if (e.windows) assertTrue(u, Catalog.isMicrosoft(java.net.URI(u).host))
            }
            for (f in e.files) { assertTrue(f.size > 0); f.sha256?.let { assertTrue(it.matches(Regex("[0-9a-f]{64}"))) }; if (e.windows) assertEquals(f.language, Catalog.languageOf(f.fileName)) }
        }
        assertEquals("de-DE", catalog.entries[0].bestFile(java.util.Locale.GERMANY)!!.language)
        assertEquals("en-US", catalog.entries[0].bestFile(java.util.Locale.forLanguageTag("id-ID"))!!.language)
    }

    @Test fun languagesAndHosts() {
        assertEquals("en-US", Catalog.languageOf("Win11_25H2_English_Arm64.iso")); assertEquals("en-GB", Catalog.languageOf("Win11_25H2_EnglishInternational_Arm64.iso"))
        assertEquals("pt-BR", Catalog.languageOf("Win11_25H2_BrazilianPortuguese_Arm64.iso")); assertEquals("en-US", Catalog.languageOf("mystery.iso"))
        assertTrue(Catalog.isMicrosoft("software.download.prss.microsoft.com"))
        for (bad in listOf("evilmicrosoft.com", "microsoft.com.evil.net", "", null)) assertFalse(Catalog.isMicrosoft(bad))
    }

    @Test fun fileNamesCannotLeaveTheFolder() {
        for (u in listOf("https://x.microsoft.com/a/..%2F..%2Fvm.json", "https://x.microsoft.com/a/b.iso?t=1/../../c")) {
            val name = Job(u, "n", "en-US", true).fileName
            assertFalse(name, name.contains('/') || name == ".." || name == ".")
        }
    }
}
