package com.halo.runtime.cognition.native

import com.halo.cognition.language.*
import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.sdk.runtime.Source
import org.junit.Assert.*
import org.junit.Test

class NativeInventoryReadsTest {
    @Test fun typedAndFinalSpeechUseTheSameReadOnlyRequests() {
        val commands = mapOf(
            "Show my installed voices" to NativeRead(HaloRequest.OUTPUT_VOICES, "halo_get_voice_configuration", emptyMap()),
            "List my listening models" to NativeRead(HaloRequest.VOICES, "halo_speech_inventory", emptyMap()),
            "List my providers" to NativeRead(HaloRequest.PROVIDERS, "halo_provider_catalog", mapOf("compact" to true)),
            "Which routines do I have?" to NativeRead(HaloRequest.ROUTINES, "halo_routines_list", mapOf("limit" to 5)),
            "Show me my saved pages" to NativeRead(HaloRequest.PAGES, "halo_page_list", mapOf("compact" to true)),
            "Check voice 8" to NativeRead(HaloRequest.OUTPUT_VOICES, "halo_get_voice_configuration", mapOf("voiceId" to 8)),
            "Find Whisper in my speech models" to NativeRead(HaloRequest.VOICES, "halo_speech_inventory", mapOf("query" to "whisper")),
            "Find my evening routine" to NativeRead(HaloRequest.ROUTINES, "halo_routines_list", mapOf("limit" to 5, "query" to "evening")),
            "Find providers called Gemini" to NativeRead(HaloRequest.PROVIDERS, "halo_provider_catalog",
                mapOf("compact" to true, "query" to "gemini")),
            "Find Today pages about Work" to NativeRead(HaloRequest.PAGES, "halo_page_list", mapOf("compact" to true, "query" to "work")),
            "List my saved places in Maps" to NativeRead(HaloRequest.MAPS, "halo_maps_saved_places", mapOf("compact" to true)),
            "Find Park in my saved places" to NativeRead(HaloRequest.MAPS, "halo_maps_saved_places", mapOf("compact" to true, "query" to "park")),
            "List my Study sessions" to NativeRead(HaloRequest.STUDY_SESSIONS, "halo_study_sessions", mapOf("compact" to true)),
            "Show my Study sessions about fractions" to NativeRead(HaloRequest.STUDY_SESSIONS, "halo_study_sessions",
                mapOf("compact" to true, "query" to "fractions")),
        )
        assertEquals(commands.values.map { it.tool }.toSet(), inventoryReadTools)
        assertTrue(localReadTools.containsAll(inventoryReadTools))
        for ((text, expected) in commands) {
            val reason = requireNotNull(ConversationSemantics.actionReason(text))
            val typed = Interpretation(transcript = text, intent = ToolActionIntent(reason), source = Source.USER, confidence = .95f)
            assertEquals(text, expected, typed.directHaloRead())
            assertEquals(text, expected, typed.copy(source = Source.MICROPHONE).directHaloRead())
            assertNull(typed.copy(source = Source.SYSTEM).directHaloRead())
            assertNull(typed.copy(confidence = .7f).directHaloRead())
            assertNull(typed.copy(intent = ToolActionIntent(ToolActionReason.ACTION_INTENT)).directHaloRead())
        }
        assertNull(inventoryRead(HaloRequest.ROUTINE_CHANGE))
        assertNull(inventoryRead(HaloRequest.OUTPUT_VOICES, "abc"))
        assertNull(inventoryRead(HaloRequest.ROUTINES, "x".repeat(81)))
        assertNull(inventoryRead(HaloRequest.MAPS, "x".repeat(81)))
        assertNull(inventoryRead(HaloRequest.STUDY_SESSIONS, "goal\nline"))
    }

    @Test fun placeSearchOnlySpeaksVerifiedTitlesAndStatesTheSearchLimit() {
        val name = "halo_maps_saved_places"
        val args = mapOf("compact" to true, "query" to "park")
        val data = """{"compact":true,"truncated":false,"total":1,
            "items":[{"title":"Central Park","id":"private","latitude":56.6,"longitude":24.2}]}"""
        assertEquals("Saved places in Maps\n1. Central Park", inventoryResponse(name, data, args))
        assertNull(inventoryResponse(name, data, emptyMap()))
        assertNull(inventoryResponse(name, data.replace("Central Park", "Another place"), args))
        assertNull(inventoryResponse(name, data.replace("false", "null"), args))
        assertNull(inventoryResponse(name, data.replace("title", "goal"), args))
        val partial = """{"compact":true,"truncated":true,"total":0,"items":[]}"""
        val reply = requireNotNull(inventoryResponse(name, partial, args))
        assertTrue("No saved place name matched" in reply && "1,000 most recently updated Maps records" in reply)
        assertFalse("park" in reply)
    }

    @Test fun studyReadRequiresActiveMatchingGoalsWithoutLessonOrIdentifierFields() {
        val name = "halo_study_sessions"
        val args = mapOf("compact" to true, "query" to "math")
        val data = """{"compact":true,"truncated":false,"offset":0,"nextOffset":null,"includeFinished":false,
            "total":1,"sessions":[{"goal":"Math","lifecycle":"ACTIVE","stage":"CHECK_ATTEMPT",
            "sessionId":"private","lesson":"private","version":"private"}]}"""
        assertEquals("Active Study sessions · goals\n1. Math · Check attempt", inventoryResponse(name, data, args))
        for (invalid in listOf(data.replace("ACTIVE", "COMPLETED"), data.replace("CHECK_ATTEMPT", "other"),
            data.replace("Math", "Biology"), data.replace("\"Math\"", "null"), data.replace("false", "true"),
            data.replace("null", "5"), data.replace("offset\":0", "offset\":5"))) {
            assertNull(inventoryResponse(name, invalid, args))
        }
        val noGoal = inventoryResponse(name, data.replace("\"Math\"", "null"), mapOf("compact" to true))
        assertTrue("No goal set" in requireNotNull(noGoal))
        val partial = """{"compact":true,"truncated":true,"offset":0,"nextOffset":null,"includeFinished":false,
            "total":0,"sessions":[]}"""
        val reply = requireNotNull(inventoryResponse(name, partial, args))
        assertTrue("No matching goal" in reply && "1,000 most recently updated active Study sessions" in reply)
        assertFalse("math" in reply)
    }

