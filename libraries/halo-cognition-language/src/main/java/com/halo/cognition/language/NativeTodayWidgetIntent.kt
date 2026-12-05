package com.halo.cognition.language

/** The host plans an editable Today draft. Saving and launcher placement are separate actions. */
data class NativeTodayWidgetIntent(val request: String) : NativeControlIntent {
    companion object {
        const val TOOL = "halo_page_open_draft"
        const val CAPABILITY = "workspace.read"
        const val MAX_REQUEST_LENGTH = 280
        const val REVIEW_REQUESTED = "I sent the draft to Today. Review the blocks and save it there."

        private val phrases = listOf(
            Regex("(?:create|make|build|set up) (?:me )?(?:(?:a|my) )?(?:(?:custom|today|halo|new) )*widget(?: (?:with|for) (.+))?"),
            Regex("(?:создай|сделай|собери) (?:мне )?(?:новый )?виджет(?: (?:с|для) (.+))?"),
            Regex("(?:izveido|uztaisi) (?:man )?(?:jaunu )?logrīku(?: (?:ar|priekš) (.+))?"),
            Regex("(?:utwórz|stwórz|zrób) (?:mi )?(?:nowy )?widżet(?: (?:z|dla) (.+))?"),
        )
        private val compound = Regex(
            "(?:[.!?;]|\\b(?:then|followed by|without|except|excluding|потом|без|кроме|pēc tam|bez|potem|następnie|oprócz)\\b)",
        )

        internal fun parse(command: String): NativeTodayWidgetIntent? {
            val request = phrases.firstNotNullOfOrNull { it.matchEntire(command)?.groupValues?.get(1) } ?: return null
            return request.takeIf { it.length <= MAX_REQUEST_LENGTH && !compound.containsMatchIn(it) }
                ?.let(::NativeTodayWidgetIntent)
        }
    }
}
