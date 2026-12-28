package com.halo.runtime.cognition.tools

import com.halo.sdk.provider.ToolDefinition
import java.text.Normalizer
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** Match examples to actual permitted tools, never just the skill group. */
internal val skillPrompts = mapOf(
    "halo_search_notebook" to "Show my saved work",
    "halo_source_query" to "Read the headlines from sources",
    "halo_organizer_query" to "Show my reminders",
    "halo_clock_query" to "Show my world clocks",
    "halo_split_bill" to "Split 84 EUR among 4 people with 10 percent tip",
    "halo_loan_estimate" to "Loan 10000 EUR at 5 percent for 36 months",
    "halo_piano_note" to "What is the frequency of A4?",
    "halo_screen_color" to "Screen color warm",
    "halo_dice_odds" to "Odds of 7 with 2d6",
    "halo_milestone" to "Anniversary 2024-02-29 as of 2027-01-01",
    "halo_element" to "Element iron",
    "halo_reading_time" to "Read 600 words at 120 wpm",
    "halo_date_span" to "Days between 2027-01-01 and 2027-02-01",
    "halo_calc_evaluate" to "Calculate 12 * 8",
    "halo_focus_status" to "Show my Focus timer",
    "halo_study_sessions" to "List my Study sessions",
    "halo_record_status" to "Am I recording?",
    "halo_maps_saved_places" to "Show my saved places",
    "halo_current_time" to "What time is it?",
)

/** Request-scoped visibility for discovery. Execution still uses the ordinary action authorizer. */
internal class ToolDiscoveryScope(
    val allows: (ToolDescriptor) -> Boolean,
    val allowsName: (String) -> Boolean,
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<ToolDiscoveryScope>
}

/**
 * RUNTIME-017 / RUNTIME-020.1 bounded tool discovery.
 *
 * Instead of dumping every enabled tool schema into every model call, the model
 * receives a compact catalogue of discoverable tools and calls [DISCOVER_TOOL]
 * to expand the specific tools it needs for the current turn.
 */
