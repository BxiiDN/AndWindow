package io.github.bxiidn.andwindow.vm

import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Everything needed to rebuild the machine a saved session belongs to: it only fits the same hardware. */
@Serializable
data class Session(val config: VmConfig, val medium: Boolean, val kvm: Boolean, val bytes: Long, /** Bytes the current stage of an installation has read and written. */ val moved: Long = 0)

/** Writes a stopped machine to a file and brings it back, so Windows continues instead of booting. */
object SavedState {
    /** The machine must be stopped. Afterwards QEMU has let go of the disk and can only quit. */
    fun save(qmp: QmpClient, path: String) {
        prepare(qmp)
        qmp.execute("migrate", SLOW) { put("uri", "file:$path") }
        await(qmp)
    }

    /** QEMU must have been started with `-incoming defer`. The machine is stopped afterwards. */
    fun load(qmp: QmpClient, path: String) {
        prepare(qmp)
        // Without the second argument QEMU would just exit on a damaged file and take the reason along.
        qmp.execute("migrate-incoming", SLOW) { put("uri", "file:$path"); put("exit-on-error", false) }
        await(qmp)
    }

    private fun prepare(qmp: QmpClient) {
        // Every page has its place in the file and several threads work on it at once.
        qmp.execute("migrate-set-capabilities") {
            putJsonArray("capabilities") {
                for (name in listOf("mapped-ram", "multifd")) addJsonObject { put("capability", name); put("state", true) }
            }
        }
        qmp.execute("migrate-set-parameters") { put("multifd-channels", CHANNELS); put("max-bandwidth", 0) }
    }

    private fun await(qmp: QmpClient) {
        while (true) {
            val info = qmp.execute("query-migrate", SLOW)["return"]!!.jsonObject
            when (info["status"]?.jsonPrimitive?.contentOrNull) {
                "completed" -> return
                "failed", "cancelled" -> throw IOException(info["error-desc"]?.jsonPrimitive?.contentOrNull ?: "The state could not be transferred")
            }
            Thread.sleep(50)
        }
    }

    private const val CHANNELS = 4
    private const val SLOW = 600L // seconds; QEMU may not answer while it reads gigabytes from slow storage
}
