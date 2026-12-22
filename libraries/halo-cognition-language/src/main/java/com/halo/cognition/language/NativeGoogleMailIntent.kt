package com.halo.cognition.language

data class NativeGoogleMailIntent(val query: String? = null, val messageId: String? = null) : NativeControlIntent

internal object NativeGoogleMailParser {
    fun parse(raw: String): NativeControlIntent? {
        val command = raw.lowercase(java.util.Locale.ROOT)
        if (command in setOf("read my gmail inbox", "read gmail inbox", "parādi manu gmail iesūtni", "покажи мою почту gmail", "pokaż skrzynkę gmail"))
            return NativeGoogleMailIntent(query = "in:inbox")
        when (command) {
            "show unread gmail", "покажи непрочитанные письма gmail", "rādi nelasītos gmail ziņojumus",
            "pokaż nieprzeczytane wiadomości gmail" -> return NativeGoogleMailIntent(query = "in:inbox is:unread")
            "show gmail attachments", "покажи письма с вложениями gmail", "rādi gmail vēstules ar pielikumiem",
            "pokaż wiadomości gmail z załącznikami" -> return NativeGoogleMailIntent(query = "has:attachment")
        }
        val query = ChatServiceCommand.GMAIL.argument(raw) ?: return null
        return if (query.isNotBlank() && query.length <= 500 && raw.none(Char::isISOControl)) NativeGoogleMailIntent(query = query)
            else NativeClarificationIntent("Specify a Gmail search up to 500 characters.")
    }
}
