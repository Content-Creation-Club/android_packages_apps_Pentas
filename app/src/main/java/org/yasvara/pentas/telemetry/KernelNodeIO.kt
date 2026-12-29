/*
 * SPDX-FileCopyrightText: The Yasvara Project
 * SPDX-License-Identifier: Apache-2.0
 */
package org.yasvara.pentas.telemetry

import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.File
import java.io.FileDescriptor
import java.util.concurrent.ConcurrentHashMap

/**
 * sysfs/procfs I/O with cached file descriptors and pread at offset 0: no open/close
 * or allocation per access, one reopen on EIO/EBADF. Thread-safe per node.
 */
internal object KernelNodeIO {

    private const val TAG = "KernelNodeIO"
    private const val READ_BUF_SIZE = 4096
    private const val OPEN_BACKOFF_MS = 15_000L

    /** A cached, pre-opened node handle. */
    private class NodeHandle(val path: String) {
        var fd: FileDescriptor? = null
        var nextOpenAttemptMs = 0L
        var openFailure: String? = null
        val buf = ByteArray(READ_BUF_SIZE)

        fun ensureOpen(): FileDescriptor? {
            fd?.let { return it }
            val now = SystemClock.elapsedRealtime()
            if (now < nextOpenAttemptMs) return null
            return try {
                Os.open(path, OsConstants.O_RDONLY, 0).also {
                    fd = it
                    nextOpenAttemptMs = 0L
                    openFailure = null
                }
            } catch (e: Exception) {
                openFailure = e.toString()
                // Missing/denied sysfs nodes must not be reopened on every telemetry tick.
                nextOpenAttemptMs = now + OPEN_BACKOFF_MS
                null
            }
        }

        fun close() {
            fd?.let { runCatching { Os.close(it) } }
            fd = null
        }
    }

    private val readHandles = ConcurrentHashMap<String, NodeHandle>()
    /** Nodes that already logged a failure — avoids logspam on absent hardware. */
    private val warned = ConcurrentHashMap.newKeySet<String>()

    fun exists(path: String): Boolean = File(path).exists()

    /**
     * Read the node content as a trimmed string, or null on failure.
     * Zero allocation beyond the returned String.
     */
    fun read(path: String): String? {
        val handle = readHandles.getOrPut(path) { NodeHandle(path) }
        synchronized(handle) {
            repeat(2) { attempt ->
                val fd = handle.ensureOpen()
                    ?: return failOnce(path, "open for read: ${handle.openFailure}")
                try {
                    val n = Os.pread(fd, handle.buf, 0, READ_BUF_SIZE, 0)
                    if (n <= 0) return null
                    return String(handle.buf, 0, n).trim()
                } catch (e: Exception) { // ErrnoException | InterruptedIOException
                    handle.close()
                    if (attempt == 1) return failOnce(path, "pread failed: $e")
                }
            }
        }
        return null
    }

    /** Read the node as a Long (handles trailing newline/whitespace). */
    fun readLong(path: String): Long? = read(path)?.toLongOrNull()

    /** Read the node as an Int. */
    fun readInt(path: String): Int? = read(path)?.toIntOrNull()

    /**
     * Read a space/newline separated list of Longs (e.g. scaling_available_frequencies,
     * kgsl gpu_available_frequencies).
     */
    fun readLongList(path: String): List<Long> =
        read(path)?.split(' ', '\n', '\t')?.mapNotNull { it.toLongOrNull() } ?: emptyList()

    private fun failOnce(path: String, what: String): Nothing? {
        if (warned.add(path)) Log.w(TAG, "$what failed: $path")
        return null
    }
}