class ToolDiscoveryService(
    private val registry: ToolRegistry,
    private val availabilityResolver: ToolAvailabilityResolver? = null,
    private val maxExposedSchemasUpperBound: Int = ToolExecutionLimits.MAX_TOOL_CALLS_PER_ROUND * 4,
    private val ownerOf: (String) -> String? = { null },
) {

    companion object {
        /** Meta tool the model calls to pull additional tool schemas for the turn. */
        const val DISCOVER_TOOL = "halo_discover_tools"

        private const val MAX_CATALOGUE_ENTRIES = 40
        private val WORD = Regex("[\\p{L}\\p{N}]+")
        private val MARKS = Regex("\\p{M}+")
        private val QUERY_FILLER = setOf("halo", "please", "the", "my", "your", "to", "for", "and", "can", "could", "you", "me")

        /** Bounded result count: a small model must not receive a wall of matches. */
        const val MAX_SEARCH_MATCHES = 8

        /**
         * Schema of the discovery meta-tool with optional bounded domain summary.
         */
        fun discoveryToolDefinition(summary: String = ""): ToolDefinition {
            val baseDesc = "Use catalogue=true for a summary of available skills. Find the actions Halo can actually perform on this device and make them callable " +
                "for this turn. Search by plain words such as \"alarm\", \"volume\", \"call Alice\" or \"settings\", " +
                "or pass exact tool ids. Include the intended operation and relationship, not only the destination. " +
                "If matches do not satisfy the requested effect (such as a source reference versus copied text), " +
                "refine the search instead of substituting another effect. Always call this before using an action whose schema you were not given."
            val fullDesc = if (summary.isNotBlank()) "$baseDesc\n\n$summary" else baseDesc

            return ToolDefinition(
                id = DISCOVER_TOOL,
                name = DISCOVER_TOOL,
                description = fullDesc,
                parameters = mapOf(
                    "type" to "object",
                    "properties" to mapOf(
                        "catalogue" to mapOf("type" to "boolean", "description" to "List permitted skills without activating actions."),
                        "query" to mapOf(
                            "type" to "string",
                            "maxLength" to 200,
                            "description" to "Plain words describing what you want to do, for example 'alarm' or 'turn volume down'",
                        ),
                        "toolIds" to mapOf(
                            "type" to "array",
                            "items" to mapOf("type" to "string", "maxLength" to 100),
                            "maxItems" to 8,
                        ),
                    ),
                    "required" to emptyList<String>(),
                    "additionalProperties" to false,
                ),
            )
        }
    }

    /** Compact discovery summary, with entries drawn from each available action category. */
    fun catalogueSummary(): String = catalogueSummary(availableCatalogue())

    internal fun catalogueSummary(allows: (ToolDescriptor) -> Boolean): String =
        catalogueSummary(availableCatalogue().filter(allows))

    /** Capability questions must reflect this turn's policy, availability and installed skills. */
    internal fun skillSummary(allows: (ToolDescriptor) -> Boolean): String {
        val groups = availableCatalogue().filter(allows).groupBy { descriptor ->
            ownerOf(descriptor.name) ?: descriptor.category.name.lowercase()
        }.toSortedMap()
        return buildString {
            appendLine("Available groups: " + groups.size)
            for ((owner, group) in groups.entries.take(MAX_CATALOGUE_ENTRIES)) {
                val example = group.minWith(compareBy<ToolDescriptor>({ it.name !in skillPrompts }, { it.name }))
                appendLine(owner.take(60) + " (" + group.size + ") e.g. " + example.name.take(84))
            }
            if (groups.size > MAX_CATALOGUE_ENTRIES) appendLine("Partial list. Search by purpose for more.")
        }.trim()
    }

    private fun catalogueSummary(catalogue: List<ToolDescriptor>): String {
        if (catalogue.isEmpty()) return ""
        val groups = catalogue.sortedBy { it.name }.groupBy { it.category }.toSortedMap()
        val entries = buildList<ToolDescriptor> {
            for (offset in 0 until minOf(MAX_CATALOGUE_ENTRIES, groups.values.maxOf { it.size })) {
                for (group in groups.values) {
                    if (size == MAX_CATALOGUE_ENTRIES) break
                    group.getOrNull(offset)?.let { add(it) }
                }
                if (size == MAX_CATALOGUE_ENTRIES) break
            }
        }
        return buildString {
            appendLine("Available discoverable actions (search by name or purpose):")
            entries.joinTo(this, "\n") { descriptor ->
                "- ${descriptor.name} (${descriptor.category.name.lowercase()})"
            }
        }
    }

    /** Resolve exact and natural-language matches against the same availability snapshot. */
    internal fun discover(
        query: String,
        toolIds: List<String>,
        allows: (ToolDescriptor) -> Boolean,
    ): List<ToolDescriptor> {
        val catalogue = availableCatalogue().filter(allows)
        val explicit = toolIds.mapNotNull { id ->
            catalogue.firstOrNull { it.name == id || it.definition.id == id }
        }
        return (explicit + search(query, catalogue, MAX_SEARCH_MATCHES))
            .distinctBy { it.name }.take(MAX_SEARCH_MATCHES)
    }

    fun search(query: String, limit: Int = MAX_SEARCH_MATCHES): List<ToolDescriptor> =
        search(query, availableCatalogue(), limit)

    private fun search(query: String, candidates: List<ToolDescriptor>, limit: Int): List<ToolDescriptor> {
        val terms = words(query).filterNot { it in QUERY_FILLER }
        if (terms.isEmpty()) return emptyList()
        val exact = query.trim().lowercase()

        return candidates.mapNotNull { descriptor ->
            val name = words(descriptor.name)
            val labels = words((descriptor.keywords + listOfNotNull(
                descriptor.presentation?.title, descriptor.presentation?.actionVerb,
            )).joinToString(" "))
            val details = words((listOf(descriptor.definition.description, descriptor.category.name) +
                descriptor.examples).joinToString(" "))
            val score = if (exact == descriptor.name || exact == descriptor.definition.id) Int.MAX_VALUE
                else terms.fold(0) { total, term ->
                    total + when {
                        matches(term, name) -> 5
                        matches(term, labels) -> 3
                        matches(term, details) -> 1
                        else -> 0
                    }
                }
            if (score == 0) null else descriptor to score
        }
            .sortedWith(compareByDescending<Pair<ToolDescriptor, Int>> { it.second }.thenBy { it.first.name })
            .take(limit)
            .map { it.first }
    }

    private fun words(text: String): Set<String> =
        WORD.findAll(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD).replace(MARKS, ""))
            .map { it.value }.filter { it.length >= 2 }.toSet()

    private fun matches(term: String, words: Set<String>): Boolean =
        term in words || (term.length >= 4 && words.any { it.startsWith(term) })

    /** One bounded line per candidate, stable enough for a small model to copy an id from. */
    fun describe(descriptors: List<ToolDescriptor>): String = descriptors.joinToString("\n") { descriptor ->
        val risk = descriptor.security.risk.name.lowercase()
        val owner = ownerOf(descriptor.name)?.let { " skill=$it" }.orEmpty()
        "- ${descriptor.name} [${descriptor.category.name.lowercase()}/$risk$owner]: " +
            descriptor.definition.description.lineSequence().first().take(120)
    }

    /**
     * Expose schemas for an explicit id list plus the discovery meta-tool itself.
     */
    fun expand(toolIds: List<String>): List<ToolDefinition> {
        val catalogue = availableCatalogue()
        val expanded = linkedSetOf<ToolDefinition>()
        expanded.add(discoveryToolDefinition(catalogueSummary(catalogue)))
        for (rawId in toolIds) {
            if (expanded.size >= maxExposedSchemasUpperBound) break
            val id = rawId.trim()
            if (id.isEmpty() || id == DISCOVER_TOOL) continue
            val descriptor = catalogue.firstOrNull { it.name == id || it.definition.id == id } ?: continue
            val contract = descriptor.operability
            val definition = if (contract == null) descriptor.definition else descriptor.definition.copy(description =
                descriptor.definition.description + "\nOperation contract v${contract.version}: ${contract.operation.name}; result ${contract.resultEncoding.name}. " +
                    "Result IDs: ${contract.resultIdFields.sorted().joinToString().ifBlank { "see result" }}. " +
                    "Source-version fields: ${contract.sourceVersionArguments.sorted().joinToString().ifBlank { "none" }}. " +
                    "Replay: ${descriptor.security.replaySafety.name}. Typed and voice-final requests use this same action; device/speech success is never implied by this schema.")
            expanded.add(definition)
        }
        return expanded.toList()
    }

    /** Initial context makes its discover-first decision and summary from the same scan. */
    fun bootstrapDefinitionOrNull(): ToolDefinition? {
        val catalogue = availableCatalogue()
        return if (catalogue.size > maxExposedSchemasUpperBound)
            discoveryToolDefinition(catalogueSummary(catalogue)) else null
    }

    fun discoveryRecommended(): Boolean = availableCatalogue().size > maxExposedSchemasUpperBound

    private fun availableCatalogue(): List<ToolDescriptor> {
        // ToolRegistry captures its current dynamic sources once for this enumeration.
        // Keep all registered aliases before filtering visibility, matching the host callback.
        val descriptors = registry.descriptors()
        val candidates = descriptors.filter { it.visibility == ToolVisibility.DISCOVERABLE }
        val registeredNames = descriptors.flatMap { listOf(it.definition.id, it.definition.name) }.toSet()
        return availabilityResolver?.availableDescriptors(candidates, registeredNames) ?: candidates
    }
}
