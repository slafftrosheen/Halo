package com.halo.app.ui.screens.settings

import com.halo.providers.litert.models.*
import com.halo.providers.litert.runtime.LocalModelSmokeTestResult
import com.halo.providers.litert.runtime.SmokeStep
import org.junit.Assert.*
import org.junit.Test

class LocalModelBrowseTest {
    @Test fun sizeLimitsUseTheDisplayedDecimalUnitsAndExcludeUnknownSizes() {
        assertTrue(ModelSizeLimit.ANY.matches(-1L))
        assertFalse(ModelSizeLimit.ONE.matches(0L))
        assertTrue(ModelSizeLimit.ONE.matches(1_000_000_000L))
        assertFalse(ModelSizeLimit.ONE.matches(1_000_000_001L))
        val gemma = LiteRtModelCatalog.GEMMA4_E2B
        assertFalse(ModelSizeLimit.TWO.matches(gemma.expectedBytes))
        assertTrue(ModelSizeLimit.FOUR.matches(gemma.expectedBytes))
    }

    @Test fun transferCountsIncludePartialFilesAndIgnoreHiddenCatalogEntries() {
        val states = mapOf("a" to DownloadState.Paused(1, 100),
            "b" to DownloadState.Failed(ModelDownloadFailure.NETWORK, "Retry"),
            "c" to DownloadState.Preparing, "hidden" to DownloadState.Queued)
        assertEquals(2 to 1, transferCounts(states, emptyList(), setOf("a", "b", "c")))
    }
    @Test fun onlyPausedOrResumableTransfersOfferPartialRecovery() {
        val interrupted = DownloadState.Failed(ModelDownloadFailure.NETWORK, "Retry", resumable = true)
        assertTrue(interrupted.hasSavedPartial())
        assertTrue(DownloadState.Paused(20, 100).hasSavedPartial())
        assertFalse(interrupted.copy(resumable = false).hasSavedPartial())
        assertFalse(DownloadState.Installed.hasSavedPartial())
        assertFalse(DownloadState.Downloading(20, 100, .2f).hasSavedPartial())
        val discard = ModelRemoval("demo", "Model", null, interrupted, true)
        assertTrue(discard.stillApplies(null, interrupted))
        assertFalse(discard.stillApplies(null, interrupted.copy(resumable = false)))
    }

    @Test fun sampleAnswerRequiresTheSameVerifiedModelAndFile() {
        val sha = "a".repeat(64)
        val file = LocalModelDescriptor("id", "Model", "path", 1, 1, sha, 4096, false, false, LocalModelValidation.VERIFIED_ARTIFACT)
        val step = SmokeStep("test", "HALO_OK", 1, 10, 20)
        val sample = LocalModelSmokeTestResult("id", "Model", sha, true, true, true, true, null, null, null, step, step)
        assertSame(sample, currentSampleAnswer(file, sample))
        assertNull(currentSampleAnswer(null, sample))
        assertNull(currentSampleAnswer(file.copy(id = "another"), sample))
        assertNull(currentSampleAnswer(file.copy(sha256 = "b".repeat(64)), sample))
        assertNull(currentSampleAnswer(file.copy(validation = LocalModelValidation.CORRUPT), sample))
        assertNull(currentSampleAnswer(file.copy(sha256 = null), sample.copy(artifactSha256 = null)))
    }

    @Test fun publicFilterRequiresDirectAccessAndExcludesImports() {
        val open = DownloadScope.PUBLIC
        assertTrue(open.matches(LiteRtModelCatalog.GEMMA4_E2B, false, null))
        assertFalse(open.matches(LiteRtModelCatalog.GEMMA3N_E2B, false, null))
        assertFalse(open.matches(null, true, null))
    }

    @Test fun myModelsKeepsPausedAndFailedTransfersAndFollowsTheInstalledInventory() {
        val mine = DownloadScope.MINE
        val model = LiteRtModelCatalog.GEMMA4_E2B
        val failed = DownloadState.Failed(ModelDownloadFailure.NETWORK, "Retry")
        val paused = DownloadState.Paused(20, 100)
        for (state in listOf(DownloadState.Queued, DownloadState.Preparing, DownloadState.Downloading(1, 100, .01f),
            DownloadState.Verifying(100, 100), paused, failed)) assertTrue(mine.matches(model, false, state))
        assertTrue(transferPriority(DownloadState.Queued) < transferPriority(paused))
        assertTrue(transferPriority(failed) < transferPriority(DownloadState.Installed))
        assertFalse(mine.matches(model, false, DownloadState.Installed))
        assertFalse(mine.matches(model, false, DownloadState.NotInstalled))
        assertTrue(mine.matches(null, true, null))
    }

