package org.dnsbunker.android

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Bundle
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import kotlin.random.Random
import org.dnsbunker.android.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
class ScreenStressTest {
    private val factor = System.getenv("STRESS")?.toIntOrNull() ?: 1
    private val seed get() = if (factor == 1) RuntimeEnvironment.getQualifiers().hashCode().toLong() else Random.nextLong()

    private fun app(number: Int) = AskingApp("Application with a really long name $number", "test.app$number")

    private fun install(apps: Int) = repeat(apps) { number ->
        val info = ApplicationInfo().apply { packageName = app(number).pkg; nonLocalizedLabel = app(number).name; uid = 11_000 + number }
        val main = ComponentName(info.packageName, "Main")
        shadowOf(RuntimeEnvironment.getApplication().packageManager).run {
            installPackage(PackageInfo().apply { packageName = info.packageName; applicationInfo = info })
            addActivityIfNotPresent(main)
            addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        }
    }

    private fun fill() {
        val categories = DnsWire.BlockCategory.entries - DnsWire.BlockCategory.NONE
        repeat(BlockedLog.LIMIT) { number ->
            val name = if (number % 3 == 0) List(3) { "${'a' + it}".repeat(63) }.joinToString(".") + ".tracker$number.example" else "ads$number.example.com"
            repeat(1 + number % 4) { BlockedLog.record(name, categories[number % categories.size], app = app((number + it) % 45)) }
        }
        val many = 98_765_432_109L
        AppState.update {
            RuntimeSnapshot(status = ProtectionStatus.ACTIVE, underlayAvailable = true, transport = "DoH/2 · SNI", androidValidated = true, queries = many,
                blocked = many / 2, blockedPro = many / 4, blockedTif = many / 8, blockedOther = many / 8, failures = many / 50, cacheHits = many / 3,
                recentActivity = List(24) { hour -> many / (hour + 1) }, recentBlocked = List(24) { hour -> many / (hour + 2) }, warmSamples = many, warmTotalMillis = many * 23)
        }
    }

    private fun screen(lang: String, test: ScreenHarness.() -> Unit) = ListServer().use {
        install(45)
        ScreenHarness(lang) { it.copy(rememberBlocked = true) }.use { screen ->
            try {
                screen.settle()
                fill()
                screen.settle()
                screen.test()
            } finally {
                BlockedLog.enabled = false
                BlockedLog.clear()
            }
        }
    }

    private fun report(random: Random) = AppState.update {
        fun sometimes() = random.nextInt(4) == 0
        val now = System.currentTimeMillis()
        it.copy(
            status = ProtectionStatus.entries.random(random), transport = listOf("—", "DoH/2 · SNI", "DoQ · IP").random(random),
            detail = listOf("", "The network does not answer. ".repeat(4)).random(random), underlayAvailable = !sometimes(), androidValidated = !sometimes(),
            checkingDns = sometimes(), fallbackActive = sometimes(), fallbackServer = "https://${"long".repeat(15)}.example/dns-query".takeIf { sometimes() },
            privateDnsStrict = sometimes(), privateDnsHost = "dns.example".takeIf { sometimes() }, captivePortal = sometimes(), clockWrong = sometimes(),
            lockdown = sometimes(), interceptPublicDns = sometimes(), batteryExempt = sometimes(), currentWifi = "Network name with 32 characters!".takeIf { sometimes() },
            wifiLocationReady = sometimes(), backgroundLocation = sometimes(), serverStatus = ServerStatus.entries.random(random),
            serverMessage = "Maintenance until 14:00. ".repeat(8).takeIf { sometimes() }, updateState = UpdateState.entries.random(random),
            updateVersion = "0.5.0".takeIf { sometimes() }, updateNotes = "Another change. ".repeat(80).takeIf { sometimes() },
            pausedUntil = (now + 600_000).takeIf { sometimes() }, diagnosticsRunning = sometimes(), networkDomains = List(random.nextInt(4)) { "zone$it.home.arpa" },
            protocolHealth = listOf("DoH/3 · SNI", "DoH/2 · IP", "DoQ · SNI").filter { sometimes() }.map { ProtocolHealth(it, sometimes(), 23, 180) },
            startedAtMillis = now - 200_000_000, lastActivity = DnsActivity.entries.random(random), lastActivityMillis = now - random.nextInt(100_000),
        )
    }

    private fun name(node: SemanticsNode, length: Int = 40) = (node.config.getOrNull(SemanticsProperties.Text)?.joinToString("/") { it.text }
        ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("/")).orEmpty().take(length)

    private val texts = listOf("", "example.org", "https://dns.example/dns-query", "tls://9.9.9.9", "ä ö ü \u202e 🙂", "x".repeat(500), "socks5://127.0.0.1:9050", "*.lan, fritz.box")