    @Test fun unavailableOrPartialResultsDoNotClaimAnEmptyInventory() {
        val args = mapOf("query" to "private-query")
        val providerPage = """{"providers":[],"networkRequested":false,"catalogueLimitReached":true,"total":0}"""
        val providers = requireNotNull(inventoryResponse("halo_provider_catalog", providerPage, args))
        assertTrue(providers.contains("first 64"))
        val routines = requireNotNull(inventoryResponse("halo_routines_list", """{"routines":[],"nextOffset":null}""", args))
        assertTrue(routines.contains("shorter name"))
        val pages = requireNotNull(inventoryResponse("halo_page_list", """{"pages":[],"total":0}""", args))
        assertTrue(pages.contains("shorter title"))
        val mismatched = """{"total":1,"pages":[{"title":"Another page","sections":["CLOCK"]}]}"""
        assertNull(inventoryResponse("halo_page_list", mismatched, args))
        assertFalse(listOf(providers, routines, pages).any { it.contains("private-query") })
    }

    @Test fun synthesisChoicesComeOnlyFromTheLocalVoiceTable() {
        val data = """{"captureStarted":false,"playbackStarted":false,
            "configuration":{"kokoroVoiceId":1,"kokoroVersion":"private-version","synthesisProvider":"other"},
            "choices":{"kokoroVoiceIds":[0,1,2],"synthesisProviderCatalogueIds":["private-provider"]}}"""
        val output = requireNotNull(inventoryResponse("halo_get_voice_configuration", data))
        assertTrue(output.contains("0–2"))
        assertTrue(output.contains("Voice 1"))
        assertFalse(output.contains("private"))
        assertFalse(output.contains("other"))
        assertNull(inventoryResponse("halo_get_voice_configuration", data.replace("[0,1,2]", "[0,2]")))
        assertNull(inventoryResponse("halo_get_voice_configuration", data.replace("false", "true")))
        assertNull(inventoryResponse("halo_get_voice_configuration", data.replace("Id\":1", "Id\":7")))
    }

    @Test fun recognitionExcludesUnavailableDownloadsAndTheVoiceActivityDetector() {
        val data = """{"qualification":"NOT_TESTED","assets":[
            {"modelId":"tiny","installed":true,"name":"Whisper Tiny"},
            {"modelId":"small","installed":false,"name":"Whisper Small"},
            {"modelId":"silero-vad","installed":true,"name":"Detector"}]}"""
        val answer = requireNotNull(inventoryResponse("halo_speech_inventory", data))
        assertTrue(answer.contains("Whisper Tiny"))
        assertFalse(answer.contains("Detector"))
        assertFalse(answer.contains("Small"))
        assertTrue(requireNotNull(inventoryResponse("halo_speech_inventory",
            data.replace("true", "false"))).startsWith("No installed recognition"))
        assertNull(inventoryResponse("halo_speech_inventory", data.replace("true", "1")))
    }

    @Test fun routinesShowOnlySavedStatusAndPagesShowOnlyLayoutInformation() {
        val routines = """{"nextOffset":null,"routines":[
            {"name":"Evening\nwalk","editable":true,"enabled":false,"sourceVersion":"private"},
            {"name":"https://private.test","editable":false,"enabled":null},
            {"name":"Morning","editable":true,"enabled":true,"actions":["private"]}]}"""
        val answer = requireNotNull(inventoryResponse("halo_routines_list", routines))
        assertTrue(answer.contains("Evening walk · Disabled"))
        assertTrue(answer.contains("Unavailable"))
        assertTrue(answer.contains("Morning · Enabled"))
        assertFalse(answer.contains("private"))
        assertNull(inventoryResponse("halo_routines_list", routines.replace("nextOffset\":null", "nextOffset\":5")))
        val pages = """{"pages":[{"title":"","sections":["TASKS"]}],"total":1}"""
        assertTrue(requireNotNull(inventoryResponse("halo_page_list", pages)).contains("Untitled page · 1 section"))
        assertNull(inventoryResponse("halo_page_list", pages.replace("1}", "2}")))
    }

    @Test fun neverEchoDiagnosticsOrClaimProviderReadinessFromTheCatalogue() {
        val data = """{"networkRequested":false,"total":1,"providers":[{"name":"Sample",
            "configured":true,"selected":true,"location":"REMOTE","connection":"READY","endpoint":"private"}]}"""
        val answer = requireNotNull(inventoryResponse("halo_provider_catalog", data))
        assertTrue(answer.contains("Sample · Remote · Configured · Selected"))
        assertFalse(answer.contains("ready", ignoreCase = true))
        assertFalse(answer.contains("private"))
        assertNull(inventoryResponse("halo_provider_catalog", data.replace("false", "true")))
        for (tool in inventoryReadTools) {
            for (bad in listOf("private error", "{}", data.take(30), "x".repeat(4097))) assertNull(inventoryResponse(tool, bad))
        }
        assertNull(inventoryResponse("halo_provider_test_connection", data))
    }
}
