package com.hejitech.kiln.terminal

/** The pty calls in `src/main/cpp/pty.c` (decision #148). */
object Pty {
    init { System.loadLibrary("kilnpty") }

    /** Starts argv with env on a new pty in cwd; returns the master fd and the pid. */
    @JvmStatic external fun start(argv: Array<String>, env: Array<String>, cwd: String, rows: Int, cols: Int): IntArray
    @JvmStatic external fun resize(fd: Int, rows: Int, cols: Int)
    @JvmStatic external fun waitFor(pid: Int): Int
    @JvmStatic external fun hangUp(pid: Int)
}
