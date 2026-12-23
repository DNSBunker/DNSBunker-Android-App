package org.dnsbunker.android.core

import android.content.res.Configuration
import android.os.LocaleList
import org.dnsbunker.android.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class LocaleResourcesTest {
    private fun texts(folder: String): Map<String, String> {
        val texts = HashMap<String, String>()
        for (file in File("src/main/res/$folder").listFiles().orEmpty().filter { it.extension == "xml" }) {
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement.childNodes
            for (node in List(nodes.length, nodes::item).filterIsInstance<Element>())
                if (node.tagName in setOf("string", "plurals") && node.getAttribute("translatable") != "false") texts[node.getAttribute("name")] = node.textContent
        }
        return texts
    }

    @Test fun everyLanguageHasTheSameTextsAndPlaceholders() {
        val placeholder = Regex("""%(\d+\$)?[ds]""")
        val english = texts("values")
        assertTrue(english.size > 300)
        for (lang in listOf("de", "es", "fr", "it", "ru")) {
            val translated = texts("values-$lang")
            assertEquals(lang, english.keys.sorted(), translated.keys.sorted())
            for ((name, text) in english) assertEquals("$lang: $name", placeholder.findAll(text).map { it.value }.toSet(), placeholder.findAll(translated.getValue(name)).map { it.value }.toSet())
        }
    }

    @Test fun everyLanguageHighlightsTheSamePassages() {
        for (folder in listOf("values", "values-de", "values-es", "values-fr", "values-it", "values-ru")) {
            val marks = texts(folder).mapValues { (_, text) -> text.count { it == '*' } }
            assertEquals(folder, mapOf("expert_warning" to 6, "app_block_system_body" to 4), marks.filterKeys { it == "expert_warning" || it == "app_block_system_body" })
        }
    }

    @Test fun `six locales have translated actions and preserve security disclosures`() {
        val expected = mapOf("en" to "Enable protection", "de" to "Schutz aktivieren",
            "es" to "Activar protección", "fr" to "Activer la protection", "it" to "Attiva protezione",
            "ru" to "Включить защиту")
        expected.forEach { (tag, label) ->
            val config = Configuration().apply { setLocales(LocaleList.forLanguageTags(tag)) }
            val context = RuntimeEnvironment.getApplication().createConfigurationContext(config)
            assertEquals(tag, label, context.getString(R.string.start))
            assertTrue(context.getString(R.string.vpn_body).contains("dnsbunker.org"))
            assertTrue(context.getString(R.string.local_dns_notice).contains("UDP"))
            assertTrue(context.getString(R.string.encrypted_only_body).contains("DoQ"))
            assertTrue(context.getString(R.string.wifi_exempt_detail, "TestWiFi").contains("TestWiFi"))
        }
    }
}
