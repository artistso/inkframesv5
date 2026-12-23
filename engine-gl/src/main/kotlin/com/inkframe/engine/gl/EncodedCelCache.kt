package com.inkframe.engine.gl

/**
 * Keeps the PNG bytes of cels that have not changed since they were last saved or loaded.
 *
 * Autosave rewrites the whole archive. Without this cache every pause in drawing read back
 * and re-encoded every cel in the animation, even though usually only one had changed.
 *
 * Entries are matched by [GlSurface.contentStamp], which is unique per write across all
 * surfaces, so a recycled surface id can never return stale pixels. Least-recently-used
 * entries are dropped once [maxBytes] is exceeded. GL thread only.
 */
internal class EncodedCelCache(private val maxBytes: Long = 32L * 1024L * 1024L) {
    private class Entry(val stamp: Long, val png: ByteArray)

    private val entries = LinkedHashMap<Long, Entry>(16, 0.75f, true)

    var byteSize: Long = 0L
        private set

    fun get(surfaceId: Long, stamp: Long): ByteArray? = entries[surfaceId]?.takeIf { it.stamp == stamp }?.png

    fun put(surfaceId: Long, stamp: Long, png: ByteArray) {
        remove(surfaceId)
        if (png.size > maxBytes) return
        entries[surfaceId] = Entry(stamp, png)
        byteSize += png.size
        val oldest = entries.entries.iterator()
        while (byteSize > maxBytes && oldest.hasNext()) {
            byteSize -= oldest.next().value.png.size
            oldest.remove()
        }
    }

    fun remove(surfaceId: Long) {
        entries.remove(surfaceId)?.let { byteSize -= it.png.size }
    }

    fun clear() {
        entries.clear()
        byteSize = 0L
    }
}
