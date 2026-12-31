package io.github.jimbasilio.bikestudio

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guards against two regressions that are easy to miss on a Bike+ or standard emulator:
 * 1. Non-Roboto Unicode glyphs (emoji, math/geometric symbols) that render as boxes on tablets
 *    with stripped /system/fonts. Use bundled VectorDrawables in res/drawable/ instead.
 * 2. Developer jargon leaking into rider-facing strings (docs/USER_TESTING.md Appendix A).
 */
class UiCopyAndGlyphTest {

    private val robotoSafeNonAscii = setOf(
        '\u00B7', // · middle dot
        '\u2013', // – en dash
        '\u2014', // — em dash
        '\u2022', // • bullet
        '\u2026', // … horizontal ellipsis
    )

    private val jargonPattern = Regex(
        """(adb |pm |HTTP|API |GitHub|APK|changelog|Plugin UI|App info|primary app)""",
    )

    private val jargonAllowedLineContext = Regex(
        """(api\.github|USER_AGENT|fullChangelogRegex|command\s*=|openIntent\(|Log\.|FileNotFoundException\(|IllegalArgumentException\(|IllegalStateException\()""",
    )

    @Test
    fun uiStringsUseOnlyRobotoSafeCharacters() {
        val violations = mutableListOf<String>()
        for (file in mainKotlinFiles()) {
            val source = file.readText()
            for (lit in extractStringLiterals(source)) {
                for (ch in lit.value) {
                    if (ch.code > 0x7F && ch !in robotoSafeNonAscii) {
                        val hex = "U+%04X".format(ch.code)
                        violations += "${file.name}:${lit.line}: $hex '$ch' in \"${lit.value.take(60)}\""
                    }
                }
            }
        }
        assertTrue(
            "Found non-Roboto Unicode glyphs in Kotlin strings (bundle a VectorDrawable in res/drawable/ instead):\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    @Test
    fun uiStringsAvoidDeveloperJargon() {
        val violations = mutableListOf<String>()
        for (file in mainKotlinFiles()) {
            val source = file.readText()
            val lines = source.lines()
            for (lit in extractStringLiterals(source)) {
                if (!jargonPattern.containsMatchIn(lit.value)) continue
                val rawLine = lines.getOrNull(lit.line - 1).orEmpty()
                if (jargonAllowedLineContext.containsMatchIn(rawLine)) continue
                violations += "${file.name}:${lit.line}: \"${lit.value.take(80)}\""
            }
        }
        assertTrue(
            "Found developer jargon in rider-facing strings (see docs/USER_TESTING.md Appendix A):\n" +
                violations.joinToString("\n"),
            violations.isEmpty(),
        )
    }

    @Test
    fun extractorIgnoresCommentsAndCatchesDisallowedStrings() {
        val sample = """
            // Comment with → and 🎧 and GitHub APK should be ignored
            /* Block comment with ● and ✓ and API 24 should be ignored */
            val ok = "Bike Status  ·  You're all set — Checking…"
            val badGlyph = "Take a Class  →"
            val badCopy = "Download APK from GitHub"
        """.trimIndent()

        val literals = extractStringLiterals(sample)
        assertTrue(literals.any { it.value == "Bike Status  ·  You're all set — Checking…" })
        assertTrue(literals.any { it.value == "Take a Class  →" && it.value.any { ch -> ch.code > 0x7F && ch !in robotoSafeNonAscii } })
        assertTrue(literals.any { it.value == "Download APK from GitHub" && jargonPattern.containsMatchIn(it.value) })
        assertTrue(literals.none { "Comment" in it.value || "Block comment" in it.value })
    }

    private fun mainKotlinFiles(): List<File> {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.isDirectory }
            ?: error("Could not locate app/src/main/java from ${File(".").absolutePath}")
        return root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .sortedBy { it.path }
            .toList()
            .also { assertTrue("Expected Kotlin source files under ${root.path}", it.isNotEmpty()) }
    }

    private data class StringLiteral(val line: Int, val value: String)

    private fun extractStringLiterals(source: String): List<StringLiteral> {
        val result = mutableListOf<StringLiteral>()
        var i = 0
        var line = 1
        val n = source.length

        while (i < n) {
            val c = source[i]
            if (c == '\n') {
                line++
                i++
                continue
            }
            // Line comment
            if (c == '/' && i + 1 < n && source[i + 1] == '/') {
                i += 2
                while (i < n && source[i] != '\n') i++
                continue
            }
            // Block comment (supports Kotlin nesting)
            if (c == '/' && i + 1 < n && source[i + 1] == '*') {
                var depth = 1
                i += 2
                while (i < n && depth > 0) {
                    if (source[i] == '\n') {
                        line++
                        i++
                    } else if (source[i] == '/' && i + 1 < n && source[i + 1] == '*') {
                        depth++
                        i += 2
                    } else if (source[i] == '*' && i + 1 < n && source[i + 1] == '/') {
                        depth--
                        i += 2
                    } else {
                        i++
                    }
                }
                continue
            }
            // Char literal
            if (c == '\'') {
                i++
                if (i < n && source[i] == '\\') i += 2 else i++
                if (i < n && source[i] == '\'') i++
                continue
            }
            // Triple-quoted raw string
            if (c == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"') {
                val startLine = line
                i += 3
                val sb = StringBuilder()
                while (i < n) {
                    if (source[i] == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"') {
                        i += 3
                        break
                    }
                    if (source[i] == '\n') line++
                    sb.append(source[i])
                    i++
                }
                result += StringLiteral(startLine, sb.toString())
                continue
            }
            // Standard double-quoted string
            if (c == '"') {
                val startLine = line
                i++
                val sb = StringBuilder()
                while (i < n && source[i] != '"') {
                    if (source[i] == '\\' && i + 1 < n) {
                        val next = source[i + 1]
                        if (next == 'u' && i + 5 < n) {
                            val code = source.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 6
                                continue
                            }
                        }
                        sb.append(next)
                        i += 2
                    } else {
                        if (source[i] == '\n') line++
                        sb.append(source[i])
                        i++
                    }
                }
                if (i < n && source[i] == '"') i++
                result += StringLiteral(startLine, sb.toString())
                continue
            }
            i++
        }
        return result
    }
}
