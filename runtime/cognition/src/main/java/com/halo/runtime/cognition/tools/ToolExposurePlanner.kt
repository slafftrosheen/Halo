package com.halo.runtime.cognition.tools

import com.halo.runtime.cognition.skills.SkillRegistry
import com.halo.sdk.provider.ToolCallProtocol
import com.halo.sdk.provider.ToolDefinition
import com.halo.sdk.runtime.skills.SkillId
import com.halo.sdk.runtime.skills.SkillSource

class ToolExposurePlanner(
    private val registry: ToolRegistry,
    private val availabilityResolver: ToolAvailabilityResolver? = null,
    private val skillRegistry: SkillRegistry? = null,
    private val uiObservation: () -> com.halo.runtime.cognition.ui.UiObservation? = { null },
) {
    /** Only enabled installed skills may seed a targeted provider workflow. */
    fun enabledSkillIds(): Set<SkillId> =
        skillRegistry?.skills?.value?.filter { it.enabled }?.map { it.id }?.toSet().orEmpty()

    /** Built-in skill ownership makes an action reachable without putting it in the bootstrap prompt. */
    fun builtInToolNames(): Set<String> = skillRegistry?.skills?.value.orEmpty()
        .filter { it.source == SkillSource.BUILT_IN }
        .flatMap { it.tools }.toSet()

    internal fun discoveryScope(
        gate: ToolExposureGate?,
        context: ToolExposureContext,
        localPolicy: LocalModelToolPolicy?,
    ): ToolDiscoveryScope {
        val applicable by lazy { screenApplicability() }
        val allows: (ToolDescriptor) -> Boolean = { descriptor ->
            localPolicy?.mayExpose(descriptor.name) != false &&
                gate?.evaluate(descriptor, context) !is ToolExposureDecision.Deny &&
                applicable(descriptor.name)
        }
        return ToolDiscoveryScope(allows) { name ->
            registry.descriptor(name)?.let {
                it.visibility == ToolVisibility.DISCOVERABLE && allows(it) &&
                    availabilityResolver?.isAvailable(it) != false
            } == true
        }
    }

    /** Default children receive public/read-only reads, never discovery or user-data-wide searches. */
    fun delegatedDefinitions(): List<ToolDefinition> = registry.descriptors().filter {
        it.security.risk == ToolRiskClass.READ_ONLY && it.security.confirmation == ConfirmationPolicy.NONE &&
            availabilityResolver?.isAvailable(it) != false &&
            (it.name in setOf("halo_fetch_url", "halo_read_payload") || it.name.startsWith("mcp."))
    }.take(8).map { it.definition }

    fun initialExposure(): ToolExposureSet {
        val bootstrap = registry.descriptors()
            .filter { it.visibility == ToolVisibility.BOOTSTRAP }
            .filter { availabilityResolver?.isAvailable(it) != false }
            .map { it.id }
            .toSet()

        return ToolExposureSet(
            bootstrap = bootstrap,
            discovered = emptySet(),
            pinned = emptySet(),
        )
    }

    /**
     * Bootstrap exposure for a constrained local model: only the local-safe group,
     * never the whole registry.
     */
    fun localBootstrapExposure(
        policy: LocalModelToolPolicy,
        protocol: ToolCallProtocol,
    ): ToolExposureSet {
        val allowed = if (policy.protocol == protocol) policy else LocalModelToolPolicy.forProtocol(protocol)
        val bootstrap = registry.descriptors()
            .filter { descriptor -> allowed.allows(descriptor.name) }
            .filter { availabilityResolver?.isAvailable(it) != false }
            .map { it.id }
            .toSet()
        return ToolExposureSet(bootstrap = bootstrap)
    }

    fun fromDefinitions(definitions: List<ToolDefinition>): ToolExposureSet {
        val exposed = definitions.mapNotNull { definition ->
            registry.descriptor(definition.name)?.id
                ?: registry.descriptor(definition.id)?.id
        }.toSet()

        val bootstrap = registry.descriptors()
            .filter { it.visibility == ToolVisibility.BOOTSTRAP }
            .filter { availabilityResolver?.isAvailable(it) != false }
            .map { it.id }
            .toSet()

        return ToolExposureSet(
            bootstrap = bootstrap,
            pinned = exposed - bootstrap,
        )
    }

    /**
     * Expand discovery: new tools plus the dependencies they need, re-checked
     * against availability and the exposure gate. The ToolRegistry is never mutated.
     */
    fun expand(
        current: ToolExposureSet,
        requestedIds: List<String>,
        gate: ToolExposureGate? = null,
        exposureContext: ToolExposureContext = ToolExposureContext(),
        localPolicy: LocalModelToolPolicy? = null,
    ): ToolExposureSet {
        if (requestedIds.isEmpty()) return current
        val catalogue = registry.descriptors()
        val candidates = available(catalogue, catalogue.filter {
            it.visibility == ToolVisibility.DISCOVERABLE && it.id !in current.bootstrap &&
                localPolicy?.mayExpose(it.name) != false
        })
        val byId = descriptorsById(candidates)
        val newDiscovered = mutableSetOf<ToolId>()
        val queue = ArrayDeque<String>()
        requestedIds.forEach { queue.addLast(it) }
        var processed = 0

        while (queue.isNotEmpty() && processed < MAX_EXPANSION_CANDIDATES) {
            processed++
            val raw = queue.removeFirst().trim()
            if (raw.isEmpty() || raw == ToolDiscoveryService.DISCOVER_TOOL) continue
            val descriptor = byId[raw] ?: continue
            if (gate != null && gate.evaluate(descriptor, exposureContext) is ToolExposureDecision.Deny) continue
            if (newDiscovered.add(descriptor.id) && descriptor.id !in current.effective)
                descriptor.dependencies.forEach { queue.addLast(it.value) }
        }

        // In a bounded local turn, current matches must win over older schemas.
        val discovered = if (localPolicy != null) newDiscovered + current.discovered
            else current.discovered + newDiscovered
        return current.copy(discovered = discovered)
    }

    fun effectiveDefinitions(
        exposure: ToolExposureSet,
        localPolicy: LocalModelToolPolicy? = null,
        gate: ToolExposureGate? = null,
        exposureContext: ToolExposureContext = ToolExposureContext(),
    ): List<ToolDefinition> {
        val catalogue = registry.descriptors()
        val byId = descriptorsById(catalogue)
        val applicable = screenApplicability()
        val tools = if (localPolicy == null) exposure.effective.sortedBy(::screenPriority) else exposure.effective
        val candidates = tools.mapNotNull { byId[it.value] }.filter { descriptor ->
            localPolicy?.mayExpose(descriptor.name) != false &&
                applicable(descriptor.name)
        }
        // Re-evaluate policy and availability at every provider turn.
        return available(catalogue, candidates).asSequence()
            .filter { gate?.evaluate(it, exposureContext) !is ToolExposureDecision.Deny }
            .take(localPolicy?.maxExposedSchemas ?: Int.MAX_VALUE)
            .map { it.definition }.toList()
    }

    private fun descriptorsById(descriptors: List<ToolDescriptor>): Map<String, ToolDescriptor> = buildMap {
        for (descriptor in descriptors) {
            putIfAbsent(descriptor.name, descriptor)
            putIfAbsent(descriptor.definition.id, descriptor)
        }
        for (descriptor in descriptors) putIfAbsent(descriptor.id.value, descriptor)
    }

    private fun available(
        catalogue: List<ToolDescriptor>,
        candidates: List<ToolDescriptor>,
    ): List<ToolDescriptor> {
        val registered = catalogue.flatMap { listOf(it.name, it.definition.id) }.toSet()
        return availabilityResolver?.availableDescriptors(candidates, registered) ?: candidates
    }

    private fun screenApplicability(): (String) -> Boolean {
        val screen = uiObservation()
        return { name ->
            when (name) {
                "halo_ui_click" -> screen?.clickable == true
                "halo_ui_set_text" -> screen?.editable == true
                "halo_ui_set_checked" -> screen?.checkable == true
                "halo_ui_scroll", "halo_ui_search" -> screen?.scrollable == true
                "halo_ui_global_action", "halo_ui_wait" -> screen != null
                else -> true
            }
        }
    }

    private fun screenPriority(id: ToolId): Int = SCREEN_PRIORITY.indexOf(id.value).let { if (it < 0) Int.MAX_VALUE else it }

    private companion object {
        /** Bounds dependency chasing so one expansion can never enumerate the registry. */
        const val MAX_EXPANSION_CANDIDATES = 64
        val SCREEN_PRIORITY = listOf("halo_read_screen", "halo_find_on_screen", "halo_ui_set_checked",
            "halo_ui_set_text", "halo_ui_scroll", "halo_ui_click", "halo_ui_global_action", "halo_ui_wait")
    }
}
