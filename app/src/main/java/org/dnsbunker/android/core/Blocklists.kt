package org.dnsbunker.android.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSource
import okio.Source
import okio.buffer
import okio.sink
import okio.source
import org.json.JSONArray
import org.json.JSONObject

data class Blocklist(
    val id: String,
    val name: String,
    val address: String? = null,
    val rules: Int = 0,
    val skipped: Int = 0,
    val checked: Long = 0,
    val tried: Long = 0,
    val problem: BlocklistProblem? = null,
    internal val etag: String? = null,
    internal val modified: String? = null,
) {
    val fromFile: Boolean get() = address == null
}

enum class BlocklistProblem { ADDRESS, DUPLICATE, TOO_MANY_LISTS, UNREACHABLE, UNREADABLE, NO_RULES, TOO_MANY_RULES, TOO_LARGE, NO_MEMORY, STORAGE }

data class BlocklistOptions(val updateHours: Int = 12, val unmeteredOnly: Boolean = true, val expert: Boolean = false)

data class BlocklistState(
    val lists: List<Blocklist> = emptyList(),
    val loading: String? = null,
    val rulesSoFar: Int = 0,
    val problem: BlocklistProblem? = null,
) {
    val rules: Int get() = lists.sumOf { it.rules }
    val withinLimits: Boolean get() = lists.size <= Blocklists.MAX_LISTS && rules <= Blocklists.MAX_RULES

    companion object { const val NEW_LIST = "" }
}

object Blocklists {
    const val MAX_LISTS = 10
    const val MAX_RULES = 500_000
    const val MAX_MEGABYTES = 25
    const val NEVER = 0
    val INTERVALS = listOf(NEVER, 6, 12, 24, 72, 168)

    private const val INDEX = "lists.json"
    private const val RETRY_HOURS = 1
    private const val MAX_REDIRECTS = 5
    private val publicHost = Regex("[a-z0-9_-]+(\\.[a-z0-9_-]+)+")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requests = SupervisorJob(scope.coroutineContext.job)
    private val changes = Mutex()
    private val current = MutableStateFlow(BlocklistState())
    val state = current.asStateFlow()
    @Volatile private var folder: File? = null
    @Volatile private var sets: Map<String, RuleSet> = emptyMap()
    @Volatile private var loaded: Job? = null
    @Volatile private var call: Call? = null
    internal var client: (AppProxy?) -> OkHttpClient = Updater::client

    private class Failure(val problem: BlocklistProblem) : IOException(problem.name)

    fun load(context: Context) {
        val folder = File(context.filesDir, "blocklists")
        this.folder = folder
        current.value = BlocklistState()
        loaded = scope.launch {
            val found = HashMap<String, RuleSet>()
            val lists = readIndex(folder).map { list ->
                try {
                    val file = file(folder, list.id)
                    val rules = file.source().buffer().use { RuleSet.read(it, file.length()) }
                    found[list.id] = rules
                    list.copy(rules = rules.size)
                } catch (_: RuleSet.NotEnoughMemory) { withoutRules(list).copy(problem = BlocklistProblem.NO_MEMORY)
                } catch (_: OutOfMemoryError) { withoutRules(list).copy(problem = BlocklistProblem.NO_MEMORY)
                } catch (_: Exception) { withoutRules(list).copy(problem = BlocklistProblem.STORAGE, tried = 0) }
            }
            sets = found
            current.update { it.copy(lists = lists) }
        }
    }

    private fun withoutRules(list: Blocklist) = list.copy(rules = 0, etag = null, modified = null)

    suspend fun blocks(name: String): Boolean {
        loaded?.join()
        val sets = sets
        return sets.isNotEmpty() && isBlock(strongest(RuleSet.levels(name), sets.values))
    }

    fun blockedBy(name: String): List<Blocklist> {
        val sets = sets
        val levels = RuleSet.levels(name)
        val best = strongest(levels, sets.values)
        return if (isBlock(best)) state.value.lists.filter { sets[it.id]?.strongest(levels) == best } else emptyList()
    }

    private fun strongest(levels: LongArray, sets: Collection<RuleSet>) = sets.fold(0) { best, set -> set.strongest(levels, best) }

    private fun isBlock(strength: Int) = strength % 2 == 1

    fun address(input: String): String? {
        val text = input.trim()
        val url = (if ("://" in text) text else "https://$text").toHttpUrlOrNull()?.takeIf { it.isHttps && publicHost.matches(it.host) } ?: return null
        val path = when (url.host) {
            "github.com" -> url.encodedPath.replaceFirst("/blob/", "/raw/")
            "gitlab.com" -> url.encodedPath.replaceFirst("/-/blob/", "/-/raw/")
            "codeberg.org" -> url.encodedPath.replaceFirst("/src/", "/raw/")
            else -> url.encodedPath
        }
        return url.newBuilder().encodedPath(path).fragment(null).build().toString()
    }

