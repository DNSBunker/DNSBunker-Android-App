package org.dnsbunker.android.core

import java.io.IOException
import kotlin.random.Random
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import okio.ForwardingSource
import okio.buffer
import org.dnsbunker.android.core.BlocklistRule.Scope
import org.junit.Assert.*
import org.junit.Test

class BlocklistRulesTest {
    private fun set(vararg lines: String) =
        RuleSet.Collector(Int.MAX_VALUE).apply { for (line in lines) add(requireNotNull(BlocklistRule.parse(line)) { line }) }.finish()

    private fun RuleSet.strength(name: String) = strongest(RuleSet.levels(name))

    private fun read(text: String, limit: Int = Int.MAX_VALUE) = ListContent.read(Buffer().writeUtf8(text), limit)

    @Test fun dnsRulesInAdblockSyntaxAreUnderstood() {
        for ((line, expected) in mapOf(
            "||example.org^" to BlocklistRule("example.org"),
            "||example.org" to BlocklistRule("example.org"),
            "||example.org^|" to BlocklistRule("example.org"),
            "||Ads.EXAMPLE.org^" to BlocklistRule("ads.example.org"),
            "||bücher.example^" to BlocklistRule("xn--bcher-kva.example"),
            "||_dmarc.my-shop.example^" to BlocklistRule("_dmarc.my-shop.example"),
            "||zip^" to BlocklistRule("zip"),
            "|example.org^" to BlocklistRule("example.org", Scope.SELF),
            "|example.org|" to BlocklistRule("example.org", Scope.SELF),
            "||*.example.org^" to BlocklistRule("example.org", Scope.BELOW),
            "@@||example.org^" to BlocklistRule("example.org", allows = true),
            "@@|example.org^" to BlocklistRule("example.org", Scope.SELF, allows = true),
            "||example.org^\$important" to BlocklistRule("example.org", important = true),
            "@@||example.org^\$important" to BlocklistRule("example.org", allows = true, important = true),
        )) {
            assertEquals(line, expected, BlocklistRule.parse(line))
            assertFalse(line, BlocklistRule.isComment(line))
        }
    }

    @Test fun otherFormatsAndBrowserRulesAreIgnored() {
        for (line in listOf(
            "example.org", "*.example.org", ".example.org", "0.0.0.0 example.org", "127.0.0.1\texample.org", "::1 localhost",
            "address=/example.org/0.0.0.0", "server=/example.org/", "local-zone: \"example.org\" always_nxdomain", "example.org CNAME .", "DOMAIN-SUFFIX,example.org",
            "example.org##.banner", "example.org#@#.banner", "example.org#?#div:has(> a)", "example.org##+js(set, x, 1)", "example.org\$\$script[tag]", "##.banner",
            "||example.org^\$script", "||example.org^\$third-party,important", "||example.org^\$domain=example.net", "||example.org^\$document", "||example.org^\$removeparam=x",
            "||example.org/ads.js", "||example.org/banner/*", "||example.org^*/ads", "||example.org:8443^", "|https://example.org^", "||https://example.org^", "/ads[0-9]+/",
            "||example.org^\$dnstype=AAAA", "||example.org^\$client=192.0.2.5", "||example.org^\$dnsrewrite=192.0.2.5", "||example.org^\$denyallow=a.example.org",
            "||example.org^\$badfilter", "||example.org^\$important,badfilter", "||example.org^\$", "||example.org^\$important ", "||example.org^ # comment",
            "||ads*.example.org^", "||*^", "||*.*.example.org^", "||example.*^", "|example.org", "||192.0.2.1^", "||2001:db8::1^", "||[2001:db8::1]^",
            "||^", "||.example.org^", "||example.org.^", "||example..org^", "||exa mple.org^", "||${"a".repeat(64)}.example^", "||${"abcd.".repeat(60)}example^",
            "@@", "||", "|", "@@||", "@@|^", "@@example.org", "@@@||example.org^", "-", "\u0000", "🙂", "",
        )) assertNull(line, BlocklistRule.parse(line))
        for (line in listOf("", "!", "! Title: x", "#", "# 0.0.0.0 example.org", "[Adblock Plus 2.0]")) assertTrue(line, BlocklistRule.isComment(line))
    }

    @Test fun aRuleCoversWhatItsSyntaxSays() {
        val sets = listOf(set("||example.org^"), set("|example.org^"), set("||*.example.org^"))
        for ((name, expected) in mapOf(
            "example.org" to listOf(1, 1, 0), "www.example.org" to listOf(1, 0, 1), "a.b.example.org" to listOf(1, 0, 1),
            "notexample.org" to listOf(0, 0, 0), "example.org.example" to listOf(0, 0, 0), "org" to listOf(0, 0, 0), "" to listOf(0, 0, 0),
        )) assertEquals(name, expected, sets.map { it.strength(name) })
    }

