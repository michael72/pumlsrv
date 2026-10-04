package com.github.michael72.pumlsrv

import org.junit.jupiter.api.Assertions.assertAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.function.Executable
import java.io.File

/**
 * Characterisation tests: they pin down what the @startuml trimming, wrapping and page
 * splitting does *today*, including its quirks, so a single trimming rule can be chosen
 * deliberately. A failing test here means behaviour changed, not necessarily that it broke.
 *
 * The three helpers are private, so they are reached through reflection.
 * `PumlApp.toImage` is observed through the `<?plantuml-src ...?>` instruction PlantUML
 * embeds in SVG output. That is PlantUML's reconstruction of the block it rendered (blank
 * lines and the trailing newline are dropped), not the exact assembled string.
 */
class TrimmingCharacterisationTest {

    private fun invokePrivate(owner: Any, name: String, argType: Class<*>, arg: Any): Any? =
        owner::class.java.getDeclaredMethod(name, argType)
            .apply { isAccessible = true }
            .invoke(owner, arg)

    private fun stripStartUml(uml: String) = invokePrivate(PumlApp, "stripStartUml", String::class.java, uml) as String

    private fun checkStartUml(uml: String): String =
        StringBuilder(uml).also { invokePrivate(PumlApp, "checkStartUml", StringBuilder::class.java, it) }.toString()

    private fun stripStartEndUml(content: String) =
        invokePrivate(RemoteIncludeCache, "stripStartEndUml", String::class.java, content) as String

    private val defaults = AppParams(portStart = 0, noStore = true)
    private val mono = defaults.copy(isMonoChrome = true)
    private val includeContent = "@startuml\nskinparam shadowing false\n@enduml\n"

    private class Rendered(val source: String, val description: String)

    private fun render(uml: String, params: AppParams = defaults): Rendered {
        val result = PumlApp.toImage(uml, 0, params, "svg")
        val svg = String(result.bytes)
        val encoded = Regex("""<\?plantuml-src ([^?]*)\?>""").find(svg)?.groupValues?.get(1)
            ?: error("no plantuml-src in SVG for input ${quoted(uml)}")
        return Rendered(UmlConverter.decode(encoded), result.description)
    }

    private fun quoted(s: String) = "\"" + s.replace("\r", "\\r").replace("\n", "\\n") + "\""

    private fun assertTable(fn: (String) -> String, cases: List<Pair<String, String>>) {
        assertAll(cases.map { (input, expected) ->
            Executable { assertEquals(quoted(expected), quoted(fn(input)), "input ${quoted(input)}") }
        })
    }

    private fun assertRendersTo(expected: String, input: String, params: AppParams = defaults) {
        assertEquals(quoted(expected), quoted(render(input, params).source), "input ${quoted(input)}")
    }

    // Inputs shared by the three helper tables.
    private val plain = "@startuml\nBob -> Alice\n@enduml"
    private val named = "@startuml foo\nBob -> Alice\n@enduml"
    private val trailingNewline = "@startuml\nBob -> Alice\n@enduml\n"
    private val noMarkers = "Bob -> Alice"
    private val noMarkersNewline = "Bob -> Alice\n"
    private val padded = "  Bob -> Alice  "
    private val onlyEnd = "Bob -> Alice\n@enduml"
    private val onlyStart = "@startuml\nBob -> Alice"
    private val crlf = "@startuml\r\nBob -> Alice\r\n@enduml\r\n"
    private val leadingBlank = "\n\n@startuml\nBob -> Alice\n@enduml"
    private val leadingBlankNoMarkers = "\n\nBob -> Alice"
    private val pages = "@startuml\nBob -> Alice\nnewpage\nA -> B\n@enduml"
    private val mindmap = "@startmindmap\n* root\n** child\n@endmindmap"
    private val startOnly = "@startuml"

    @Test
    fun stripStartUmlTable() {
        assertTable(::stripStartUml, listOf(
            plain to "Bob -> Alice",
            named to "Bob -> Alice",
            trailingNewline to "Bob -> Alice",
            // No markers: returned untouched, not trimmed.
            noMarkers to "Bob -> Alice",
            noMarkersNewline to "Bob -> Alice\n",
            padded to "  Bob -> Alice  ",
            onlyEnd to "Bob -> Alice",
            onlyStart to "Bob -> Alice",
            crlf to "Bob -> Alice",
            leadingBlank to "Bob -> Alice",
            leadingBlankNoMarkers to "\n\nBob -> Alice",
            pages to "Bob -> Alice\nnewpage\nA -> B",
            // Other @start* types are not recognised and pass through with their markers.
            mindmap to mindmap,
            startOnly to "",
            "" to "",
        ))
    }

    @Test
    fun checkStartUmlTable() {
        assertTable(::checkStartUml, listOf(
            // Anything starting with '@' is left alone, whether or not it is closed.
            plain to plain,
            named to named,
            trailingNewline to trailingNewline,
            onlyStart to onlyStart,
            crlf to crlf,
            pages to pages,
            mindmap to mindmap,
            startOnly to startOnly,
            "" to "",
            // Anything else is wrapped, adding a newline before @enduml if missing.
            noMarkers to "@startuml\nBob -> Alice\n@enduml\n",
            noMarkersNewline to "@startuml\nBob -> Alice\n@enduml\n",
            padded to "@startuml\n  Bob -> Alice  \n@enduml\n",
            leadingBlankNoMarkers to "@startuml\n\n\nBob -> Alice\n@enduml\n",
            // Only the first character is checked, so existing markers get doubled.
            onlyEnd to "@startuml\nBob -> Alice\n@enduml\n@enduml\n",
            leadingBlank to "@startuml\n\n\n@startuml\nBob -> Alice\n@enduml\n@enduml\n",
        ))
    }

