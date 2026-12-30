package de.maass.nasmixes.data.smb

import android.media.MediaDataSource
import com.hierynomus.smbj.share.File

/**
 * Random-access view of a remote file for [android.media.MediaMetadataRetriever].
 * Reads in 64 KiB blocks and keeps a few of them cached, so tag parsing only needs
 * a handful of network round trips instead of downloading the whole MP3.
 */
class SmbMediaDataSource(private val file: File, private val size: Long) : MediaDataSource() {

    private val blockSize = 64 * 1024
    private val cache = object : LinkedHashMap<Long, ByteArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>) = size > 8
    }
    var bytesRead = 0L
        private set

    override fun getSize(): Long = size

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= this.size) return -1
        var pos = position
        var off = offset
        var remaining = minOf(size.toLong(), this.size - position).toInt()
        var copied = 0
        while (remaining > 0) {
            val blockIndex = pos / blockSize
            val block = cache.getOrPut(blockIndex) { fetch(blockIndex) }
            val inBlock = (pos - blockIndex * blockSize).toInt()
            if (inBlock >= block.size) break
            val n = minOf(remaining, block.size - inBlock)
            System.arraycopy(block, inBlock, buffer, off, n)
            pos += n; off += n; remaining -= n; copied += n
        }
        return if (copied == 0) -1 else copied
    }

    private fun fetch(blockIndex: Long): ByteArray {
        val start = blockIndex * blockSize
        val len = minOf(blockSize.toLong(), size - start).toInt()
        val buf = ByteArray(len)
        var filled = 0
        while (filled < len) {
            val r = file.read(buf, start + filled, filled, len - filled)
            if (r <= 0) break
            filled += r
        }
        bytesRead += filled
        return if (filled == len) buf else buf.copyOf(filled)
    }

    override fun close() {
        cache.clear()
    }
}
