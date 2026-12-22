package com.halo.app.di.tools.host

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.halo.cognition.language.NativeServiceSearchIntent
import com.halo.cognition.language.SearchService
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition

/** Only a reviewed, fixed-origin HTTPS search. No result or playback assertions. */
class ServiceSearchTools(private val context: Context, private val foreground: () -> Boolean,
    private val allowed: () -> Boolean) : ToolExecutor, ToolGrantPreviewProvider {
    override fun definitions() = listOf(ToolDefinition(SearchService.TOOL, SearchService.TOOL,
        "Search YouTube, Google Play, Wikipedia or GitHub. Start GitHub queries with is:issue or is:pr for those queues. Opens an app or browser after review. Cannot read results, install apps or start playback.",
        mapOf("type" to "object", "properties" to mapOf(
            "service" to mapOf("type" to "string", "enum" to SearchService.entries.map { it.wire }),
            "query" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 240)),
            "required" to listOf("service", "query"), "additionalProperties" to false)))

    private fun request(call: ToolCall): NativeServiceSearchIntent? {
        if (call.functionName != SearchService.TOOL || call.arguments.keys != setOf("service", "query")) return null
        val target = SearchService.entries.singleOrNull { it.wire == call.arguments["service"] } ?: return null
        val query = call.arguments["query"] as? String ?: return null
        return if (SearchService.valid(query)) NativeServiceSearchIntent(target, query) else null
    }

    override suspend fun grantSummary(toolCall: ToolCall): String {
        val search = request(toolCall) ?: return ""
        val domain = intentFor(search).data?.host ?: return ""
        return search.service.label + " · " + domain + "\n" + search.query
    }

    internal fun intentFor(search: NativeServiceSearchIntent): Intent {
        val query = search.query
        require(SearchService.valid(query))
        val url = when (search.service) {
            SearchService.YOUTUBE -> Uri.parse("https://www.youtube.com/results").buildUpon()
                .appendQueryParameter("search_query", query)
            SearchService.PLAY -> Uri.parse("https://play.google.com/store/search").buildUpon()
                .appendQueryParameter("q", query).appendQueryParameter("c", "apps")
            SearchService.WIKIPEDIA -> {
                val language = context.resources.configuration.locales[0].language.takeIf {
                    it in setOf("ru", "pl", "lv")
                } ?: "en"
                Uri.parse("https://$language.wikipedia.org/wiki/Special:Search").buildUpon()
                    .appendQueryParameter("search", query)
            }
            SearchService.GITHUB -> Uri.parse("https://github.com/search").buildUpon()
                .appendQueryParameter("type", when {
                    query.startsWith("is:issue ", true) -> "issues"
                    query.startsWith("is:pr ", true) -> "pullrequests"
                    else -> "repositories"
                }).appendQueryParameter("q", query)
        }
        return Intent(Intent.ACTION_VIEW, url.build()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
        fun reject(reason: String, kind: ToolRejectionKind) =
            ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, reason, kind)
        if (toolCall.functionName != SearchService.TOOL) return reject("Unknown tool", ToolRejectionKind.TOOL_UNKNOWN)
        val search = request(toolCall) ?: return reject("Invalid search fields", ToolRejectionKind.INVALID_ARGUMENTS)
        if (!foreground()) return reject("Open Halo to review the search", ToolRejectionKind.CAPABILITY_UNAVAILABLE)
        if (!allowed()) return reject("Search requires Power mode and connected services", ToolRejectionKind.PERMISSION_REQUIRED)
        return try {
            context.startActivity(intentFor(search))
            ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                ToolResultEnvelope.success(ActionTruth.DISPATCHED, details = "Search requested. Results not verified."),
                ActionTruth.DISPATCHED)
        } catch (_: ActivityNotFoundException) {
            reject("No app or browser available", ToolRejectionKind.CAPABILITY_UNAVAILABLE)
        } catch (_: SecurityException) {
            reject("Android denied search handoff", ToolRejectionKind.PERMISSION_REQUIRED)
        }
    }
}
