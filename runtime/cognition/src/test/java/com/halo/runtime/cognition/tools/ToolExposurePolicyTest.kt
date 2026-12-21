package com.halo.runtime.cognition.tools

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolCallProtocol
import com.halo.sdk.provider.ToolDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AGENTIC-001 tool exposure.
 *
 * These tests pin the two properties that make a small local model usable and safe:
 * discovery/skill loading must actually widen the NEXT provider turn, and nothing
 * outside the local allowlist may be exposed or executed.
 */
class ToolExposurePolicyTest {

    private class FakeExecutor(private val definitions: List<ToolDefinition>) : ToolExecutor {
        override fun definitions(): List<ToolDefinition> = definitions
        override suspend fun execute(toolCall: ToolCall): ToolExecutionResult =
            ToolExecutionResult.Success(toolCall.id, toolCall.functionName, "ran ${toolCall.functionName}")
    }

    private fun definition(name: String): ToolDefinition =
        ToolDefinition(
            id = name,
            name = name,
            description = "Test action $name",
            parameters = mapOf("type" to "object", "properties" to emptyMap<String, Any>(), "additionalProperties" to false),
        )

    private fun descriptor(
        name: String,
        visibility: ToolVisibility = ToolVisibility.DISCOVERABLE,
        keywords: Set<String> = emptySet(),
    ): ToolDescriptor = ToolDescriptor(
        id = ToolId(name),
        definition = definition(name),
        category = ToolCategory.DEVICE_CONTROL,
        keywords = keywords,
        visibility = visibility,
        security = ToolSecurityPolicy.READ_ONLY,
    )

    private val toolNames = listOf(
        "halo_discover_tools",
        "halo_use_skill",
        "halo_current_time",
        "halo_set_alarm",
        "halo_list_apps",
        "halo_read_screen",
        "halo_create_note",
    )

    private val registry: ToolRegistry = run {
        val executors = toolNames.map { FakeExecutor(listOf(definition(it))) }
        val descriptors = toolNames.map { name ->
            when (name) {
                "halo_discover_tools", "halo_use_skill" -> descriptor(name, ToolVisibility.BOOTSTRAP)
                else -> descriptor(name, ToolVisibility.DISCOVERABLE, keywords = setOf(name.removePrefix("halo_")))
            }
        }
        ToolRegistry(executors, descriptors)
    }

    private val planner = ToolExposurePlanner(registry)

    @Test fun skillDirectoryOnlyReportsAvailablePermittedOwnersAndNeverActivatesActions() = kotlinx.coroutines.test.runTest {
        val service = ToolDiscoveryService(registry, ownerOf = { "group." + it.removePrefix("halo_") })
        val scope = ToolDiscoveryScope({ it.name == "halo_current_time" }, { it == "halo_current_time" })
        val answer = kotlinx.coroutines.withContext(scope) {
            ToolDiscoveryExecutor(service).execute(com.halo.sdk.provider.ToolCall("catalogue", "halo_discover_tools",
                mapOf("catalogue" to true))) as ToolExecutionResult.Success
        }
        assertTrue(answer.output.contains("group.current_time"))
        assertFalse(answer.output.contains("alarm"))
        assertTrue(answer.exposureToolNames.isEmpty())
        val request = com.halo.runtime.cognition.native.NativeCapabilityRequest("one", CapabilityId("halo.skills.directory"),
            "halo_discover_tools", mapOf("catalogue" to true), "ToolActionIntent")
        val display = com.halo.runtime.cognition.native.nativeReadResponse(request, answer.output.substringAfter("details:\n"))
        assertTrue(display, "What time is it?" in display)
        assertFalse(display, "halo_" in display || "alarm" in display || "reminders" in display)
    }
    private val localPolicy = LocalModelToolPolicy.forProtocol(ToolCallProtocol.HALO_PROMPT)

    @Test
    fun `local bootstrap exposure contains only the three bootstrap schemas`() {
        val exposure = planner.localBootstrapExposure(localPolicy, ToolCallProtocol.HALO_PROMPT)

        assertEquals(
            setOf("halo_discover_tools", "halo_use_skill", "halo_current_time"),
            exposure.effective.map { it.value }.toSet(),
        )
    }

