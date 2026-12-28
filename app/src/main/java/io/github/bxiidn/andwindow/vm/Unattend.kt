package io.github.bxiidn.andwindow.vm

/** Fills in `assets/autounattend.xml`, the answer file Windows Setup looks for on every attached disc. */
object Unattend {
    const val EDITION = "Windows 11 Pro"

    // Background work that a translated CPU cannot afford.
    private val TUNING = listOf(
        """reg add HKLM\SYSTEM\CurrentControlSet\Services\SysMain /v Start /t REG_DWORD /d 4 /f""",
        """reg add HKLM\SYSTEM\CurrentControlSet\Services\WSearch /v Start /t REG_DWORD /d 4 /f""",
        """reg add HKLM\SOFTWARE\Policies\Microsoft\Windows\DWM /v DisallowAnimations /t REG_DWORD /d 1 /f""",
    )

    fun build(template: String, config: VmConfig): String {
        val c = config.sanitized()
        val tuning = if (!c.tuneWindows) "" else TUNING.withIndex().joinToString("\n") { (i, cmd) ->
            """        <RunSynchronousCommand wcm:action="add"><Order>${i + 3}</Order><Path>${xml(cmd)}</Path></RunSynchronousCommand>"""
        }
        return template
            .replace("{{LANG}}", xml(c.medium?.language ?: "en-US"))
            .replace("{{EDITION}}", EDITION)
            .replace("{{USER}}", xml(c.userName))
            .replace("{{PASSWORD}}", "")
            .replace("{{TUNING}}", tuning)
    }

    private fun xml(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
