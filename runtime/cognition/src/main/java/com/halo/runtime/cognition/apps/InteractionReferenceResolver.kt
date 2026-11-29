package com.halo.runtime.cognition.apps

import com.halo.cognition.language.*
import java.time.Duration
import java.time.Instant

data class ApplicationReference(val name: String, val packageName: String? = null)

sealed interface ReferenceResolution {
    data class Resolved(val intent: Intent) : ReferenceResolution
    data class Ambiguous(val prompt: String) : ReferenceResolution
    data class Missing(val prompt: String) : ReferenceResolution
    data class Expired(val prompt: String) : ReferenceResolution
}

/** One recent, in-memory referent from the current conversation. */
class InteractionReferenceResolver(private val now: () -> Instant = Instant::now, private val ttlSeconds: Long = 120) {
    private data class Context(val conversationId: String?, val createdAt: Instant,
        val intent: Intent? = null, val confirmed: Boolean = false)

    private var observedForeground: String? = null
    private var context: Context? = null
    private var generation = 0L

    @Synchronized fun clear() {
        generation++
        context = null
    }

    @Synchronized fun forgetIn(conversationId: String?) {
        if (context?.let { it.conversationId == conversationId } == true) clear()
    }

    @Synchronized fun foregroundChanged(app: ApplicationReference?) {
        val target = when (val intent = context?.intent) {
            is NativeOpenApplicationIntent -> intent.application
            is NativeTargetMediaIntent -> intent.application
            else -> null
        }
        if (target != null && observedForeground != null && observedForeground != app?.packageName &&
            !target.equals(app?.name, ignoreCase = true) && !target.equals(app?.packageName, ignoreCase = true)) clear()
        observedForeground = app?.packageName
    }

    @Synchronized fun begin(conversationId: String?): Long {
        context = Context(conversationId, now())
        return ++generation
    }

    @Synchronized fun remember(intent: Intent, generation: Long, confirmed: Boolean) {
        if (generation != this.generation) return
        val referent = when (intent) {
            is NativeOpenApplicationIntent, is NativeTargetMediaIntent,
            is VolumeIntent, is BrightnessIntent, is RingerIntent, PlayIntent, PauseIntent -> intent
            else -> null
        }
        context = context?.copy(intent = referent, confirmed = confirmed)
    }

    @Synchronized fun resolve(text: String, conversationId: String?): ReferenceResolution {
        val current = context?.takeIf { it.conversationId == conversationId }
            ?: return ReferenceResolution.Missing("What should I use for this action?")
        if (Duration.between(current.createdAt, now()).seconds !in 0 until ttlSeconds) {
            clear()
            return ReferenceResolution.Expired("That reference expired. Please name the app or control.")
        }

        val previous = current.intent
        val targetApp = when (previous) {
            is NativeOpenApplicationIntent -> previous.application
            is NativeTargetMediaIntent -> previous.application
            else -> null
        }
        val command = ConversationSemantics.commandText(text).lowercase()
        val result = when (command) {
            "open it", "open that app" -> targetApp?.let(::NativeOpenApplicationIntent)
            "pause it" -> targetApp?.let { NativeTargetMediaIntent("pause", it) }
                ?: PauseIntent.takeIf { previous == PlayIntent || previous == PauseIntent }
            "turn it down", "turn it up" -> VolumeIntent(direction = command.substringAfterLast(' '))
                .takeIf { previous is VolumeIntent || previous is NativeTargetMediaIntent ||
                    previous == PlayIntent || previous == PauseIntent }
            "again", "do that again" -> previous.takeIf { current.confirmed && when (it) {
                is VolumeIntent, is BrightnessIntent, is RingerIntent, PauseIntent -> true
                is NativeTargetMediaIntent -> it.action == "pause"
                else -> false
            } }
            else -> absoluteControl.matchEntire(command)?.groupValues?.get(1)?.toInt()?.let { percent ->
                when (previous) {
                    is VolumeIntent -> VolumeIntent(percent = percent).takeIf { percent in 0..100 }
                    is BrightnessIntent -> BrightnessIntent(percent).takeIf { percent in 1..100 }
                    else -> null
                }
            }
        }
        return if (result != null) ReferenceResolution.Resolved(result)
        else ReferenceResolution.Ambiguous("Please name the target and action.")
    }

    private companion object {
        val absoluteControl = Regex("^(?:make it|set it to) (\\d{1,3})(?: percent|%)?$")
    }
}
