package org.dnsbunker.android.core

import java.io.IOException
import java.net.IDN
import java.util.Arrays
import java.util.Locale
import okio.BufferedSink
import okio.BufferedSource

internal data class BlocklistRule(val domain: String, val scope: Scope = Scope.ALL, val allows: Boolean = false, val important: Boolean = false) {
    enum class Scope { ALL, SELF, BELOW }

    companion object {
        fun parse(line: String): BlocklistRule? {
            val allows = line.startsWith("@@")
            var at = if (allows) 2 else 0
            val below = line.startsWith("||", at)
            if (!below && !line.startsWith("|", at)) return null
            at += if (below) 2 else 1
            val onlyBelow = below && line.startsWith("*.", at)
            if (onlyBelow) at += 2
            var end = at
            while (end < line.length && line[end] != '^' && line[end] != '|' && line[end] != '$') end++
            val domain = domain(line.substring(at, end)) ?: return null
            var rest = end
            if (rest < line.length && line[rest] == '^') rest++
            if (rest < line.length && line[rest] == '|') rest++
            if (!below && rest == end) return null
            val important = rest < line.length
            if (important && line.substring(rest) != "\$important") return null
            return BlocklistRule(domain, if (onlyBelow) Scope.BELOW else if (below) Scope.ALL else Scope.SELF, allows, important)
        }

        fun isComment(line: String): Boolean = line.isEmpty() || line[0] == '!' || line[0] == '#' || line[0] == '['

        private fun domain(text: String): String? {
            val name = if (text.all { it.code < 128 }) text.lowercase(Locale.ROOT)
                else try { IDN.toASCII(text, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT) } catch (_: IllegalArgumentException) { return null }
            if (name.length > 253) return null
            var label = 0
            var letters = false
            for (c in name) {
                when (c) {
                    in 'a'..'z' -> letters = true
                    in '0'..'9', '-', '_' -> { }
                    '.' -> { if (label == 0) return null; label = -1; letters = false }
                    else -> return null
                }
                if (++label > 63) return null
            }
            return name.takeIf { label > 0 && letters }
        }
    }
}

internal class RuleSet(private val kinds: Int, private val hashes: LongArray) {
    val size: Int get() = hashes.size

    fun strongest(levels: LongArray, known: Int = 0): Int {
        var best = known
        for (kind in 0 until KINDS) {
            if (kinds ushr kind and 1 == 0 || strength(kind) <= best) continue
            val range = when (BlocklistRule.Scope.entries[kind / 4]) {
                BlocklistRule.Scope.ALL -> levels.indices
                BlocklistRule.Scope.SELF -> levels.lastIndex..levels.lastIndex
                BlocklistRule.Scope.BELOW -> 0 until levels.lastIndex
            }
            if (range.any { Arrays.binarySearch(hashes, seal(levels[it], kind)) >= 0 }) best = strength(kind)
        }
        return best
    }

    fun write(sink: BufferedSink) {
        sink.writeInt(FORMAT).writeInt(kinds).writeInt(hashes.size)
        for (hash in hashes) sink.writeLong(hash)
    }

    class Collector(private val limit: Int) {
        private var kinds = 0
        private var hashes = LongArray(1024)
        private var size = 0

        fun add(rule: BlocklistRule) {
            if (size == hashes.size) {
                clean()
                if (size > hashes.size / 2) {
                    reserve(hashes.size * 2L)
                    hashes = hashes.copyOf(hashes.size * 2)
                }
            }
            val kind = rule.scope.ordinal * 4 + (if (rule.important) 2 else 0) + if (rule.allows) 1 else 0
            kinds = kinds or (1 shl kind)
            hashes[size++] = seal(levels(rule.domain).last(), kind)
        }

        fun finish(): RuleSet {
            clean()
            return RuleSet(kinds, hashes.copyOf(size))
        }

        private fun clean() {
            Arrays.sort(hashes, 0, size)
            var kept = 0
            for (index in 0 until size) if (index == 0 || hashes[index] != hashes[index - 1]) hashes[kept++] = hashes[index]
            size = kept
            if (size > limit) throw TooManyRules()
        }
    }

    class TooManyRules : IOException("Too many rules")
    class NotEnoughMemory : IOException("Not enough memory")

    companion object {
        private const val FORMAT = 0x424c0001
        private const val HEADER = 12L
        private const val KINDS = 12

        private fun reserve(numbers: Long) {
            val runtime = Runtime.getRuntime()
            if (numbers * 8 > (runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory()) / 2) throw NotEnoughMemory()
        }

        private fun strength(kind: Int) = 1 + kind % 4

        fun levels(name: String): LongArray {
            val levels = LongArray(name.count { it == '.' } + 1)
            var hash = -0x340d631b7bdddcdbL
            var level = 0
            for (index in name.indices.reversed()) {
                if (name[index] == '.') levels[level++] = hash
                hash = (hash xor name[index].code.toLong()) * 0x100000001b3L
            }
            levels[level] = hash
            return levels
        }

        private fun seal(level: Long, kind: Int): Long {
            var hash = level + kind * -0x61c8864680b583ebL
            hash = (hash xor (hash ushr 33)) * -0xae502812aa7333L
            hash = (hash xor (hash ushr 33)) * -0x3b314601e57a13adL
            return hash xor (hash ushr 33)
        }

        fun read(source: BufferedSource, bytes: Long): RuleSet {
            if (source.readInt() != FORMAT) throw IOException("Unknown format")
            val kinds = source.readInt()
            val size = source.readInt()
            if (HEADER + size * 8L != bytes) throw IOException("Broken file")
            reserve(size.toLong())
            return RuleSet(kinds, LongArray(size) { source.readLong() })
        }
    }
}

internal class ListContent(val title: String?, val rules: RuleSet, val skipped: Int) {
    companion object {
        private const val MAX_LINE = 2048L
        private const val HEADER_LINES = 100
        private const val MAX_TITLE = 80
        private val titleLine = Regex("""[!#]\s*Title:\s*(\S.*)""", RegexOption.IGNORE_CASE)

        fun read(source: BufferedSource, limit: Int, progress: (Int) -> Unit = {}): ListContent {
            val rules = RuleSet.Collector(limit)
            var title: String? = null
            var lines = 0
            var found = 0
            var skipped = 0
            while (true) {
                val line = (nextLine(source) ?: break).removePrefix("\uFEFF").trim()
                if (lines++ % 4096 == 0) progress(found)
                if (title == null && lines <= HEADER_LINES) title = titleLine.matchEntire(line)?.groupValues?.get(1)?.take(MAX_TITLE)
                if (BlocklistRule.isComment(line)) continue
                val rule = BlocklistRule.parse(line)
                if (rule == null) skipped++ else { rules.add(rule); found++ }
            }
            return ListContent(title, rules.finish(), skipped)
        }

        private fun nextLine(source: BufferedSource): String? {
            if (source.exhausted()) return null
            if (source.indexOf(NEWLINE, 0, MAX_LINE) >= 0) return source.readUtf8LineStrict(MAX_LINE)
            if (!source.request(MAX_LINE)) return source.readUtf8()
            while (true) {
                val end = source.indexOf(NEWLINE, 0, MAX_LINE)
                if (end >= 0) { source.skip(end + 1); return "…" }
                if (!source.request(MAX_LINE)) { source.readByteString(); return "…" }
                source.skip(MAX_LINE)
            }
        }

        private const val NEWLINE = '\n'.code.toByte()
    }
}
