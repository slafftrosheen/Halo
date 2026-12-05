package com.halo.app.data

internal const val MAX_SAVED_CHAT_TITLE = 80

internal fun savedChatTitle(input: String): String? =
    input.trim().takeIf { it.isNotEmpty() && it.length <= MAX_SAVED_CHAT_TITLE && input.none(Char::isISOControl) }

internal data class SavedChatRenameReceipt(val title: String, val version: String?)