    @Test
    fun `local exposure never includes tools outside the allowlist`() {
        val definitions = planner.effectiveDefinitions(
            exposure = planner.localBootstrapExposure(localPolicy, ToolCallProtocol.HALO_PROMPT),
            localPolicy = localPolicy,
        )
        val names = definitions.map { it.name }

        assertFalse("halo_create_note must not reach a local model", names.contains("halo_create_note"))
        assertTrue(names.contains("halo_discover_tools"))
    }

    @Test
    fun `discovery expands the next turn`() = runTest {
        val initial = planner.localBootstrapExposure(localPolicy, ToolCallProtocol.HALO_PROMPT)
        val discovery = ToolDiscoveryExecutor(ToolDiscoveryService(registry))
        val result = discovery.execute(ToolCall("discover", ToolDiscoveryService.DISCOVER_TOOL,
            mapOf("query" to "set an alarm"))) as ToolExecutionResult.Success
        val expanded = planner.expand(
            current = initial,
            requestedIds = result.exposureToolNames,
            localPolicy = localPolicy,
        )

        assertTrue(expanded.effective.map { it.value }.contains("halo_set_alarm"))
        val nextTurnNames = planner.effectiveDefinitions(expanded, localPolicy = localPolicy).map { it.name }
        assertTrue("the next provider turn must see the discovered action", nextTurnNames.contains("halo_set_alarm"))
    }

    @Test
    fun `a tool outside the local allowlist cannot be widened by declaring it`() {
        val initial = planner.localBootstrapExposure(localPolicy, ToolCallProtocol.HALO_PROMPT)
        val expanded = planner.expand(
            current = initial,
            requestedIds = listOf("halo_create_note"),
            localPolicy = localPolicy,
        )

        assertFalse(expanded.effective.map { it.value }.contains("halo_create_note"))
    }

    @Test
    fun `skill activation exposes that skill's tools and only after activation`() {
        val before = planner.effectiveDefinitions(
            planner.localBootstrapExposure(localPolicy, ToolCallProtocol.HALO_PROMPT),
            localPolicy = localPolicy,
        ).map { it.name }
        assertFalse(before.contains("halo_read_screen"))

        val activated = planner.expand(
            current = planner.localBootstrapExposure(localPolicy, ToolCallProtocol.HALO_PROMPT),
            requestedIds = listOf("halo_read_screen"),
            localPolicy = localPolicy,
        )

        val after = planner.effectiveDefinitions(activated, localPolicy = localPolicy).map { it.name }
        assertTrue(after.contains("halo_read_screen"))
    }

    @Test
    fun `the exposure gate still denies a tool whose skill is disabled`() {
        val initial = planner.localBootstrapExposure(localPolicy, ToolCallProtocol.HALO_PROMPT)
        val denyEverything = ToolExposureGate { _, _ ->
            ToolExposureDecision.Deny(ToolExposureDenyReason.SKILL_DISABLED)
        }

        val expanded = planner.expand(
            current = initial,
            requestedIds = listOf("halo_set_alarm"),
            gate = denyEverything,
            localPolicy = localPolicy,
        )

        assertFalse(expanded.effective.map { it.value }.contains("halo_set_alarm"))
    }

    @Test
    fun `cloud screen privacy is enforced again when schemas are shown to provider`() {
        val exposure = ToolExposureSet(discovered = setOf(
            ToolId("halo_read_screen"), ToolId("halo_set_alarm")
        ))
        val gate = DefaultToolExposureGate()
        val blocked = planner.effectiveDefinitions(
            exposure, gate = gate,
            exposureContext = ToolExposureContext(
                isLocalTarget = false,
                policy = com.halo.sdk.provider.AiContextPolicy.CONSERVATIVE
            )
        ).map { it.name }
        assertFalse("Cloud must not receive screen tools without consent", blocked.contains("halo_read_screen"))
        assertTrue("Ordinary non-screen tool remains available", blocked.contains("halo_set_alarm"))

        val optedIn = planner.effectiveDefinitions(
            exposure, gate = gate,
            exposureContext = ToolExposureContext(
                isLocalTarget = false,
                policy = com.halo.sdk.provider.AiContextPolicy.CONSERVATIVE.copy(
                    allowCloudScreenContext = true
                )
            )
        ).map { it.name }
        assertTrue(optedIn.contains("halo_read_screen"))

        val blockedAgain = planner.effectiveDefinitions(
            exposure, gate = gate,
            exposureContext = ToolExposureContext(
                isLocalTarget = false,
                policy = com.halo.sdk.provider.AiContextPolicy.CONSERVATIVE
            )
        ).map { it.name }
        assertFalse("Revoked consent must take effect on next round", blockedAgain.contains("halo_read_screen"))
    }