    @Test fun exceptionsAndImportantRulesWin() {
        val rules = set("||example.org^", "@@||cdn.example.org^", "||ads.cdn.example.org^\$important", "@@|ok.ads.cdn.example.org^\$important")
        for ((name, expected) in mapOf("example.org" to 1, "cdn.example.org" to 2, "img.cdn.example.org" to 2, "x.ads.cdn.example.org" to 3,
            "ok.ads.cdn.example.org" to 4, "www.ok.ads.cdn.example.org" to 3)) assertEquals(name, expected, rules.strength(name))
        assertEquals("a stronger rule from another list stays", 4, rules.strongest(RuleSet.levels("example.org"), 4))
        assertEquals(0, RuleSet.Collector(0).finish().strength("example.org"))
    }

    @Test fun lookupsAgreeWithASimpleImplementation() {
        val random = Random(7)
        val labels = listOf("a", "b", "c", "ads", "cdn")
        fun name() = List(1 + random.nextInt(4)) { labels.random(random) }.joinToString(".")
        repeat(300) {
            val rules = List(random.nextInt(12)) { BlocklistRule(name(), Scope.entries.random(random), random.nextBoolean(), random.nextInt(4) == 0) }
            val set = RuleSet.Collector(Int.MAX_VALUE).apply { rules.forEach(::add) }.finish()
            assertEquals(rules.toSet().size, set.size)
            repeat(40) {
                val name = name()
                val expected = rules.filter { rule ->
                    rule.scope != Scope.BELOW && name == rule.domain || rule.scope != Scope.SELF && name.endsWith("." + rule.domain)
                }.maxOfOrNull { (if (it.important) 3 else 1) + if (it.allows) 1 else 0 } ?: 0
                assertEquals("$name in $rules", expected, set.strength(name))
            }
        }
    }

    @Test fun duplicatesAreFreeAndTheLimitIsExact() {
        fun twice(rules: Int) = Buffer().apply { repeat(2) { repeat(rules) { writeUtf8("||d$it.example^\n") } } }
        assertEquals(5_000, ListContent.read(twice(5_000), 5_000).rules.size)
        for ((rules, limit) in listOf(5_001 to 5_000, 1 to 0)) assertThrows(RuleSet.TooManyRules::class.java) { ListContent.read(twice(rules), limit) }
    }

    @Test fun savedRulesComeBackAndBrokenFilesDoNot() {
        val saved = Buffer().also(set("||example.org^", "@@||cdn.example.org^", "|single.example^")::write).readByteString()
        fun load(bytes: ByteString) = RuleSet.read(Buffer().write(bytes), bytes.size.toLong())
        val loaded = load(saved)
        assertEquals(listOf(1, 2, 1, 0), listOf("example.org", "cdn.example.org", "single.example", "www.single.example").map { loaded.strength(it) })
        for (broken in listOf(ByteString.EMPTY, saved.substring(0, 5), saved.substring(0, 12), saved.substring(0, saved.size - 1),
            "something else that is long enough".encodeUtf8(), ByteArray(40).toByteString())) assertThrows(IOException::class.java) { load(broken) }
        val huge = 200_000_000
        assertThrows(RuleSet.NotEnoughMemory::class.java) { RuleSet.read(Buffer().writeInt(0x424c0001).writeInt(1).writeInt(huge), 12 + huge * 8L) }
    }

    @Test fun listsMayLookLikeAnything() {
        val list = read("\uFEFF[Adblock Plus]\r\n!  Title:  My list \r\n# note\r\n\r\n||example.org^\r\n  ||example.net^  \r\nexample.com\r\n||broken..example^\r\n@@||ok.example.org^")
        assertEquals(listOf("My list", 3, 2), listOf(list.title, list.rules.size, list.skipped))
        for (text in listOf("", "\n\n", "! nothing\n")) read(text).let { assertEquals(listOf(null, 0, 0), listOf(it.title, it.rules.size, it.skipped)) }
        assertEquals(80, read("# title: ${"x".repeat(200)}").title?.length)
        assertNull("a title stands at the top", read("example.org\n".repeat(100) + "! Title: late").title)
        assertEquals(0, ListContent.read(Buffer().write(Random(1).nextBytes(200_000)), Int.MAX_VALUE).rules.size)
    }

    @Test fun overlongLinesHideNothing() {
        for (length in (2_040..2_056) + 10_000) {
            val text = "y".repeat(length) + "\n||example.org^\n" + "y".repeat(length)
            val slow = object : ForwardingSource(Buffer().writeUtf8(text)) { override fun read(sink: Buffer, byteCount: Long) = super.read(sink, 7) }
            for (list in listOf(read(text), ListContent.read(slow.buffer(), Int.MAX_VALUE)))
                assertEquals("$length", listOf(1, 2), listOf(list.rules.size, list.skipped))
        }
    }

    @Test fun progressIsReportedAndMayStopTheWork() {
        val text = List(20_000) { "||d$it.example^" }.joinToString("\n")
        val seen = mutableListOf<Int>()
        ListContent.read(Buffer().writeUtf8(text), Int.MAX_VALUE) { seen += it }
        assertEquals(listOf(0, 4096, 8192, 12288, 16384), seen)
        assertThrows(IllegalStateException::class.java) { ListContent.read(Buffer().writeUtf8(text), Int.MAX_VALUE) { check(it < 5_000) } }
    }
}