    fun add(context: Context, input: String) {
        val address = address(input)
        when {
            address == null -> report(BlocklistProblem.ADDRESS)
            state.value.lists.any { it.address == address } -> report(BlocklistProblem.DUPLICATE)
            else -> start(context) {
                val url = address.toHttpUrl()
                read(it, Blocklist(newId(), url.pathSegments.lastOrNull(String::isNotEmpty) ?: url.host, address), new = true)
            }
        }
    }

    fun add(context: Context, file: Uri) {
        start(context) { read(it, Blocklist(newId(), displayName(it, file)), file, new = true) }
    }

    fun replace(context: Context, id: String, file: Uri) {
        start(context) { app -> find(id)?.let { read(app, it, file) } }
    }

    fun refresh(context: Context, id: String) {
        start(context) { app -> find(id)?.takeUnless { it.fromFile }?.let { read(app, it) } }
    }

    suspend fun update(context: Context, options: BlocklistOptions, unmetered: () -> Boolean) = start(context) { app ->
        for (id in state.value.lists.map { it.id }) {
            val list = find(id) ?: continue
            if (due(list, options.updateHours, System.currentTimeMillis()) && (!options.unmeteredOnly || unmetered())) read(app, list)
        }
    }.join()

    internal fun due(list: Blocklist, hours: Int, now: Long): Boolean {
        val wait = TimeUnit.HOURS.toMillis((if (list.problem == BlocklistProblem.UNREACHABLE) RETRY_HOURS else hours).toLong())
        return hours != NEVER && !list.fromFile && (list.tried > now || now - list.tried >= wait)
    }

    fun remove(id: String) {
        scope.launch {
            loaded?.join()
            changes.withLock {
                val folder = folder ?: return@withLock
                if (!store(folder, state.value.lists.filter { it.id != id })) return@withLock
                sets = sets - id
                AtomicFile(file(folder, id)).delete()
            }
        }
    }

    fun cancel() {
        requests.cancelChildren()
        call?.cancel()
    }

    fun report(problem: BlocklistProblem?) = current.update { it.copy(problem = problem) }

    private fun newId() = UUID.randomUUID().toString()

    private fun find(id: String) = state.value.lists.firstOrNull { it.id == id }

    private fun start(context: Context, action: suspend (Context) -> Unit): Job {
        val app = context.applicationContext
        return scope.launch(requests) {
            loaded?.join()
            action(app)
        }
    }

    private suspend fun read(context: Context, wanted: Blocklist, file: Uri? = null, new: Boolean = false): Unit = changes.withLock {
        val folder = folder ?: return@withLock
        val lists = state.value.lists
        val list = if (new) wanted else find(wanted.id) ?: return@withLock
        val settings = UserSettings(context).current()
        val expert = settings.blocklists.expert
        val job = currentCoroutineContext().job
        fun listsWith(next: Blocklist) = if (new) lists + next else lists.map { if (it.id == next.id) next else it }
        current.update { it.copy(loading = if (new) BlocklistState.NEW_LIST else list.id, rulesSoFar = 0, problem = null) }
        try {
            if (new && !list.fromFile && lists.any { it.address == list.address }) throw Failure(BlocklistProblem.DUPLICATE)
            if (new && !expert && lists.size >= MAX_LISTS) throw Failure(BlocklistProblem.TOO_MANY_LISTS)
            val maxRules = if (expert) Int.MAX_VALUE else MAX_RULES - lists.filter { it.id != list.id }.sumOf { it.rules }
            val maxBytes = if (expert) Long.MAX_VALUE else MAX_MEGABYTES * 1024L * 1024
            fun parse(source: Source): ListContent {
                val content = Limited(source, maxBytes).buffer().use { text ->
                    ListContent.read(text, maxRules) { rules ->
                        job.ensureActive()
                        current.update { it.copy(rulesSoFar = rules) }
                    }
                }
                if (content.rules.size == 0) throw Failure(BlocklistProblem.NO_RULES)
                return content
            }
            var next = list
            val content = if (file != null) parse(context.contentResolver.openInputStream(file)?.source() ?: throw FileNotFoundException())
                else download(job, settings.proxy, list) { source, etag, modified ->
                    next = next.copy(etag = etag, modified = modified)
                    parse(source)
                }
            val now = System.currentTimeMillis()
            next = next.copy(checked = now, tried = now, problem = null)
            if (content != null) {
                next = next.copy(name = content.title ?: list.name, rules = content.rules.size, skipped = content.skipped)
                if (!write(file(folder, list.id), content.rules::write)) throw Failure(BlocklistProblem.STORAGE)
            }
            if (!store(folder, listsWith(next))) throw Failure(BlocklistProblem.STORAGE)
            if (content != null) sets = sets + (list.id to content.rules)
        } catch (error: Throwable) {
            if (new) AtomicFile(file(folder, list.id)).delete()
            val tried = list.copy(tried = System.currentTimeMillis())
            if (!job.isActive) {
                if (!new) store(folder, listsWith(tried))
                job.ensureActive()
            }
            val problem = when (error) {
                is Failure -> error.problem
                is RuleSet.TooManyRules -> BlocklistProblem.TOO_MANY_RULES
                is RuleSet.NotEnoughMemory, is OutOfMemoryError -> BlocklistProblem.NO_MEMORY
                is Exception -> if (file == null) BlocklistProblem.UNREACHABLE else BlocklistProblem.UNREADABLE
                else -> throw error
            }
            if (new) report(problem) else {
                val failed = listsWith(tried.copy(problem = problem))
                if (!store(folder, failed)) current.update { it.copy(lists = failed) }
            }
        } finally {
            current.update { it.copy(loading = null) }
        }
    }