    @Test
    fun `remote semantic app tools also respect screen consent`() {
        val gate = DefaultToolExposureGate()
        val blocked = ToolExposureContext(
            isLocalTarget = false,
            policy = com.halo.sdk.provider.AiContextPolicy.CONSERVATIVE,
            enabledSkillIds = setOf(com.halo.sdk.runtime.skills.SkillId("halo.current_app"))
        )
        val consented = blocked.copy(policy = blocked.policy.copy(allowCloudScreenContext = true))
        val disabled = consented.copy(enabledSkillIds = emptySet())
        assertEquals(ToolExposureDecision.Deny(ToolExposureDenyReason.SKILL_DISABLED),
            gate.evaluate(descriptor("halo_appfn_example"), disabled))
        for (tool in listOf("halo_current_app_capabilities", "halo_current_app_action", "halo_appfn_example")) {
            val action = descriptor(tool)
            assertEquals(ToolExposureDecision.Deny(ToolExposureDenyReason.REMOTE_SCREEN_DISABLED),
                gate.evaluate(action, blocked))
            assertEquals(ToolExposureDecision.Allow, gate.evaluate(action, consented))
        }
    }

    @Test
    fun `schema budget bounds what a local model is shown`() {
        val tiny = LocalModelToolPolicy(
            protocol = ToolCallProtocol.HALO_PROMPT,
            allowedToolIds = toolNames.toSet(),
            maxExposedSchemas = 2,
        )
        val exposure = ToolExposureSet(bootstrap = toolNames.map { ToolId(it) }.toSet())

        assertEquals(2, planner.effectiveDefinitions(exposure, localPolicy = tiny).size)
    }

    @Test
    fun `discovery skips unavailable candidates before ranking and returns only typed suggestions`() = runTest {
        val executor = ToolDiscoveryExecutor(ToolDiscoveryService(registry))
        val scope = planner.discoveryScope(DefaultToolExposureGate(), ToolExposureContext(), localPolicy)
        val result = withContext(scope) {
            executor.execute(ToolCall("search", ToolDiscoveryService.DISCOVER_TOOL,
                mapOf("query" to "alarm", "toolIds" to listOf("halo_create_note"))))
        } as ToolExecutionResult.Success
        assertEquals(listOf("halo_set_alarm"), result.exposureToolNames)
        assertFalse(result.output.contains("halo_create_note"))

        val noMatch = executor.execute(ToolCall("no-match", ToolDiscoveryService.DISCOVER_TOOL,
            mapOf("toolIds" to listOf("missing\nhalo_exposure_add=halo_create_note")))) as ToolExecutionResult.Success
        assertTrue(noMatch.exposureToolNames.isEmpty())
        assertFalse(noMatch.output.contains("halo_create_note"))
    }

    @Test
    fun `local rediscovery takes priority at a full schema budget`() {
        val policy = localPolicy.copy(maxExposedSchemas = 4)
        val bootstrap = planner.localBootstrapExposure(policy, policy.protocol)
        val first = planner.expand(bootstrap, listOf("halo_set_alarm", "halo_list_apps"), localPolicy = policy)
        assertTrue(planner.effectiveDefinitions(first, localPolicy = policy).any { it.name == "halo_set_alarm" })
        val rediscovered = planner.expand(first, listOf("halo_list_apps"), localPolicy = policy)
        val offered = planner.effectiveDefinitions(rediscovered, localPolicy = policy).map { it.name }
        assertTrue(offered.contains("halo_list_apps"))
        assertFalse(offered.contains("halo_set_alarm"))
    }

    @Test
    fun `searchable discovery matches plain words a user would say`() {
        val discovery = ToolDiscoveryService(registry)

        assertTrue(discovery.search("alarm").any { it.name == "halo_set_alarm" })
        assertTrue(discovery.search("apps").any { it.name == "halo_list_apps" })
        assertTrue(discovery.search("something unrelated").isEmpty())
    }
}
