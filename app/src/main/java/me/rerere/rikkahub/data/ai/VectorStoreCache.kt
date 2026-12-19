package me.rerere.rikkahub.data.ai

import android.content.Context
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 向量存储（Vector Storage）本地缓存：
 * - 以 (嵌入模型ID, 文本内容) 的 SHA-256 为键持久化到 filesDir/vector_cache；
 * - 新写入采用紧凑二进制格式（VEC1 + 维度 + Float32 数组），同时向后兼容读取旧版纯文本格式；
 * - 带有轻量上限清理，避免长期修改记忆后遗留大量死缓存。
 */
object VectorStoreCache {
    data class Stats(
        val fileCount: Int,
        val totalBytes: Long,
    )

    private val MAGIC = byteArrayOf('V'.code.toByte(), 'E'.code.toByte(), 'C'.code.toByte(), '1'.code.toByte())
    private const val CURRENT_SCHEMA_PREFIX = "v2_asym_"
    private const val CURRENT_KEY_SCHEMA_HEADER = "v2_asym\n"
    private const val MAX_CACHE_FILES = 2500
    private const val MAX_MEMORY_CACHE_ENTRIES = 256
    private const val PRUNE_CHECK_INTERVAL = 64
    // 命中读盘时按 5 分钟节流刷新 mtime，既实现真实 LRU 又避免频繁落盘元数据
    private const val LRU_TOUCH_INTERVAL_MS = 5 * 60_000L
    // 未带当前 schema 前缀的旧版无前缀 .vec 若超过 14 天未被命中，在清理时视作死缓存淘汰
    private const val LEGACY_UNPREFIXED_TTL_MS = 14L * 24 * 60 * 60 * 1000
    private val HEX_CHARS = "0123456789abcdef".toCharArray()
    private val writeCounter = AtomicInteger(0)
    private val tmpCounter = AtomicInteger(0)
    private val memoryCache = object : LinkedHashMap<String, FloatArray>(MAX_MEMORY_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>): Boolean =
            size > MAX_MEMORY_CACHE_ENTRIES
    }

    private fun dir(context: Context): File =
        File(context.filesDir, "vector_cache").apply { if (!exists()) mkdirs() }

    fun stats(context: Context): Stats {
        val files = dir(context).listFiles { f -> f.isFile && f.name.endsWith(".vec") } ?: emptyArray()
        var bytes = 0L
        for (f in files) {
            bytes += f.length()
        }
        return Stats(fileCount = files.size, totalBytes = bytes)
    }

    fun clearAll(context: Context): Int {
        synchronized(memoryCache) {
            memoryCache.clear()
        }
        val files = dir(context).listFiles { f ->
            f.isFile && (f.name.endsWith(".vec") || f.name.endsWith(".tmp"))
        } ?: return 0
        var removed = 0
        for (f in files) {
            val isVec = f.name.endsWith(".vec")
            if (f.delete() && isVec) removed++
        }
        return removed
    }

    private fun sha256Hex(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val chars = CharArray(digest.size * 2)
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            chars[i * 2] = HEX_CHARS[v ushr 4]
            chars[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(chars)
    }

    private fun cachePrefix(key: String): String =
        if (key.startsWith(CURRENT_KEY_SCHEMA_HEADER)) CURRENT_SCHEMA_PREFIX else ""

    fun get(context: Context, key: String): FloatArray? {
        val prefix = cachePrefix(key)
        val hex = sha256Hex(key)
        val memKey = "$prefix$hex"
        synchronized(memoryCache) {
            memoryCache[memKey]?.let { return it }
        }
        val cacheDir = dir(context)
        val primary = File(cacheDir, "$memKey.vec")
        val legacy = if (prefix.isNotEmpty() && !primary.exists()) File(cacheDir, "$hex.vec") else null
        val target = when {
            primary.exists() -> primary
            legacy != null && legacy.exists() -> legacy
            else -> return null
        }
        return runCatching {
            val bytes = target.readBytes()
            val isBinary = isBinaryFormat(bytes)
            val decoded = if (isBinary) {
                decodeBinary(bytes)
            } else {
                bytes.decodeToString()
                    .split(",")
                    .mapNotNull { it.trim().toFloatOrNull() }
                    .toFloatArray()
                    .takeIf { it.isNotEmpty() }
            }
            if (decoded == null) {
                // 损坏文件直接清理
                target.delete()
                return@runCatching null
            }
            var activeFile = target
            if (target == legacy) {
                // 无损迁移已命中的旧无前缀 v2_asym 缓存到规范前缀文件名，避免误删有效缓存
                if (target.renameTo(primary)) {
                    activeFile = primary
                }
            }
            if (!isBinary) {
                // 旧版纯文本格式顺手升级为紧凑二进制 VEC1
                writeBinaryFile(primary, decoded)
                if (activeFile != primary) activeFile.delete()
                activeFile = primary
            }
            touchMtimeThrottled(activeFile)
            synchronized(memoryCache) {
                memoryCache[memKey] = decoded
            }
            decoded
        }.getOrNull()
    }

    fun put(context: Context, key: String, vector: FloatArray) {
        if (vector.isEmpty()) return
        val prefix = cachePrefix(key)
        val hex = sha256Hex(key)
        val memKey = "$prefix$hex"
        runCatching {
            val cacheDir = dir(context)
            val target = File(cacheDir, "$memKey.vec")
            writeBinaryFile(target, vector)
            synchronized(memoryCache) {
                memoryCache[memKey] = vector
            }
            if (prefix.isNotEmpty()) {
                val legacy = File(cacheDir, "$hex.vec")
                if (legacy.exists()) legacy.delete()
            }
            if (writeCounter.incrementAndGet() % PRUNE_CHECK_INTERVAL == 0) {
                pruneOverflow(cacheDir)
            }
        }
    }

    private fun writeBinaryFile(target: File, vector: FloatArray) {
        val buffer = ByteBuffer.allocate(8 + vector.size * 4).order(ByteOrder.BIG_ENDIAN)
        buffer.put(MAGIC)
        buffer.putInt(vector.size)
        for (v in vector) {
            buffer.putFloat(v)
        }
        val tmp = File(target.parentFile, "${target.name}.${tmpCounter.incrementAndGet()}.tmp")
        try {
            tmp.writeBytes(buffer.array())
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    throw IOException("Failed to rename ${tmp.name} to ${target.name}")
                }
            }
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
    }

    private fun touchMtimeThrottled(file: File) {
        val now = System.currentTimeMillis()
        if (now - file.lastModified() >= LRU_TOUCH_INTERVAL_MS) {
            file.setLastModified(now)
        }
    }

    private fun isBinaryFormat(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[0] == MAGIC[0] &&
            bytes[1] == MAGIC[1] &&
            bytes[2] == MAGIC[2] &&
            bytes[3] == MAGIC[3]

    private fun hasBinaryHeader(file: File): Boolean = runCatching {
        if (file.length() < 8L) return@runCatching false
        val header = ByteArray(4)
        file.inputStream().use { it.read(header) == 4 } &&
            header[0] == MAGIC[0] &&
            header[1] == MAGIC[1] &&
            header[2] == MAGIC[2] &&
            header[3] == MAGIC[3]
    }.getOrDefault(false)

    private fun decodeBinary(bytes: ByteArray): FloatArray? {
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        buffer.position(4)
        val dim = buffer.int
        if (dim <= 0 || bytes.size != 8 + dim * 4) return null
        return FloatArray(dim) { buffer.float }
    }

    private fun pruneOverflow(cacheDir: File) {
        val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".vec") } ?: return
        val now = System.currentTimeMillis()
        val remaining = mutableListOf<File>()
        for (f in files) {
            val isCurrentSchema = f.name.startsWith(CURRENT_SCHEMA_PREFIX)
            val isStaleLegacy = !isCurrentSchema &&
                (!hasBinaryHeader(f) || now - f.lastModified() >= LEGACY_UNPREFIXED_TTL_MS)
            if (isStaleLegacy) {
                f.delete()
            } else {
                remaining.add(f)
            }
        }
        val excess = remaining.size - MAX_CACHE_FILES
        if (excess <= 0) return
        // 优先淘汰未带当前 schema 前缀的遗留缓存，其次按真实 LRU（最近访问时间最旧）淘汰
        remaining.sortedWith(
            compareBy<File> { it.name.startsWith(CURRENT_SCHEMA_PREFIX) }
                .thenBy { it.lastModified() }
        )
            .take(excess)
            .forEach { it.delete() }
    }

    /** 余弦相似度；任一向量全零或维度不一致返回 0 */
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.isEmpty() || a.size != b.size) return 0f
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        if (na == 0f || nb == 0f) return 0f
        return dot / (kotlin.math.sqrt(na) * kotlin.math.sqrt(nb))
    }
}
