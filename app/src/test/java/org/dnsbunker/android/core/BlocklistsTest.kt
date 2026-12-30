package org.dnsbunker.android.core

import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.dnsbunker.android.core.BlocklistProblem.*
import org.dnsbunker.android.core.ListServer.Companion.list
import org.dnsbunker.android.core.ListServer.Companion.rules
import org.dnsbunker.android.core.ListServer.Companion.status
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.fakes.RoboCursor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BlocklistsTest {
    private val context = RuntimeEnvironment.getApplication()
    private val folder = File(context.filesDir, "blocklists")
    private val server = ListServer { list("! Title: Pro\n||ads.example^\n@@||ok.ads.example^\nexample.com\n") }
    private val address = "https://lists.example/dns/pro.txt"

    @After fun stop() {
        until { true }
        server.close()
    }

    private fun until(what: String = "idle", ready: (BlocklistState) -> Boolean): BlocklistState = runBlocking {
        try { withTimeout(20_000) { Blocklists.state.first { it.loading == null && ready(it) } } }
        catch (error: Exception) { throw AssertionError("$what: ${Blocklists.state.value}", error) }
    }

    private fun lists() = Blocklists.state.value.lists

    private fun add(input: String = address): Blocklist {
        val known = lists().size
        Blocklists.add(context, input)
        return until(input) { it.lists.size == known + 1 }.lists.last()
    }

    private fun fail(input: String = address): BlocklistProblem? {
        Blocklists.report(null)
        val known = lists()
        Blocklists.add(context, input)
        val problem = until(input) { it.problem != null }.problem
        assertEquals("nothing is added", known, lists())
        assertEquals(known.size, folder.listFiles().orEmpty().count { it.extension == "rules" })
        return problem
    }

    private fun refresh(list: Blocklist): Blocklist {
        val asked = server.requests.size
        Blocklists.refresh(context, list.id)
        until(list.name) { server.requests.size > asked }
        return lists().single { it.id == list.id }
    }

    private fun blocks(name: String) = runBlocking { Blocklists.blocks(name) }

    private fun expert(on: Boolean = true) = UserSettings(context).update { it.copy(blocklists = it.blocklists.copy(expert = on)) }

    private fun held(gate: CountDownLatch): Response.Builder {
        val body = object : ForwardingSource(Buffer().writeUtf8(rules(20_000))) {
            override fun read(sink: Buffer, byteCount: Long): Long { gate.await(10, TimeUnit.SECONDS); return super.read(sink, byteCount) }
        }
        return status(200).body(body.buffer().asResponseBody())
    }

    @Test fun aListBlocksAtOnceAndSurvivesARestart() {
        val list = add("lists.example/dns/pro.txt")
        assertEquals(listOf("Pro", address, 2, 1, null), listOf(list.name, list.address, list.rules, list.skipped, list.problem))
        repeat(2) {
            assertEquals(listOf(true, true, false, false), listOf("ads.example", "www.ads.example", "ok.ads.example", "example.com").map(::blocks))
            assertEquals(listOf(list), Blocklists.blockedBy("www.ads.example"))
            assertEquals(emptyList<Blocklist>(), Blocklists.blockedBy("ok.ads.example") + Blocklists.blockedBy("example.com"))
            assertEquals(listOf(list), lists())
            Blocklists.load(context)
        }
    }

    @Test fun anExceptionAppliesToAllLists() {
        add()
        server.answer = { list("@@||www.ads.example^\n||ads.example^\n||other.example^\$important\n") }
        val second = add("https://lists.example/second")
        assertEquals("second", second.name)
        assertEquals(listOf(true, false, true), listOf("ads.example", "www.ads.example", "other.example").map(::blocks))
        assertEquals(listOf("Pro", "second"), Blocklists.blockedBy("ads.example").map { it.name })
        assertEquals(listOf("second"), Blocklists.blockedBy("other.example").map { it.name })
        assertEquals(emptyList<Blocklist>(), Blocklists.blockedBy("www.ads.example"))
    }

    @Test fun addressesAreAcceptedTheWayPeopleCopyThem() {
        for ((input, expected) in mapOf(
            " https://Lists.Example/pro.txt#top " to "https://lists.example/pro.txt",
            "lists.example/a b?x=1" to "https://lists.example/a%20b?x=1",
            "github.com/user/repo/blob/main/blob/list.txt" to "https://github.com/user/repo/raw/main/blob/list.txt",
            "https://gitlab.com/user/repo/-/blob/main/list.txt" to "https://gitlab.com/user/repo/-/raw/main/list.txt",
            "https://codeberg.org/user/repo/src/branch/main/list.txt" to "https://codeberg.org/user/repo/raw/branch/main/list.txt",
            "https://raw.githubusercontent.com/user/repo/main/blob/x" to "https://raw.githubusercontent.com/user/repo/main/blob/x",
        )) assertEquals(input, expected, Blocklists.address(input))
        for (input in listOf("", " ", "http://lists.example/pro.txt", "localhost/list", "https://", "file:///sdcard/list.txt", "just some text", "||example.org^"))
            assertNull(input, Blocklists.address(input))
    }

    @Test fun redirectsAreFollowedOnlyToPublicHttpsHosts() {
        fun moved(to: String) = status(302).header("Location", to)
        server.answer = { if (it.url.host == "lists.example") moved("https://mirror.example/pro.txt") else list("||moved.example^") }
        add()
        assertTrue(blocks("moved.example"))
        assertEquals(listOf("lists.example", "mirror.example"), server.requests.map { it.url.host })
        for (target in listOf("http://mirror.example/x", "https://192.168.1.1/x", "https://[fd00::1]/x", "https://router/x", "file:///data/x")) {
            server.requests.clear()
            server.answer = { moved(target) }
            assertEquals(target, UNREACHABLE, fail("https://lists.example/second"))
            assertEquals(target, 1, server.requests.size)
        }
        server.requests.clear()
        server.answer = { moved("https://lists.example/loop") }
        assertEquals(UNREACHABLE, fail("https://lists.example/loop"))
        assertEquals(6, server.requests.size)
    }

    @Test fun whatCannotBeAListIsRefusedWithAReason() {
        assertEquals(ADDRESS, fail("http://lists.example/dns/pro.txt"))
        for (code in listOf(204, 304, 404, 500)) {
            server.answer = { status(code) }
            assertEquals("$code", if (code == 204) NO_RULES else UNREACHABLE, fail())
        }
        server.answer = { throw IOException("offline") }
        assertEquals(UNREACHABLE, fail())
        for (text in listOf("<!DOCTYPE html><html><body>Not found</body></html>", "0.0.0.0 example.org\n", "example.org\nexample.net\n", "example.org##.banner\n||example.org^\$script\n")) {
            server.answer = { list(text) }
            assertEquals(text, NO_RULES, fail())
        }
        server.answer = { list("||ads.example^") }
        add()
        assertEquals(DUPLICATE, fail(" HTTPS://LISTS.example/dns/pro.txt"))
        Blocklists.report(null)
        assertNull(Blocklists.state.value.problem)
    }

    @Test fun theLimitsHoldUntilTheExpertLiftsThem() {
        server.answer = { list(rules(Blocklists.MAX_RULES - 1)) }
        add()
        server.answer = { list(rules(2, "more")) }
        assertEquals(TOO_MANY_RULES, fail("https://lists.example/more"))
        server.answer = { list("||more0.example^") }
        add("https://lists.example/more")
        assertTrue(Blocklists.state.value.withinLimits)
        assertEquals(Blocklists.MAX_RULES, Blocklists.state.value.rules)
        assertEquals("nothing fits anymore", TOO_MANY_RULES, fail("https://lists.example/third"))
        expert()
        server.answer = { list(rules(Blocklists.MAX_RULES + 1, "x")) }
        add("https://lists.example/third")
        assertFalse(Blocklists.state.value.withinLimits)
        assertTrue(listOf("d0.example", "more0.example", "www.x500000.example").all(::blocks))
        assertFalse(blocks("x500001.example"))
    }

    @Test fun onlyTheExpertHasMoreThanTenLists() {
        repeat(Blocklists.MAX_LISTS) { number -> server.answer = { list("||l$number.example^") }; add("https://lists.example/$number") }
        val asked = server.requests.size
        assertEquals(TOO_MANY_LISTS, fail("https://lists.example/more"))
        assertEquals("a refused list costs no traffic", asked, server.requests.size)
        expert()
        add("https://lists.example/more")
        assertFalse(Blocklists.state.value.withinLimits)
        assertTrue((0 until Blocklists.MAX_LISTS).all { blocks("l$it.example") })
    }

    @Test fun onlyTheExpertLoadsHugeFiles() {
        val comments = ("! " + "x".repeat(1_021) + "\n").repeat(1_024)
        fun large(): Response.Builder {
            val content = Buffer().writeUtf8("||ads.example^\n")
            repeat(Blocklists.MAX_MEGABYTES) { content.writeUtf8(comments) }
            return status(200).body(content.asResponseBody())
        }
        server.answer = { large() }
        assertEquals(TOO_LARGE, fail())
        expert()
        assertEquals(1, add().rules)
    }

    @Test fun aFailedUpdateKeepsTheOldRules() {
        val list = add()
        val broken = object : ForwardingSource(Buffer().writeUtf8(rules(10_000, "new"))) {
            private var left = 50_000L
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (left <= 0) throw IOException("connection lost")
                return super.read(sink, minOf(byteCount, left)).also { left -= it }
            }
        }
        for ((problem, answer) in listOf(
            UNREACHABLE to { status(503) }, NO_RULES to { list("<html>") }, TOO_MANY_RULES to { list(rules(Blocklists.MAX_RULES + 1)) },
            UNREACHABLE to { status(200).body(broken.buffer().asResponseBody()) },
        )) {
            server.answer = { answer() }
            val failed = refresh(list)
            assertEquals(list.copy(tried = failed.tried, problem = problem), failed)
            assertTrue(blocks("ads.example") && !blocks("new0.example"))
            Blocklists.load(context)
            assertTrue(blocks("ads.example"))
            assertEquals("the reason is still there after a restart", listOf(failed), lists())
        }
        server.answer = { list("! Title: Next\n||new.example^") }
        val next = refresh(list)
        assertEquals(listOf(list.id, "Next", 1, 0, null), listOf(next.id, next.name, next.rules, next.skipped, next.problem))
        assertTrue(blocks("new.example") && !blocks("ads.example"))
    }

    @Test fun unchangedListsAreNotLoadedAgain() {
        val changed = "Wed, 23 Dec 2026 10:00:00 GMT"
        server.answer = { request ->
            if (request.header("If-None-Match") == "\"v1\"") status(304)
            else list("||ads.example^\n").header("ETag", "\"v1\"").header("Last-Modified", changed)
        }
        val list = add()
        assertEquals(listOf(null, null), listOf("If-None-Match", "If-Modified-Since").map { server.requests.single().header(it) })
        Blocklists.load(context)
        blocks("")
        val same = refresh(list)
        assertEquals(listOf("\"v1\"", changed), listOf("If-None-Match", "If-Modified-Since").map { server.requests.last().header(it) })
        assertTrue(same.checked >= list.checked)
        assertEquals(list, same.copy(checked = list.checked, tried = list.tried))
        assertTrue(blocks("ads.example"))
        File(folder, "${list.id}.rules").writeText("damaged")
        Blocklists.load(context)
        assertFalse(blocks("ads.example"))
        val lost = lists().single()
        assertEquals(listOf(STORAGE, 0), listOf(lost.problem, lost.rules))
        assertTrue("a lost list comes back with the next round", Blocklists.due(lost, 12, System.currentTimeMillis()))
        assertEquals(listOf(null, 1), refresh(lost).let { listOf(it.problem, it.rules) })
        assertNull(server.requests.last().header("If-None-Match"))
        assertTrue(blocks("ads.example"))
    }

    @Test fun listsAreDueOncePerInterval() {
        val hour = 3_600_000L
        val now = 1_000 * hour
        val list = Blocklist("id", "Pro", address, tried = now)
        for ((hours, later) in listOf(6, 12, 24, 72, 168).associateWith { it * hour }) {
            assertFalse(Blocklists.due(list, hours, now + later - 1))
            assertTrue(Blocklists.due(list, hours, now + later))
            assertFalse("a broken list does not load every hour", Blocklists.due(list.copy(problem = TOO_MANY_RULES), hours, now + later - 1))
        }
        assertTrue("the clock was wrong", Blocklists.due(list, 12, now - 1))
        val offline = list.copy(problem = UNREACHABLE)
        assertEquals(listOf(false, true), listOf(hour - 1, hour).map { Blocklists.due(offline, 168, now + it) })
        assertFalse(Blocklists.due(offline, Blocklists.NEVER, now + 1_000 * hour))
        assertFalse(Blocklists.due(list.copy(address = null), 12, now + 1_000 * hour))
        assertEquals(12, BlocklistOptions().updateHours)
        assertTrue(BlocklistOptions().unmeteredOnly && !BlocklistOptions().expert)
        assertTrue(BlocklistOptions().updateHours in Blocklists.INTERVALS)
    }

    @Test fun updatesRunWhenDueAndOnTheRightNetwork() = runBlocking {
        add()
        add("https://lists.example/second")
        val options = BlocklistOptions()
        Blocklists.update(context, options) { true }
        assertEquals("nothing is due", 2, server.requests.size)
        val index = File(folder, "lists.json")
        index.writeText(index.readText().replace(Regex("\"tried\":\\d+"), "\"tried\":0"))
        Blocklists.load(context)
        Blocklists.update(context, options) { false }
        Blocklists.update(context, options.copy(updateHours = Blocklists.NEVER)) { true }
        assertEquals("not on mobile data and not when switched off", 2, server.requests.size)
        server.answer = { list("||new.example^") }
        var unmetered = 1
        Blocklists.update(context, options) { unmetered-- > 0 }
        assertEquals("the network changed in between", 3, server.requests.size)
        Blocklists.update(context, options.copy(unmeteredOnly = false)) { false }
        assertEquals(4, server.requests.size)
        assertEquals(listOf(1, 1), lists().map { it.rules })
        Blocklists.update(context, options) { true }
        assertEquals(4, server.requests.size)
    }

    @Test fun quickTapsAreQueuedAndAddAListOnlyOnce() {
        val gate = CountDownLatch(1)
        server.answer = { held(gate) }
        repeat(3) { Blocklists.add(context, address) }
        Blocklists.add(context, "https://lists.example/second")
        gate.countDown()
        until { it.lists.size == 2 }
        assertEquals(listOf(address, "https://lists.example/second"), lists().map { it.address })
        assertEquals(2, server.requests.size)
    }

    @Test fun removedListsStayGone() {
        val list = add()
        val other = add("https://lists.example/other")
        val gate = CountDownLatch(1)
        server.answer = { held(gate) }
        Blocklists.refresh(context, list.id)
        runBlocking { withTimeout(5_000) { Blocklists.state.first { it.loading == list.id } } }
        Blocklists.remove(list.id)
        gate.countDown()
        until { it.lists.size == 1 }
        Blocklists.refresh(context, list.id)
        Blocklists.load(context)
        assertTrue(blocks("ads.example"))
        assertEquals(listOf(other), lists())
        Blocklists.remove(other.id)
        until { it.lists.isEmpty() }
        assertFalse(blocks("ads.example"))
        assertEquals(listOf("lists.json"), folder.list()?.toList())
    }

    @Test fun loadingCanBeCancelled() {
        val gates = List(2) { CountDownLatch(1) }
        server.answer = { held(gates[0]) }
        Blocklists.add(context, address)
        runBlocking { withTimeout(5_000) { Blocklists.state.first { it.loading == BlocklistState.NEW_LIST } } }
        while (server.requests.isEmpty()) Thread.sleep(5)
        Blocklists.cancel()
        gates[0].countDown()
        until { true }
        assertEquals(BlocklistState(), Blocklists.state.value.copy(rulesSoFar = 0))

        server.answer = { list("||ads.example^") }
        val list = add()
        server.answer = { held(gates[1]) }
        Blocklists.refresh(context, list.id)
        while (server.requests.size < 3) Thread.sleep(5)
        Blocklists.cancel()
        gates[1].countDown()
        val kept = until { it.lists.single().tried > list.tried || it.lists.single() == list }.lists.single()
        assertEquals(list, kept.copy(tried = list.tried))
        assertTrue(blocks("ads.example") && !blocks("d0.example"))
    }

    @Test fun filesAreListsToo() = runBlocking {
        val resolver = shadowOf(context.contentResolver)
        fun file(name: String, text: String, title: String? = null): Uri = Uri.parse("content://files/tree%3A1/$name").also { uri ->
            resolver.registerInputStreamSupplier(uri) { text.byteInputStream() }
            if (title != null) resolver.setCursor(uri, RoboCursor().apply { setColumnNames(listOf("_display_name")); setResults(arrayOf(arrayOf<Any>(title))) })
        }
        Blocklists.add(context, file("17", "||ads.example^\n", "my-list.txt"))
        val list = until { it.lists.size == 1 }.lists.single()
        assertEquals(listOf("my-list.txt", null, true, 1), listOf(list.name, list.address, list.fromFile, list.rules))
        Blocklists.add(context, file("18", "example.org\n"))
        assertEquals(NO_RULES, until { it.problem != null }.problem)
        Blocklists.replace(context, list.id, file("other.txt", "! Title: New\n||new.example^\n"))
        val replaced = until { it.lists.single().rules == 1 && it.lists.single().name == "New" }.lists.single()
        assertEquals(list.id, replaced.id)
        assertTrue(blocks("new.example") && !blocks("ads.example"))
        Blocklists.replace(context, list.id, Uri.parse("content://files/missing"))
        assertEquals(UNREADABLE, until { it.lists.single().problem != null }.lists.single().problem)
        assertTrue("the old content stays", blocks("new.example"))
        Blocklists.refresh(context, list.id)
        Blocklists.update(context, BlocklistOptions(unmeteredOnly = false)) { true }
        assertEquals("nothing goes online for a file", 0, server.requests.size)
    }

    @Test fun damagedFilesDoNotStopTheOthers() {
        val lists = List(4) { number -> server.answer = { list("||l$number.example^") }; add("https://lists.example/$number") }
        File(folder, "${lists[0].id}.rules").delete()
        RandomAccessFile(File(folder, "${lists[1].id}.rules"), "rw").use { file ->
            for (value in listOf(0x424c0001, 1, 200_000_000)) file.writeInt(value)
            file.setLength(12 + 8L * 200_000_000)
        }
        File(folder, "${lists[2].id}.rules").run { writeBytes(readBytes().dropLast(1).toByteArray()) }
        Blocklists.load(context)
        assertEquals(listOf(false, false, false, true), List(4) { blocks("l$it.example") })
        assertEquals(listOf(STORAGE, NO_MEMORY, STORAGE, null), lists().map { it.problem })
        assertEquals("what does not fit is not loaded again and again", listOf(true, false, true, false), lists().map { Blocklists.due(it, 12, System.currentTimeMillis()) })
        File(folder, "lists.json").writeText("[{\"id\":")
        Blocklists.load(context)
        assertFalse(blocks("l3.example"))
        assertEquals(emptyList<Blocklist>(), lists())
    }

    @Test fun optionsSurviveARestart() {
        val options = BlocklistOptions(updateHours = 72, unmeteredOnly = false, expert = true)
        UserSettings(context).update { it.copy(blocklists = options) }
        assertEquals(options, UserSettings(context).current().blocklists)
        assertEquals(Int.MAX_VALUE, UserSettings(context).current().ruleLimit)
        expert(false)
        assertEquals(DomainRules.LIMIT, UserSettings(context).current().ruleLimit)
    }
}