    private fun ScreenHarness.step(random: Random, steps: MutableList<String>) {
        val online = setOf(R.string.update_check_now, R.string.update_auto_title, R.string.update_confirm_install, R.string.proxy_test).map(activity::getString)
        val nodes = nodes().filterNot { it.config.contains(SemanticsProperties.Disabled) }
        val taps = nodes.filter { node -> node.config.contains(SemanticsActions.OnClick) && online.none { it in name(node, 200) } }
        val fields = nodes.filter { it.config.contains(SemanticsActions.SetText) }
        val lists = nodes.mapNotNull { it.config.getOrNull(SemanticsActions.ScrollBy)?.action }
        when (random.nextInt(11)) {
            0 -> { steps += "back"; back() }
            10 -> { steps += "news"; report(random); settle() }
            1 -> { steps += "scroll"; lists.randomOrNull(random)?.invoke(0f, random.nextInt(-4_000, 9_000).toFloat()); settle() }
            2, 3 -> fields.randomOrNull(random)?.let { field ->
                val text = texts.random(random)
                steps += "type " + text.take(20)
                field.config[SemanticsActions.SetText].action?.invoke(AnnotatedString(text))
                settle()
            }
            else -> taps.randomOrNull(random)?.let { node ->
                steps += "tap " + name(node)
                node.config[SemanticsActions.OnClick].action?.invoke()
                settle()
            }
        }
        assertFalse("the app closed itself", activity.isFinishing)
    }

    private fun tapAround(lang: String) = screen(lang) {
        val seed = seed
        val random = Random(seed)
        val steps = ArrayList<String>()
        val cut = LinkedHashMap<String, String>()
        try {
            repeat(40 * factor) {
                step(random, steps)
                cutTexts().forEach { cut.putIfAbsent(it, steps.takeLast(3).toString()) }
            }
            repeat(5) { if (find(R.string.nav_statistics) == null) back() }
            for (page in listOf(R.string.nav_statistics, R.string.nav_settings, R.string.nav_protection)) tap(page)
            println("$lang: ${steps.size} steps, ${steps.distinct().size} different ones")
            assertTrue("Texts that do not fit:\n" + cut.entries.joinToString("\n") { "${it.key.take(80)} after ${it.value}" }, cut.isEmpty())
        } catch (error: Throwable) {
            throw AssertionError("$lang, seed $seed, last steps ${steps.takeLast(12)}", error)
        }
    }

    @Test @Config(qualifiers = "en-rUS-w390dp-h844dp-night-xxhdpi") fun tapsInEnglish() = tapAround("en")
    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-notnight-xxhdpi") fun tapsInGerman() = tapAround("de")
    @Test @Config(qualifiers = "fr-rFR-w360dp-h640dp-night-xhdpi") fun tapsInFrench() = tapAround("fr")
    @Test @Config(qualifiers = "es-rES-w360dp-h640dp-notnight-xhdpi") fun tapsInSpanish() = tapAround("es")
    @Test @Config(qualifiers = "it-rIT-w412dp-h915dp-night-xhdpi") fun tapsInItalian() = tapAround("it")
    @Test @Config(qualifiers = "ru-rRU-w320dp-h568dp-notnight-xhdpi") fun tapsInRussian() = tapAround("ru")

    @Test @Config(qualifiers = "de-rDE-w640dp-h360dp-land-notnight-xhdpi") fun tapsInLandscape() = tapAround("de")

    @Test @Config(qualifiers = "de-rDE-w390dp-h844dp-notnight-xhdpi") fun comesBackAfterAndroidRemovedIt() = ListServer().use {
        install(45)
        val seed = seed
        val random = Random(seed)
        val steps = ArrayList<String>()
        var saved: Bundle? = null
        var title: String? = null
        try {
            repeat(12 * factor) {
                ScreenHarness("de", saved) { it.copy(rememberBlocked = true) }.use { screen ->
                    screen.settle()
                    fill()
                    repeat(3) { screen.settle(); Thread.sleep(10) }
                    if (title != null && ".example" !in title.orEmpty()) assertTrue("$title is still open", screen.dialogOpen)
                    repeat(6) { screen.step(random, steps) }
                    fill()
                    screen.settle()
                    title = if (screen.dialogOpen) screen.nodes().firstNotNullOf { it.config.getOrNull(SemanticsProperties.Text) }.first().text else null
                    saved = screen.save()
                    steps += "removed"
                }
            }
        } catch (error: Throwable) {
            throw AssertionError("seed $seed, last steps ${steps.takeLast(16)}", error)
        } finally {
            BlockedLog.enabled = false
            BlockedLog.clear()
        }
    }

    private fun largeText(lang: String) {
        RuntimeEnvironment.setFontScale(2f)
        tapAround(lang)
    }

    @Test @Config(qualifiers = "en-rUS-w320dp-h568dp-night-xhdpi") fun largeTextInEnglish() = largeText("en")
    @Test @Config(qualifiers = "de-rDE-w320dp-h568dp-notnight-xhdpi") fun largeTextInGerman() = largeText("de")
    @Test @Config(qualifiers = "fr-rFR-w320dp-h568dp-night-xhdpi") fun largeTextInFrench() = largeText("fr")
    @Test @Config(qualifiers = "es-rES-w320dp-h568dp-notnight-xhdpi") fun largeTextInSpanish() = largeText("es")
    @Test @Config(qualifiers = "it-rIT-w320dp-h568dp-night-xhdpi") fun largeTextInItalian() = largeText("it")
    @Test @Config(qualifiers = "ru-rRU-w320dp-h568dp-notnight-xhdpi") fun largeTextInRussian() = largeText("ru")
    @Test @Config(qualifiers = "de-rDE-w640dp-h360dp-land-notnight-xhdpi") fun largeTextInLandscape() = largeText("de")
}