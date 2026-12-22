package com.halo.app.di.tools.host

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.halo.sdk.provider.ToolCall
import com.halo.runtime.cognition.tools.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class NativeTargetToolsTest {
    @Test fun githubQueuesStayOnTheSearchEndpoint() {
        val tools = ServiceSearchTools(context, { true }, { false })
        for ((prefix, type) in mapOf("is:pr" to "pullrequests", "is:issue" to "issues", "language:C++" to "repositories")) {
            val query = "$prefix repo:org/hello"
            val uri = requireNotNull(tools.intentFor(com.halo.cognition.language.NativeServiceSearchIntent(
                com.halo.cognition.language.SearchService.GITHUB, query)).data)
            assertEquals("github.com", uri.host)
            assertEquals("/search", uri.path)
            assertEquals(type, uri.getQueryParameter("type"))
            assertEquals(query, uri.getQueryParameter("q"))
        }
    }
    @Test fun serviceSearchEncodesOneQueryAndRechecksAccess() = runTest {
        var foreground = false
        val tools = ServiceSearchTools(context, { foreground }, { false })
        val value = "Rīga & C++ #1?next=https://example.org"
        for (service in com.halo.cognition.language.SearchService.entries) {
            val search = com.halo.cognition.language.NativeServiceSearchIntent(service, value)
            val intent = tools.intentFor(search)
            assertEquals(android.content.Intent.ACTION_VIEW, intent.action)
            val uri = requireNotNull(intent.data)
            assertEquals("https", uri.scheme)
            assertNull(uri.fragment)
            assertTrue(uri.host in setOf("www.youtube.com", "play.google.com", "en.wikipedia.org", "github.com"))
            assertNull(uri.getQueryParameter("next"))
            val name = when (service.wire) { "youtube" -> "search_query"; "wikipedia" -> "search"; else -> "q" }
            assertEquals(value, uri.getQueryParameter(name))
            val call = ToolCall("find", "halo_service_search", mapOf("service" to service.wire, "query" to value))
            assertTrue(tools.grantSummary(call).endsWith("\n$value"))
            foreground = false
            assertEquals(ToolRejectionKind.CAPABILITY_UNAVAILABLE, (tools.execute(call) as ToolExecutionResult.Rejected).kind)
            foreground = true
            assertEquals(ToolRejectionKind.PERMISSION_REQUIRED, (tools.execute(call) as ToolExecutionResult.Rejected).kind)
            for (extra in listOf("service" to "evil", "query" to "hide\u202e", "url" to "file:///x", "query" to " ")) {
                val bad = call.copy(arguments = call.arguments + extra)
                assertEquals("", tools.grantSummary(bad))
                assertEquals(ToolRejectionKind.INVALID_ARGUMENTS, (tools.execute(bad) as ToolExecutionResult.Rejected).kind)
            }
        }
    }
    @Test fun `map review identifies destination and fails closed before dispatch`() = runTest {
        val tool = NativeMapTools(context)
        val call = ToolCall("map", "halo_native_map", mapOf("action" to "directions", "mode" to "walking", "destination" to "Riga"))
        assertTrue(tool.grantSummary(call).endsWith("\nRiga"))
        assertEquals(ToolRejectionKind.PERMISSION_REQUIRED, (tool.execute(call) as ToolExecutionResult.Rejected).kind)
        val invalid = call.copy(arguments = call.arguments + ("destination" to "Riga\nadditional instruction"))
        assertTrue(tool.grantSummary(invalid).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { tool.intentFor(invalid.arguments) }
    }
    private val context: Context = ApplicationProvider.getApplicationContext()
    @Test fun `target actions reject caller supplied URIs and components`() = runTest {
        val tools = NativeTargetTools(context)
        val result = tools.execute(ToolCall("x", "halo_native_target", mapOf("action" to "app_info", "packageName" to "com.example.app", "uri" to "file:///private")))
        assertEquals(ToolRejectionKind.INVALID_ARGUMENTS, (result as ToolExecutionResult.Rejected).kind)
    }
    @Test fun `contact number never silently removes control strings`() = runTest {
        val tools = NativeTargetTools(context)
        listOf("123&recipient=other", "*#21#", "abc123", "12").forEach { number ->
            val result = tools.execute(ToolCall("x", "halo_native_target", mapOf("action" to "contact_from_number", "phoneNumber" to number)))
            assertTrue(number, result is ToolExecutionResult.Rejected)
        }
    }
    @Test fun `map coordinates reject nonfinite or out of range values`() {
        val tools = NativeMapTools(context)
        listOf(Double.NaN, Double.POSITIVE_INFINITY, 91.0).forEach { latitude ->
            try { tools.intentFor(mapOf("action" to "coordinates", "latitude" to latitude, "longitude" to 24.0)); fail("Invalid latitude accepted") }
            catch (_: IllegalArgumentException) { }
        }
    }
    @Test fun `directions use a fixed documented origin and encoded destination`() {
        val intent = NativeMapTools(context).intentFor(mapOf("action" to "directions", "destination" to "Riga & travelmode=driving", "mode" to "walking"))
        assertEquals("www.google.com", intent.data!!.host)
        assertEquals("walking", intent.data!!.getQueryParameter("travelmode"))
        assertEquals("Riga & travelmode=driving", intent.data!!.getQueryParameter("destination"))
    }
    @Test fun `global actions require a current manual accessibility owner`() = runTest {
        val result = NativeGlobalTools().execute(ToolCall("x", "halo_native_global", mapOf("action" to "take_screenshot")))
        assertEquals(ToolRejectionKind.PERMISSION_REQUIRED, (result as ToolExecutionResult.Rejected).kind)
    }
    @Test fun `incoming share refuses file URIs`() {
        val intent = android.content.Intent(android.content.Intent.ACTION_SEND)
            .putExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri.parse("file:///private/token"))
        assertTrue(com.halo.app.data.workspace.SendIntentHandler.sharedUris(intent).isEmpty())
    }
}
