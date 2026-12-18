package com.xledit.app.data.xlsx

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

object ImportLimits {
    const val MAX_FILE_BYTES: Long = 100L * 1024L * 1024L
    const val MAX_ZIP_UNCOMPRESSED_BYTES: Long = 400L * 1024L * 1024L
    const val MAX_ZIP_ENTRIES: Int = 5_000
    const val MAX_NON_EMPTY_CELLS: Int = 3_000_000
}

class ZipBombException(message: String) : IOException(message)

class BoundedInputStream(
    delegate: InputStream,
    private val maxTotalBytes: Long,
    private val counter: ByteCounter
) : FilterInputStream(delegate) {
    override fun read(): Int {
        val b = super.read()
        if (b != -1) counter.add(1L, maxTotalBytes)
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val n = super.read(b, off, len)
        if (n > 0) counter.add(n.toLong(), maxTotalBytes)
        return n
    }
}

class ByteCounter {
    var total: Long = 0L
        private set

    fun add(delta: Long, limit: Long) {
        total += delta
        if (total > limit) {
            throw ZipBombException("Archive uncompressed content exceeds ${limit / (1024 * 1024)} MB limit.")
        }
    }
}