    @Test fun staleRemovalDoesNotFollowAResumedTransferOrReplacedModel() {
        val paused = DownloadState.Paused(20, 100)
        val discard = ModelRemoval("id", "Model", null, paused, true)
        assertTrue(discard.stillApplies(null, paused))
        assertFalse(discard.stillApplies(null, DownloadState.Queued))
        assertFalse(discard.stillApplies(null, paused.copy(downloadedBytes = 90)))
        val file = LocalModelDescriptor("id", "Model", "path", 1, 1, null, 4096, false, false, LocalModelValidation.VERIFIED_ARTIFACT)
        val delete = ModelRemoval(file.id, file.displayName, file, DownloadState.Installed)
        assertTrue(delete.stillApplies(file, DownloadState.Installed))
        assertFalse(delete.stillApplies(file.copy(sha256 = "new"), DownloadState.Installed))
        assertFalse(delete.stillApplies(null, DownloadState.Installed))
    }

    @Test fun gemmaSearchAcceptsSpacedAndHyphenatedNamesAndKeepsCapabilityFilters() {
        val models = LiteRtModelCatalog.BUILT_IN_MODELS
        val expected = setOf(LiteRtModelCatalog.GEMMA4_E2B, LiteRtModelCatalog.GEMMA4_E4B)
        for (query in listOf("gemma4", "Gemma 4", "GEMMA-4")) {
            assertEquals(expected, browseLocalModels(models, query, LocalModelUse.ALL).toSet())
            assertTrue(browseLocalModels(models, query, LocalModelUse.TEXT).isEmpty())
        }
        assertEquals(listOf(LiteRtModelCatalog.GEMMA3N_E2B),
            browseLocalModels(models, "gemma3n E2B", LocalModelUse.ALL))
    }

    @Test fun licensedDownloadsRequireAnApprovedPinOrExplicitDeveloperDiscovery() {
        val gated = LiteRtModelCatalog.GEMMA3_1B_IT_INT4
        assertTrue(canRequestHubAccess(gated, developer = false))
        val replacement = gated.copy(sha256 = "a".repeat(64))
        assertFalse(canRequestHubAccess(replacement, developer = false))
        assertTrue(canRequestHubAccess(replacement, developer = true))
        assertFalse(canRequestHubAccess(LiteRtModelCatalog.GEMMA4_E2B, developer = false))
        assertFalse(canRequestHubAccess(gated.copy(access = LiteRtCatalogAccess.MANUAL_IMPORT_ONLY), developer = true))
    }

    @Test fun capabilityFiltersComposeWithSearchAndDoNotInventToolSupport() {
        val models = LiteRtModelCatalog.BUILT_IN_MODELS
        assertTrue(browseLocalModels(models, "", LocalModelUse.AUDIO).isNotEmpty())
        assertTrue(browseLocalModels(models, "", LocalModelUse.AUDIO).all { it.supportsAudio })
        assertTrue(browseLocalModels(models, "", LocalModelUse.TEXT).all { !it.supportsAudio && !it.supportsVision })
        assertTrue(browseLocalModels(models, "gemma", LocalModelUse.VISION).all { it.supportsVision && it.displayName.contains("gemma", true) })
        val promptTools = browseLocalModels(models, "qwen3-0.6b-dynamic-int4", LocalModelUse.TOOLS)
        assertEquals(listOf(LiteRtModelCatalog.QWEN3_0_6B_DYNAMIC_INT4), promptTools)
        assertFalse(promptTools.single().supportsTools)
        assertNotEquals(LiteRtToolCallPreference.NONE, promptTools.single().toolCallPreference)
    }
    @Test fun embeddingFilterIsNotTextOrToolFilter() {
        val chat = LiteRtModelCatalog.QWEN3_0_6B_DYNAMIC_INT4
        val embedding = chat.copy(id="embedding-preview", filename="embedding-preview.litertlm",
            sha256="b".repeat(64), task=LiteRtArtifactTask.EMBEDDING)
        val source = listOf(chat, embedding)
        assertEquals(listOf(embedding), browseLocalModels(source, "", LocalModelUse.EMBEDDINGS))
        assertEquals(listOf(chat), browseLocalModels(source, "", LocalModelUse.TEXT))
        assertEquals(2, browseLocalModels(source, "", LocalModelUse.ALL).size)
    }

    @Test fun deletedOrDamagedModelsCannotUseHistoricalGenerationEvidence() {
        assertFalse(localGenerationIsCurrent(null, true))
        val model = LocalModelDescriptor("id", "Model", "path", 1, 1, null, 4096, false, false, LocalModelValidation.CORRUPT)
        assertFalse(localGenerationIsCurrent(model, true))
        assertFalse(localGenerationIsCurrent(model.copy(validation = LocalModelValidation.VERIFIED_ARTIFACT), false))
        assertTrue(localGenerationIsCurrent(model.copy(validation = LocalModelValidation.VERIFIED_ARTIFACT), true))
    }
}
