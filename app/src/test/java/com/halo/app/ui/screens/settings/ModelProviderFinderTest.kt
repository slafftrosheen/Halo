package com.halo.app.ui.screens.settings

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.ai.*
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.providers.litert.models.LiteRtModelCatalog
import com.halo.sdk.provider.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class ModelProviderFinderTest {
    @get:Rule val compose = createComposeRule()
    private val small = LiteRtModelCatalog.SMOLLM2_135M_INSTRUCT
    private val large = LiteRtModelCatalog.GEMMA4_E2B
    private val models = listOf(large, small)

    @Test fun comparisonKeepsOriginalPositionsInTheFilteredList() {
        assertEquals(listOf(small, large), comparisonOrder(models, true))
        assertEquals(models, comparisonOrder(models, false))
        assertEquals(2, catalogScrollIndex(models, small.id))
        assertEquals(1, catalogScrollIndex(listOf(small), small.id))
        assertNull(catalogScrollIndex(listOf(small), large.id))
    }

    @Test fun sortIsReadOnlyAndInspectTargetsTheChosenFile() {
        val inspected = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                ModelQuickListContent(models, emptyMap(), emptySet(), LocalModelCapacity(), {}, { inspected += it })
            }
        }
        compose.onNodeWithText("Smallest first").performClick().assertIsSelected()
        compose.onNodeWithText(modelFileSize(small.expectedBytes), substring = true).assertIsDisplayed()
        compose.runOnIdle { assertTrue(inspected.isEmpty()) }
        compose.onNodeWithText(small.displayName).performClick()
        compose.runOnIdle { assertEquals(listOf(small.id), inspected) }
    }

    @Test fun installedFilesStillShowMemoryWarningsWithoutASecondStorageRequirement() {
        compose.setContent {
            HostlessHaloTheme {
                ModelQuickListContent(listOf(large), emptyMap(), setOf(large.id),
                    LocalModelCapacity(1, 8L * 1024 * 1024 * 1024, 0), {}, {})
            }
        }
        compose.onNodeWithText(modelFileSize(large.expectedBytes), substring = true).assertIsDisplayed()
        compose.onNodeWithText("Downloaded").assertIsDisplayed()
        compose.onNodeWithText("May need more free memory").assertIsDisplayed()
    }

    private fun row(id: String, location: AiExecutionLocation) = ProviderControlRow(
        ProviderConfigurationDescriptor(id, "Test $id", location, emptyList(), "FIXTURE", "FIXTURE"),
        credentialConfigured = true, configured = true, selected = false,
        connection = ProviderConnectionState.READY, catalogue = ProviderCatalogueState.CACHED,
        modelCount = 2, fields = mapOf("endpoint" to "hidden")
    )

    @Test fun searchUsesOnlyPublicNamesAndRespectsScopeAndFailureState() {
        val local = row("Device", AiExecutionLocation.ON_DEVICE)
        val cloud = row("Router", AiExecutionLocation.REMOTE).copy(selected = true,
            diagnostic = ProviderTestDiagnostic(ProviderTestStage.TEST_GENERATION, ProviderTestOutcome.MODEL_NOT_FOUND, 404))
        val rows = listOf(local, cloud)
        assertEquals(listOf(cloud, local), providerResults(rows, "", ProviderFilter.ALL))
        assertEquals(listOf(cloud), providerResults(rows, "  rout  TEST ", ProviderFilter.CLOUD))
        assertEquals(listOf(cloud), providerResults(rows, "", ProviderFilter.ATTENTION))
        assertTrue(providerResults(rows, "hidden", ProviderFilter.ALL).isEmpty())
        assertTrue(providerResults(rows, "device", ProviderFilter.CLOUD).isEmpty())
        assertTrue(providerResults(listOf(local.copy(configured = false)), "", ProviderFilter.CONFIGURED).isEmpty())
    }
}
