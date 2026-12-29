package io.github.bxiidn.andwindow.vm

/** Fills in `assets/autounattend.xml`, the answer file Windows Setup looks for on every attached disc. */
object Unattend {
    const val EDITION = "Windows 11 Pro"

    // Background work that a translated processor cannot afford, most of it at sign-in.
    private val TUNING = listOf("SysMain", "WSearch", "DiagTrack", "MapsBroker").map {
        reg("""SYSTEM\CurrentControlSet\Services\$it""", "Start", 4)
    } + listOf(
        reg("""SOFTWARE\Policies\Microsoft\Windows\DWM""", "DisallowAnimations", 1),
        reg("""SOFTWARE\Policies\Microsoft\Dsh""", "AllowNewsAndInterests", 0),
        reg("""SOFTWARE\Policies\Microsoft\Windows\CloudContent""", "DisableWindowsConsumerFeatures", 1),
        reg("""SOFTWARE\Policies\Microsoft\Edge""", "StartupBoostEnabled", 0),
        reg("""SOFTWARE\Policies\Microsoft\Edge""", "BackgroundModeEnabled", 0),
        // Updates still arrive, but only when the user asks: unpacking one can take hours here.
        reg("""SOFTWARE\Policies\Microsoft\Windows\WindowsUpdate\AU""", "AUOptions", 2),
    )

    // Run at the first sign-in, where a failure cannot spoil an installation that took hours.
    private val LOGON = listOf(
        "bcdedit /timeout 0",
        // Android may end the machine without warning; do not answer that with a slow repair attempt.
        "bcdedit /set {default} bootstatuspolicy IgnoreAllFailures",
    )

    // Windows keeps the size it first saw and puts black bars around it when the display setting changes later.
    private const val SCREEN =
        """schtasks /create /f /tn AndWindowScreen /ru SYSTEM /sc onlogon /tr "reg delete HKLM\SYSTEM\CurrentControlSet\Control\GraphicsDrivers\Configuration /f""""

    /** The second one: Windows would want a new password after 42 days, even for an account without one. */
    private val ALWAYS = listOf(SCREEN, "net accounts /maxpwage:unlimited")

    // A saved session wakes up with an old clock: let Windows look at the time often and accept any jump.
    private val CLOCK = listOf(
        reg("""SYSTEM\CurrentControlSet\Services\W32Time""", "Start", 2),
        reg("""SYSTEM\CurrentControlSet\Services\W32Time\TimeProviders\NtpClient""", "SpecialPollInterval", 300),
        reg("""SYSTEM\CurrentControlSet\Services\W32Time\Config""", "MaxPosPhaseCorrection", 0xFFFFFFFF),
    )

    private fun reg(key: String, name: String, value: Long) = "reg add HKLM\\$key /v $name /t REG_DWORD /d $value /f"
    private fun reg(key: String, name: String, value: Int) = reg(key, name, value.toLong())

    fun build(template: String, config: VmConfig): String {
        val c = config.sanitized()
        val tuning = (CLOCK + if (c.tuneWindows) TUNING else emptyList()).withIndex().joinToString("\n") { (i, cmd) ->
            """        <RunSynchronousCommand wcm:action="add"><Order>${i + 3}</Order><Path>${xml(cmd)}</Path></RunSynchronousCommand>"""
        }
        val logon = (ALWAYS + if (c.tuneWindows) LOGON else emptyList()).withIndex().joinToString("\n") { (i, cmd) ->
            """        <SynchronousCommand wcm:action="add"><Order>${i + 6}</Order><CommandLine>cmd /c ${xml(cmd)}</CommandLine></SynchronousCommand>"""
        }
        return template
            .replace("{{LANG}}", xml(c.medium?.language ?: "en-US"))
            .replace("{{EDITION}}", EDITION)
            .replace("{{USER}}", xml(c.userName))
            .replace("{{PASSWORD}}", "")
            .replace("{{TUNING}}", tuning)
            .replace("{{LOGON}}", logon)
    }

    /** The way out when Windows' first-time setup keeps restarting: does what the rest of the answer file would have done. */
    fun repair(template: String, config: VmConfig): String {
        val c = config.sanitized()
        return template
            .replace("{{USER}}", c.userName)
            .replace("{{LOGON}}", (ALWAYS + if (c.tuneWindows) LOGON else emptyList()).joinToString("\n"))
            .replace("\r\n", "\n").replace("\n", "\r\n")
    }

    /** Typed into the black window that Shift+F10 opens; the disc's letter depends on what else is attached. */
    const val REPAIR = "for %a in (d e f g h) do %a:\\repair\n"

    private fun xml(s: String) =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
