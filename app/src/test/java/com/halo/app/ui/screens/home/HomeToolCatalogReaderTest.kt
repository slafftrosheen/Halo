package com.halo.app.ui.screens.home

import android.Manifest
import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.halo.app.ai.*
import com.halo.runtime.cognition.skills.SkillRegistry
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.*
import com.halo.sdk.runtime.skills.SkillDescriptor
import com.halo.sdk.runtime.skills.SkillId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HomeToolCatalogReaderTest {
    @Test fun localSelectionChecksOnlyItsOwnerAndReflectsRevocations() = runBlocking {
        var scans = 0
        val batches = mutableListOf<Set<String>>()
        var denied = false
        val calc = ToolDefinition("calc_alias", "halo_calc_evaluate", "Fixture")
        val convert = ToolDefinition("halo_calc_convert", "halo_calc_convert", "Fixture")
        val executor = object : ToolExecutor {
            override fun definitions(): List<ToolDefinition> {
                scans++
                return listOf(calc, convert)
            }
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = error("No execution")
        }
        val registry = ToolRegistry(listOf(executor), listOf(ToolDescriptor(ToolId(convert.id), convert,
            ToolCategory.SYSTEM, dependencies = setOf(ToolId(calc.id)),
            requirements = setOf(ToolRequirement.Permission(Manifest.permission.RECORD_AUDIO)))))
        val skills = object : SkillRegistry {
            override val skills = MutableStateFlow(emptyList<SkillDescriptor>())
            override fun get(id: SkillId): SkillDescriptor? = null
            override fun enabledTools(allTools: List<ToolDefinition>) = allTools
            override suspend fun setEnabled(id: SkillId, enabled: Boolean) = Unit
            override fun approvalPolicyForTool(toolName: String): ToolApprovalPolicy = error("Repeated policy lookup")
            override fun approvalPoliciesForTools(toolNames: Set<String>, registeredNames: Set<String>): Map<String, ToolApprovalPolicy> {
                batches.add(toolNames)
                return toolNames.associateWith { if (denied) ToolApprovalPolicy.DENY else ToolApprovalPolicy.ASK_EVERY_TIME }
            }
        }
        val app = ApplicationProvider.getApplicationContext<Application>()
        fun unrelated(): Nothing = error("Unrelated setup lookup")
        val reader = HomeToolCatalogReader(app, registry, ToolAvailabilityResolver(registry, skills),
            selectedProvider = ::unrelated, answerModelAvailable = ::unrelated, privacyMode = ::unrelated,
            familyAllowsOnline = ::unrelated, webAvailability = ::unrelated, researchEnabled = ::unrelated,
            speechReady = ::unrelated, attachmentsAvailable = ::unrelated, imageConfigured = ::unrelated)
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val all = reader.read(HomeToolCatalogRequest.local())
        assertEquals(homeLocalActions.size, all.entries.size)
        assertEquals(setOf(calc.name, convert.name), batches.single())
        assertEquals(1, scans)
        suspend fun selection() = reader.read(HomeToolCatalogRequest.local("work.convert")).entries.single()
        assertTrue(selection().canUse)
        assertEquals(2, scans)
        assertEquals(setOf(convert.name), batches.last())
        denied = true
        assertEquals(HomeToolReason.DISABLED, selection().reason)
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        assertEquals(HomeToolReason.ACCESS, selection().reason)
        assertTrue(reader.read(HomeToolCatalogRequest.local("find.web")).entries.isEmpty())
    }

    @Test fun readyConnectionWithMissingOrIneligibleModelRequiresAnswersSetup() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(context).grantPermissions(Manifest.permission.RECORD_AUDIO)
        var eligible = false
        var connection = ProviderConnectionState.READY
        var reads = 0
        val registry = ToolRegistry(emptyList())
        val reader = HomeToolCatalogReader(context, registry, ToolAvailabilityResolver(registry),
            selectedProvider = { ProviderControlRow(ProviderConfigurationDescriptor("local", "Local fixture",
                AiExecutionLocation.ON_DEVICE, emptyList(), "FIXTURE", "LOCAL"), true, true, true,
                connection, ProviderCatalogueState.CACHED, 1) },
            answerModelAvailable = { eligible }, privacyMode = { PrivacyMode.PRIVATE },
            familyAllowsOnline = { false }, webAvailability = { reads++; null }, researchEnabled = { true },
            speechReady = { true }, attachmentsAvailable = { true }, imageConfigured = { false })
        suspend fun voice() = reader.read(HomeToolCatalogRequest(false, false)).entries.single { it.descriptor.id == "phone.voice" }
        assertEquals(HomeToolReason.ANSWERS, voice().reason)
        assertEquals(HomeToolRecovery.ANSWERS, voice().recovery)
        eligible = true
        assertEquals(HomeToolStatus.READY, voice().status)
        connection = ProviderConnectionState.CONFIGURED
        assertEquals(HomeToolReason.UNCHECKED, voice().reason)
        connection = ProviderConnectionState.AUTH_FAILED
        assertFalse(voice().canUse)
        assertTrue(reads > 0)
        shadowOf(context).denyPermissions(Manifest.permission.RECORD_AUDIO)
        assertEquals(HomeToolRecovery.PERMISSIONS, voice().recovery)
    }
}
