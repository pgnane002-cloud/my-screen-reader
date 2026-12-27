package com.example

import com.example.data.model.GranthaLanguage
import com.example.grantha.GranthaDocumentParser
import com.example.grantha.GranthaTransliterator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies Android ICU regex safety and real-world cleaning/splitting across
 * Archive.org, Wikisource, and Sanskrit Documents formats.
 */
class GranthaDocumentParserTest {

    @Test
    fun allSafeRegexPatterns_compileWithoutIcuViolations() {
        val samplePatterns = listOf(
            "\\{\\{[^{}]*\\}\\}",
            "\\[\\[Category:[^\\]]*\\]\\]",
            "\\[\\[[^\\]|]*\\|([^\\]]*)\\]\\]",
            "\\[\\[([^\\]]*)\\]\\]",
            "={2,}\\s*([^=]+?)\\s*={2,}",
            "\\[edit\\]",
            "<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>",
            "[^a-z0-9\\s]",
            "\\s+"
        )
        for (p in samplePatterns) {
            val rx = GranthaDocumentParser.safeRegex(p, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            assertNotNull("Pattern should compile safely: $p", rx)
        }
    }

    @Test
    fun safeRegex_invalidPattern_returnsNullInsteadOfThrowing() {
        val bad = GranthaDocumentParser.safeRegex("(?s)\\{\\{.*?}}")
        // On desktop JVM this may compile, while on Android ICU it returns null.
        // Either way, safeRegex must NEVER throw an exception.
        assertTrue(bad == null || bad.pattern.isNotEmpty())

        val guaranteedBad = GranthaDocumentParser.safeRegex("[unclosed")
        assertEquals(null, guaranteedBad)
    }

    @Test
    fun parsePlainText_cleansWikiTemplatesNestedAndLinks() {
        val raw = """
            {{Header|title=चन्द्रालोकः}}
            {{Outer {{Inner|x=1}} end}}
            [[Category:अलंकारशास्त्रम्]]
            == प्रथमः मयूखः ==
            [[जयदेवः|कविः जयदेवः]] [edit]
            उच्चैरसौ विहरति स्म [[चन्द्रालोकः]] ॥ १ ॥
        """.trimIndent()

        val result = GranthaDocumentParser.parsePlainTextSafe(raw)
        assertFalse(result.usedRawFallback)
        assertFalse("Should strip {{...}}", result.text.contains("{{"))
        assertFalse("Should strip }}", result.text.contains("}}"))
        assertFalse("Should strip Category link", result.text.contains("Category:"))
        assertFalse("Should strip [edit]", result.text.contains("[edit]"))
        assertTrue("Should keep piped display text", result.text.contains("कविः जयदेवः"))
        assertTrue("Should keep plain link text", result.text.contains("चन्द्रालोकः"))
        assertTrue("Should keep heading", result.text.contains("## प्रथमः मयूखः"))
    }

    @Test
    fun parsePlainText_unclosedDoubleBrace_doesNotCrashOrDropContent() {
        val raw = """
            OCR artifact {{ stray braces on page 1
            अङ्गीकरोति यः काव्यं शब्दार्थावनलङ्कृती ॥ १ ॥
            {{another|valid}}
            असौ न मन्यते कस्मादनुष्णमनलं कृती ॥ २ ॥
        """.trimIndent()

        val result = GranthaDocumentParser.parsePlainTextSafe(raw)
        assertTrue(result.text.contains("अङ्गीकरोति"))
        assertTrue(result.text.contains("असौ न मन्यते"))
        assertFalse("Valid {{another|valid}} should still be cleaned", result.text.contains("{{another|valid}}"))
    }

    @Test
    fun parseIntoGrantha_splitsChandralokaStyleVersesIntoShlokas() {
        val raw = """
            {{meta|source=archive.org}}
            प्रथमः मयूखः
            उच्चैः श्रीचन्द्रालोकः जयदेवविरचितः
            अङ्गीकरोति यः काव्यं शब्दार्थावनलङ्कृती ।
            असौ न मन्यते कस्मादनुष्णमनलं कृती ॥ १ ॥
            विकसन्ति कदम्बानि स्फुटन्ति कुटजद्रुमाः ।
            प्रावृडम्भोधराणां च रवो ध्वनति भूतले ॥ २ ॥
            Meaning: He who accepts poetry as word and meaning without figures of speech.
        """.trimIndent()

        val cleaned = GranthaDocumentParser.parsePlainTextSafe(raw)
        val parsed = GranthaDocumentParser.parseIntoGrantha(cleaned.text, "Chandraloka")
        assertTrue("Should detect Sanskrit language", parsed.detectedLanguage == GranthaLanguage.SANSKRIT)
        assertTrue("Should produce at least 2 shlokas", parsed.shlokas.size >= 2)
        assertTrue("Should detect meaning from source", parsed.hasMeaning)
        assertTrue("Shlokas should split padas", parsed.shlokas.first().padas.isNotEmpty())
    }

    @Test
    fun parseHtmlToCleanText_handlesWikisourceAndSanskritDocsHtml() {
        val html = """
            <html>
              <head><style>body { color: black; }</style><script>alert(1);</script></head>
              <body>
                <div class="mw-editsection">[edit]</div>
                <div class="navbox">Navigation noise</div>
                <h2>प्रथमः सर्गः</h2>
                <p>वागर्थाविव सम्पृक्तौ वागर्थप्रतिपत्तये&nbsp;।<br/>
                जगतः पितरौ वन्दे पार्वतीपरमेश्वरौ &#2405; &#2407; &#2405;</p>
                <span class="reference">[1]</span>
              </body>
            </html>
        """.trimIndent()

        val cleaned = GranthaDocumentParser.parseHtmlToCleanTextSafe(html)
        assertFalse(cleaned.usedRawFallback)
        assertFalse(cleaned.text.contains("alert(1)"))
        assertFalse(cleaned.text.contains("Navigation noise"))
        assertFalse(cleaned.text.contains("[edit]"))
        assertTrue(cleaned.text.contains("## प्रथमः सर्गः"))
        assertTrue(cleaned.text.contains("वागर्थाविव सम्पृक्तौ"))
        assertTrue(cleaned.text.contains("॥ १ ॥"))

        val parsed = GranthaDocumentParser.parseIntoGrantha(cleaned.text, "Raghuvamsha")
        assertTrue(parsed.shlokas.isNotEmpty())
    }

    @Test
    fun granthaSourceFiles_containNoRawUnescapedClosingBracesOrBracketsInRegex() {
        val files = listOf(
            File("src/main/java/com/example/grantha/GranthaDocumentParser.kt"),
            File("src/main/java/com/example/grantha/GranthaRemoteApi.kt"),
            File("src/main/java/com/example/grantha/GranthaTransliterator.kt")
        )
        for (file in files) {
            if (!file.exists()) continue
            val text = file.readText()
            assertFalse("${file.name} must not contain (?s)\\{\\{.*?}}", text.contains("(?s)\\{\\{.*?}}"))
            assertFalse("${file.name} must not contain unescaped [^]]", text.contains("[^]]"))
            assertFalse("${file.name} must not contain unescaped \\[edit]", text.contains("\\[edit]"))
            assertFalse("${file.name} must not contain inline (?is)", text.contains("(?is)"))
        }
    }

    @Test
    fun transliterator_parseQuery_handlesEnglishTeluguDevanagari() {
        val en = GranthaTransliterator.parseQuery("Chandralokam")
        assertEquals("Chandraloka", en.matchedEntry?.canonicalTitle)

        val te = GranthaTransliterator.parseQuery("చంద్రాలోకం")
        assertEquals("Chandraloka", te.matchedEntry?.canonicalTitle)

        val hi = GranthaTransliterator.parseQuery("चन्द्रालोक")
        assertEquals("Chandraloka", hi.matchedEntry?.canonicalTitle)
    }

    @Test
    fun parseRealDownloadedSamples_whenAvailableInTmp() {
        val archiveFiles = listOf(
            File("/tmp/arch_dli_ernet_507422.txt"),
            File("/tmp/arch_fYaY_chandraloka-of-jayadeva-kavi-commentery-by-gauri-nath-pathak.txt"),
            File("/tmp/arch_in_ernet_dli_2015_496310.txt")
        )
        for (f in archiveFiles) {
            if (!f.exists()) continue
            val raw = f.readText()
            val cleaned = GranthaDocumentParser.parsePlainTextSafe(raw)
            assertFalse("Raw fallback should not trigger for ${f.name}", cleaned.usedRawFallback)
            val parsed = GranthaDocumentParser.parseIntoGrantha(cleaned.text, "Chandraloka")
            assertTrue("${f.name} should split into shlokas, got ${parsed.shlokas.size}", parsed.shlokas.isNotEmpty())
            println("ARCHIVE OK ${f.name}: shlokas=${parsed.shlokas.size}, chapters=${parsed.chapters.size}, lang=${parsed.detectedLanguage}")
        }

        val wsFile = File("/tmp/ws_chandraloka.html")
        if (wsFile.exists()) {
            val html = wsFile.readText()
            val cleaned = GranthaDocumentParser.parseHtmlToCleanTextSafe(html)
            assertFalse("Raw fallback should not trigger for Wikisource HTML", cleaned.usedRawFallback)
            val parsed = GranthaDocumentParser.parseIntoGrantha(cleaned.text, "चन्द्रालोकः")
            assertTrue("Wikisource HTML should split into shlokas, got ${parsed.shlokas.size}", parsed.shlokas.isNotEmpty())
            println("WIKISOURCE OK: shlokas=${parsed.shlokas.size}, chapters=${parsed.chapters.size}, lang=${parsed.detectedLanguage}")
        }
    }
}
