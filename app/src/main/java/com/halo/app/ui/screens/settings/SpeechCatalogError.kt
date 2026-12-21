package com.halo.app.ui.screens.settings

import com.halo.app.R
import com.halo.sdk.provider.RemoteDispatchBlocked
import com.halo.sdk.provider.SpeechErrorCode
import com.halo.sdk.provider.SpeechProviderException
import java.io.IOException

internal fun speechCatalogError(error: Exception): Int = when (error) {
    is RemoteDispatchBlocked -> R.string.speech_catalog_error_blocked
    is IOException -> R.string.speech_catalog_error_connection
    is SpeechProviderException -> when (error.code) {
        SpeechErrorCode.AUTHENTICATION_FAILED, SpeechErrorCode.NOT_CONFIGURED -> R.string.speech_catalog_error_key
        SpeechErrorCode.INSUFFICIENT_CREDITS -> R.string.speech_catalog_error_credits
        SpeechErrorCode.RATE_LIMITED -> R.string.speech_catalog_error_rate
        SpeechErrorCode.NETWORK_ERROR -> R.string.speech_catalog_error_connection
        SpeechErrorCode.MODEL_NOT_AVAILABLE -> R.string.speech_catalog_error_empty
        else -> R.string.speech_catalog_error_invalid
    }
    else -> R.string.speech_catalog_error_invalid
}
