package io.github.bxiidn.andwindow.vm

/** JNI bridge to `launcher.c`. */
object Native {
    init { System.loadLibrary("andwindow") }

    /**
     * Must be called on a thread that then stays in [waitFor]: the child is told to terminate
     * when the thread that forked it dies.
     */
    @JvmStatic external fun spawn(argv: Array<String>, env: Array<String>, cwd: String, keepFd: Int, logFd: Int): Int
    @JvmStatic external fun waitFor(pid: Int): Int
    @JvmStatic external fun signal(pid: Int, sig: Int)

    const val SIGKILL = 9
    const val SIGTERM = 15
}
