package com.halo.runtime.cognition.apps

import com.halo.cognition.language.NativeCommandParser
import com.halo.cognition.language.NativeMessageIntent
import com.halo.cognition.language.NativeReferenceIntent
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class MessageDraftResolverTest {
    @Test fun twoJohnsRequireChoiceAndRetainDraftOnlyInMemory() = runTest {
        val resolver = MessageDraftResolver({ query -> when (query) {
            "John" -> MessageRecipientResolution.Choices(listOf("John Smith", "John Brown"))
            "John Brown" -> MessageRecipientResolution.Found("+37120000002")
            else -> MessageRecipientResolution.Missing
        } })
        val draft = NativeMessageIntent("John", "I'll be late.", "sms")
        assertTrue(resolver.prepare(draft) is MessageDraftResolution.NeedsChoice)
        val selected = resolver.choose("the second one") as MessageDraftResolution.Ready
        assertEquals("+37120000002", selected.intent.recipient); assertEquals(draft.body, selected.intent.body)
        assertNull(resolver.choose("the second one"))
    }
    @Test fun expiredDraftCannotOpenComposer() = runTest {
        var at = Instant.EPOCH
        val resolver = MessageDraftResolver({ MessageRecipientResolution.Choices(listOf("John Smith", "John Brown")) }, { at })
        resolver.prepare(NativeMessageIntent("John", "secret draft", "sms")); at = at.plusSeconds(121)
        assertTrue(resolver.choose("the first one") is MessageDraftResolution.Missing)
        assertNull(resolver.choose("the first one"))
    }

    @Test fun voiceAndTypedChoicesUseTheListedDraftOnlyInItsOwnConversation() = runTest {
        val names = (1..6).map { "Contact $it" }
        val exactLookups = mutableListOf<String>()
        val resolver = MessageDraftResolver(
            resolve = { MessageRecipientResolution.Choices(names) },
            resolveChoice = { exactLookups += it; MessageRecipientResolution.Found("+37120000006") },
        )
        val draft = NativeMessageIntent("Contact", "I'll be late.", "sms")
        val prompt = resolver.prepare(draft, "origin") as MessageDraftResolution.NeedsChoice
        assertTrue(prompt.prompt.contains("6. Contact 6"))
        assertFalse(resolver.matchesNamedChoice("Choose Contact 6.", "other"))
        assertNull(resolver.choose("choose six", "other"))
        assertTrue(resolver.matchesNamedChoice("Choose Contact 6.", "origin"))
        assertTrue(resolver.choose("No, the other Contact", "origin") is MessageDraftResolution.Missing)
        assertTrue(exactLookups.isEmpty())

        val result = resolver.choose("the sixth one", "origin") as MessageDraftResolution.Ready
        assertEquals(draft.copy(recipient = "+37120000006"), result.intent)
        assertEquals(listOf("Contact 6"), exactLookups)
        assertNull(resolver.choose("choose 6", "origin"))
    }

    @Test fun stoppingWhileAContactResolvesPreventsAComposerFromOpening() = runTest {
        val lookupStarted = CompletableDeferred<Unit>()
        val releaseLookup = CompletableDeferred<Unit>()
        val resolver = MessageDraftResolver(
            resolve = { MessageRecipientResolution.Choices(listOf("John Smith", "John Brown")) },
            resolveChoice = {
                lookupStarted.complete(Unit)
                releaseLookup.await()
                MessageRecipientResolution.Found("+37120000002")
            },
        )
        resolver.prepare(NativeMessageIntent("John", "Draft", "sms"))
        val first = async { resolver.choose("choose 2") }
        lookupStarted.await()
        assertNull(resolver.choose("choose 2"))
        resolver.clear()
        releaseLookup.complete(Unit)
        assertTrue(first.await() is MessageDraftResolution.Missing)
    }

    @Test fun generalChooseRequestsRemainAvailableToTheModel() {
        assertNull(NativeCommandParser.parse("Choose a color for my living room"))
        assertNull(NativeCommandParser.parse("Choose John Brown"))
        assertTrue(NativeCommandParser.parse("Choose option three.") is NativeReferenceIntent)
        assertTrue(NativeCommandParser.parse("The fifth one.") is NativeReferenceIntent)
    }
}