    private fun download(job: Job, proxy: AppProxy?, list: Blocklist, parse: (Source, String?, String?) -> ListContent): ListContent? {
        val http = client(proxy).newBuilder().followRedirects(false).build()
        var url = requireNotNull(list.address).toHttpUrl()
        try {
            for (hop in 0..MAX_REDIRECTS) {
                val request = Request.Builder().url(url).header("User-Agent", "DNSBunker-Android").apply {
                    list.etag?.let { header("If-None-Match", it) }
                    list.modified?.let { header("If-Modified-Since", it) }
                }.build()
                val call = http.newCall(request)
                this.call = call
                job.ensureActive()
                call.execute().use { response ->
                    if (response.isRedirect) {
                        url = response.header("Location")?.let(url::resolve)?.takeIf(::redirectTarget) ?: throw IOException("Redirect refused")
                    } else {
                        if (response.code == 304 && list.rules > 0) return null
                        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                        return parse(requireNotNull(response.body).source(), response.header("ETag"), response.header("Last-Modified"))
                    }
                }
            }
            throw IOException("Too many redirects")
        } finally {
            this.call = null
            http.connectionPool.evictAll()
        }
    }

    internal fun redirectTarget(url: HttpUrl): Boolean =
        url.isHttps && publicHost.matches(url.host) && url.host.substringAfterLast('.').any { it !in '0'..'9' }

    private class Limited(source: Source, private var left: Long) : ForwardingSource(source) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            val count = super.read(sink, byteCount)
            if (count > 0) left -= count
            if (left < 0) throw Failure(BlocklistProblem.TOO_LARGE)
            return count
        }
    }

    private fun displayName(context: Context, file: Uri): String = runCatching {
        context.contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: file.lastPathSegment.orEmpty().substringAfterLast('/')

    private fun file(folder: File, id: String) = File(folder, "$id.rules")

    private fun write(file: File, content: (BufferedSink) -> Unit): Boolean {
        val target = AtomicFile(file)
        return try {
            file.parentFile?.mkdirs()
            val stream = target.startWrite()
            try {
                val sink = stream.sink().buffer()
                content(sink)
                sink.flush()
                target.finishWrite(stream)
            } catch (error: Throwable) {
                target.failWrite(stream)
                throw error
            }
            true
        } catch (_: IOException) { false }
    }

    private fun store(folder: File, lists: List<Blocklist>): Boolean {
        val all = JSONArray()
        for (list in lists) all.put(JSONObject().put("id", list.id).put("name", list.name).put("address", list.address).put("rules", list.rules)
            .put("skipped", list.skipped).put("checked", list.checked).put("tried", list.tried).put("problem", list.problem?.name)
            .put("etag", list.etag).put("modified", list.modified))
        val stored = write(File(folder, INDEX)) { it.writeUtf8(all.toString()) }
        if (stored) current.update { it.copy(lists = lists) }
        return stored
    }

    private fun readIndex(folder: File): List<Blocklist> = try {
        val all = JSONArray(AtomicFile(File(folder, INDEX)).readFully().toString(Charsets.UTF_8))
        List(all.length()) { index ->
            val item = all.getJSONObject(index)
            fun text(key: String) = if (item.isNull(key)) null else item.getString(key)
            Blocklist(item.getString("id"), item.getString("name"), text("address"), item.optInt("rules"), item.optInt("skipped"), item.optLong("checked"),
                item.optLong("tried"), text("problem")?.let { name -> BlocklistProblem.entries.firstOrNull { it.name == name } }, text("etag"), text("modified"))
        }
    } catch (_: Exception) { emptyList() }
}