    @Test
    fun stripStartEndUmlTable() {
        assertTable(::stripStartEndUml, listOf(
            plain to "Bob -> Alice",
            named to "Bob -> Alice",
            onlyEnd to "Bob -> Alice",
            onlyStart to "Bob -> Alice",
            noMarkers to "Bob -> Alice",
            noMarkersNewline to "Bob -> Alice\n",
            padded to "  Bob -> Alice  ",
            leadingBlankNoMarkers to leadingBlankNoMarkers,
            pages to "Bob -> Alice\nnewpage\nA -> B",
            mindmap to mindmap,
            startOnly to "",
            "" to "",
            // Only the very first and very last line are inspected: a trailing newline
            // keeps @enduml, leading blank lines keep @startuml.
            trailingNewline to "Bob -> Alice\n@enduml\n",
            crlf to "Bob -> Alice\n@enduml\n",
            leadingBlank to "\n\n@startuml\nBob -> Alice",
        ))
    }

    @Test
    fun stripFunctionsDisagree() {
        val disagreements = listOf(trailingNewline, crlf, leadingBlank)
            .filter { stripStartUml(it) != stripStartEndUml(it) }
        assertEquals(listOf(trailingNewline, crlf, leadingBlank), disagreements)
    }

    @Test
    fun toImageNormalisesSinglePageInputs() {
        assertAll(listOf(plain, named, trailingNewline, noMarkers, noMarkersNewline, padded,
            onlyEnd, onlyStart, crlf, leadingBlank, leadingBlankNoMarkers).map { input ->
            Executable { assertRendersTo("@startuml\nBob -> Alice\n@enduml", input) }
        })
    }

    @Test
    fun toImageDropsDiagramName() {
        assertFalse(render(named).source.contains("foo"))
    }

    @Test
    fun toImageKeepsNewpageInsideOneBlock() {
        val rendered = render(pages)
        assertEquals(quoted("@startuml\nBob -> Alice\nnewpage\nA -> B\n@enduml"), quoted(rendered.source))
        assertEquals("(4 participants)", rendered.description)
    }

    @Test
    fun toImageMergesSeparateBlocksJoinedByNewpage() {
        val twoBlocks = "@startuml\nBob -> Alice\n@enduml\nnewpage\n@startuml\nA -> B\n@enduml"
        assertRendersTo("@startuml\nBob -> Alice\nnewpage\nA -> B\n@enduml", twoBlocks)
    }

    @Test
    fun toImageRepeatsPreludePerPage() {
        assertRendersTo("@startuml\nskinparam monochrome true\nBob -> Alice\nnewpage\nskinparam monochrome true\nA -> B\n@enduml", "Bob -> Alice\nnewpage\nA -> B", mono)
    }

    @Test
    fun toImageDoesNotSplitCrlfPages() {
        // "\r\nnewpage\r\n" does not match the "\nnewpage\n" separator, so the prelude
        // is added once instead of per page.
        assertRendersTo("@startuml\nskinparam monochrome true\nBob -> Alice\nnewpage\nA -> B\n@enduml", "Bob -> Alice\r\nnewpage\r\nA -> B", mono)
    }

    @Test
    fun toImageRendersOtherDiagramTypesUnwrapped() {
        val rendered = render(mindmap)
        assertEquals("MindMap", rendered.description)
        assertTrue(rendered.source.startsWith(mindmap), rendered.source)
    }

    @Test
    fun toImageLosesPreludeForOtherDiagramTypes() {
        // The prelude is prepended before "@startmindmap", so checkStartUml wraps the whole
        // thing in @startuml/@enduml. PlantUML still renders the inner mindmap block, but
        // without the prelude.
        val rendered = render(mindmap, mono)
        assertEquals("MindMap", rendered.description)
        assertTrue(rendered.source.startsWith(mindmap), rendered.source)
        assertFalse(rendered.source.contains("monochrome"), rendered.source)
    }

    @Test
    fun toImageInlinesIncludeFileOnReload() {
        withIncludeFile(includeContent) { file ->
            val params = defaults.copy(includeFile = file, reload = true)
            assertRendersTo("@startuml\nskinparam shadowing false\nBob -> Alice\nnewpage\nskinparam shadowing false\nA -> B\n@enduml", "Bob -> Alice\nnewpage\nA -> B", params)
        }
    }

    @Test
    fun toImageReferencesIncludeFileWithoutReload() {
        withIncludeFile(includeContent) { file ->
            val params = defaults.copy(includeFile = file, reload = false)
            assertRendersTo(
                "@startuml\n!include ${file.absolutePath}\nBob -> Alice\nnewpage\n!include ${file.absolutePath}\nA -> B\n@enduml",
                "Bob -> Alice\nnewpage\nA -> B", params)
        }
    }

    @Test
    fun toImageLosesIncludeFileForOtherDiagramTypes() {
        withIncludeFile(includeContent) { file ->
            val params = defaults.copy(includeFile = file, reload = true)
            val rendered = render(mindmap, params)
            assertEquals("MindMap", rendered.description)
            assertFalse(rendered.source.contains("shadowing"), rendered.source)
        }
    }

    @Test
    fun toImageThrowsWhenNothingIsLeftToRender() {
        // Stripping leaves an empty string, which checkStartUml does not wrap; PlantUML
        // returns no description and UmlConverter dereferences it.
        assertAll(listOf(startOnly, "@startuml\n@enduml", "").map { input ->
            Executable { assertThrows(NullPointerException::class.java, { render(input) }, "input ${quoted(input)}") }
        })
    }

    private fun withIncludeFile(content: String, block: (File) -> Unit) {
        val file = File.createTempFile("include", ".puml")
        try {
            file.writeText(content)
            block(file)
        } finally {
            file.delete()
        }
    }
}
