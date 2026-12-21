package com.halo.app.ui.screens.home

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.ai.*
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.sdk.provider.AiExecutionLocation
import com.halo.sdk.provider.ProviderConfigurationDescriptor
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en")
class ChatProviderPickerTest {
    @get:Rule val compose = createComposeRule()

    @Test fun selectionAndSetupAreSeparateAndFailureStaysVisible() {
        val rows = AiExecutionLocation.entries.map { location ->
            val ready = location != AiExecutionLocation.LOCAL_NETWORK
            ProviderControlRow(ProviderConfigurationDescriptor(location.name, "Test " + location.name,
                location, emptyList(), "TEST", "TEST"), ready, ready, false,
                ProviderConnectionState.CONFIGURED, ProviderCatalogueState.CACHED, 1,
                fields = mapOf("endpoint" to "hidden"))
        }
        var models = ""
        var setup = ""
        var closed = false
        val chosen = mutableListOf<String>()
        compose.setContent { HostlessHaloTheme {
            ChatProviderPicker(rows, null, { chosen += it; it == "ON_DEVICE" }, { setup = it }, { closed = true }, onModels = { models = it })
        } }
        compose.onNodeWithText("hidden", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("Models · Test ON_DEVICE").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("ON_DEVICE", models); assertTrue(chosen.isEmpty()) }
        compose.onNodeWithText("Test LOCAL_NETWORK").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(chosen.isEmpty()); assertEquals("LOCAL_NETWORK", setup) }
        compose.onNodeWithText("Test REMOTE").performScrollTo().performClick()
        compose.onNodeWithText("Provider unavailable. Check setup.").assertExists()
        compose.runOnIdle { assertFalse(closed) }
        compose.onNodeWithText("Test ON_DEVICE").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(closed); assertEquals(listOf("REMOTE", "ON_DEVICE"), chosen) }
    }
}
