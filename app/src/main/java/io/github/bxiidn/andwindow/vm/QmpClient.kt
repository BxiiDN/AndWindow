package io.github.bxiidn.andwindow.vm

import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** QEMU Machine Protocol: one JSON object per line, replies in order, events in between. */
class QmpClient(input: InputStream, private val output: OutputStream, private val onEvent: (String) -> Unit) : Closeable {
    private val reader: BufferedReader = input.bufferedReader()
    private val replies = LinkedBlockingQueue<JsonObject>()
    @Volatile private var closed = false

    init {
        reader.readLine() ?: throw IOException("QMP closed before the greeting")
        Thread({ readLoop() }, "qmp").apply { isDaemon = true }.start()
        execute("qmp_capabilities")
    }

    private fun readLoop() {
        try {
            while (true) {
                val line = reader.readLine() ?: break
                val msg = Json.parseToJsonElement(line).jsonObject
                val event = msg["event"]?.jsonPrimitive?.contentOrNull
                if (event != null) onEvent(event) else replies.put(msg)
            }
        } catch (_: IOException) {
        } finally {
            closed = true
            replies.put(CLOSED)
        }
    }

    /** Blocking; keep off the main thread. */
    @Synchronized
    fun execute(command: String, seconds: Long = 60, arguments: (JsonObjectBuilder.() -> Unit)? = null): JsonObject {
        if (closed) throw IOException("QMP is closed")
        val msg = buildJsonObject {
            put("execute", command)
            if (arguments != null) putJsonObject("arguments", arguments)
        }
        output.write((msg.toString() + "\n").toByteArray())
        output.flush()
        val reply = replies.poll(seconds, TimeUnit.SECONDS) // a busy phone can stall QEMU for a while
        if (reply == null) {
            // A late reply would be taken for the answer to the next command.
            close()
            throw IOException("QMP timed out on $command")
        }
        if (reply === CLOSED) throw QmpClosed("QMP closed during $command")
        reply["error"]?.let { throw IOException("$command: ${it.jsonObject["desc"]?.jsonPrimitive?.contentOrNull}") }
        return reply
    }

    /** Bytes the guest has read from and written to all its drives since QEMU started, and those read from the answer disc. */
    data class Moved(val all: Long, val answers: Long)

    fun moved(): Moved {
        var all = 0L
        var answers = 0L
        for (drive in execute("query-blockstats")["return"]!!.jsonArray) {
            val stats = drive.jsonObject["stats"]?.jsonObject ?: continue
            val read = stats["rd_bytes"]!!.jsonPrimitive.long
            all += read + stats["wr_bytes"]!!.jsonPrimitive.long
            if (drive.jsonObject["device"]?.jsonPrimitive?.contentOrNull == "answer") answers += read
        }
        return Moved(all, answers)
    }

    /** Keeps the disk of a running machine as it is now, inside its own file. */
    fun keepSnapshot(drive: String, name: String) = execute("blockdev-snapshot-internal-sync", 900) { put("device", drive); put("name", name) }

    /** Drops an internal snapshot of a running machine's disk. Long, because losing touch with the machine would be worse. */
    fun forgetSnapshot(drive: String, name: String) = execute("blockdev-snapshot-delete-internal-sync", 900) { put("device", drive); put("name", name) }

    fun sendKey(vararg qcodes: String) = execute("send-key") {
        putJsonArray("keys") { for (k in qcodes) addJsonObject { put("type", "qcode"); put("data", k) } }
    }

    /**
     * One frame of the virtio touchscreen, in the order QEMU's own displays send it, except for their
     * button events: those would reach the tablet, not the touchscreen (qemu-0003-windows-multitouch.patch).
     */
    fun touch(contacts: List<Contact>) = execute("input-send-event") {
        putJsonArray("events") {
            fun mtt(c: Contact, kind: String, axis: String = "x", value: Int = 0) = addJsonObject {
                put("type", "mtt")
                putJsonObject("data") {
                    put("type", kind); put("slot", c.slot); put("tracking-id", if (kind == "end") -1 else c.slot)
                    put("axis", axis); put("value", value)
                }
            }
            for (c in contacts) {
                if (c.phase == Phase.END) { mtt(c, "end"); continue }
                mtt(c, if (c.phase == Phase.BEGIN) "begin" else "update")
                mtt(c, "data", "x", c.x)
                mtt(c, "data", "y", c.y)
            }
        }
    }

    enum class Phase { BEGIN, UPDATE, END }

    /** Axes run from 0 to [AXIS_MAX] whatever the display size. */
    data class Contact(val slot: Int, val phase: Phase, val x: Int, val y: Int)

    override fun close() {
        closed = true
        runCatching { output.close() }
        runCatching { reader.close() }
    }

    /** QEMU ended; its log says why. */
    class QmpClosed(message: String) : IOException(message)

    companion object {
        const val AXIS_MAX = 0x7fff
        const val MAX_CONTACTS = 10
        private val CLOSED = JsonObject(emptyMap())
    }
}
