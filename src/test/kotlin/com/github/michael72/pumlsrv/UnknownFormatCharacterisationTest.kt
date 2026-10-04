package com.github.michael72.pumlsrv

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * Characterisation tests: pin what the server does today for unknown, missing and
 * differently-cased output formats, ahead of introducing a single OutputFormat type.
 * These describe current behaviour, not desired behaviour: a failing test here means behaviour
 * changed, not necessarily that it broke. The OutputFormat refactor is expected to change several.
 */
class UnknownFormatCharacterisationTest {

    companion object {
        private const val TEST_PORT = 18766
        private const val SOURCE = "@startuml\nBob -> Alice : hello\n@enduml"
        private const val SUPPORTED = "Supported: svg, png, eps, epstext, txt"

        @JvmStatic
        @BeforeAll
        fun setup() {
            App(AppParams(portStart = TEST_PORT, noStore = true)).listen(TEST_PORT)
        }
    }

    private val client = HttpClient.newHttpClient()
    private val baseUrl = "http://localhost:$TEST_PORT"
    private val encoded = UmlConverter.encode(SOURCE)

    // --- GET /plantuml/* : the format is looked up in UmlConverter.fileFormats only at render time

    @Test
    fun getUnknownFormatReachesPlantUmlAndFailsWith500() {
        // fileFormats["foo"] is null, FileFormatOption(null) reaches PlantUML, which throws an NPE.
        // App only catches IOException, so Javalin's default handler answers.
        val r = get("/plantuml/foo/$encoded")
        assertJavalinServerError(r)
    }

    @Test
    fun getWithoutFormatSegmentUsesTheEncodedSourceAsFormat() {
        // ParseUrl takes urlParts[0] as imageType, so with one segment the source is also the format.
        val r = get("/plantuml/$encoded")
        assertJavalinServerError(r)
    }

    @Test
    fun getFormatIsCaseSensitive() {
        val r = get("/plantuml/SVG/$encoded")
        assertJavalinServerError(r)
    }

    @Test
    fun getUndecodableSingleSegmentIsAnIoErrorWith500() {
        // Here decoding fails first (NoPlantumlCompressionException is an IOException) and App catches it.
        val r = get("/plantuml/foo")
        assertEquals(500, r.statusCode())
        assertEquals("Error: could not parse UML code", r.text())
    }

    @Test
    fun getEpstextIsPostScriptServedAsTextPlain() {
        // EPS_TEXT is EPS with text kept as text, not a text format, but it is served as text/plain.
        val r = get("/plantuml/epstext/$encoded")
        assertEquals(200, r.statusCode())
        assertTrue(r.contentType().startsWith("text/plain"))
        assertTrue(r.text().startsWith("%!PS-Adobe-3.0 EPSF-3.0"))
    }

    @Test
    fun getTxtIsUnicodeAsciiArt() {
        val r = get("/plantuml/txt/$encoded")
        assertEquals(200, r.statusCode())
        assertTrue(r.contentType().startsWith("text/plain"))
        assertTrue(r.text().contains("│Bob│"))
    }

    @Test
    fun getEpsIsServedAsPostScript() {
        val r = get("/plantuml/eps/$encoded")
        assertEquals(200, r.statusCode())
        assertTrue(r.contentType().startsWith("application/postscript"))
    }

    // --- POST : the format is checked against App.mediaTypes before rendering

    @Test
    fun postUnknownFormatAtRootHasNoRouteAnd404s() {
        // POST routes are only registered for the known lower-case formats.
        val r = post("/pdf")
        assertEquals(404, r.statusCode())
        assertEquals("Page not found", r.text())
    }

    @Test
    fun postUpperCaseFormatAtRoot404s() {
        val r = post("/SVG")
        assertEquals(404, r.statusCode())
        assertEquals("Page not found", r.text())
    }

    @Test
    fun postUnknownFormatUnderPlantumlIs400WithSupportedList() {
        val r = post("/plantuml/foo")
        assertEquals(400, r.statusCode())
        assertEquals("Unsupported format: foo. $SUPPORTED", r.text())
    }

    @Test
    fun postUpperCaseFormatUnderPlantumlIs400() {
        val r = post("/plantuml/SVG")
        assertEquals(400, r.statusCode())
        assertEquals("Unsupported format: SVG. $SUPPORTED", r.text())
    }

    @Test
    fun postWithoutFormatUnderPlantumlIs400WithEmptyFormat() {
        val r = post("/plantuml/")
        assertEquals(400, r.statusCode())
        assertEquals("Unsupported format: . $SUPPORTED", r.text())
    }

    /** Javalin's default answer to an uncaught exception; App's own default content type is text/html. */
    private fun assertJavalinServerError(r: HttpResponse<ByteArray>) {
        assertEquals(500, r.statusCode())
        assertTrue(r.contentType().startsWith("text/plain"))
        assertEquals("Server Error", r.text())
    }

    private fun get(path: String): HttpResponse<ByteArray> = client.send(
        HttpRequest.newBuilder().uri(URI.create("$baseUrl$path")).GET().build(),
        HttpResponse.BodyHandlers.ofByteArray()
    )

    private fun post(path: String): HttpResponse<ByteArray> = client.send(
        HttpRequest.newBuilder().uri(URI.create("$baseUrl$path"))
            .header("Content-Type", "text/plain")
            .POST(HttpRequest.BodyPublishers.ofString(SOURCE)).build(),
        HttpResponse.BodyHandlers.ofByteArray()
    )

    private fun HttpResponse<ByteArray>.text() = String(body(), Charsets.UTF_8)
    private fun HttpResponse<ByteArray>.contentType() = headers().firstValue("Content-Type").orElse("")
}
