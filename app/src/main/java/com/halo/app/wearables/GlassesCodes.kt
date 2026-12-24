package com.halo.app.wearables

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** One local result. Never dispatch an intent, join a network or forward a code to the display. */
internal data class GlassesCode(val format: String, val value: String)

internal fun displayCode(text: String): String = if (text.length > 2048) "" else text.map { c ->
    if (c.isISOControl() || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069') ' ' else c
}.joinToString("").trim()

internal fun sensitiveCode(text: String): Boolean {
    val lower = text.trimStart().lowercase()
    return listOf("wifi:", "otpauth:", "otpauth-migration:", "dpp:", "begin:vcard", "mecard:",
        "bitcoin:", "ethereum:", "fido:/", "smsto:").any { lower.startsWith(it) } ||
        listOf("token=", "password=", "secret=", "apikey=", "api_key=").any { it in lower }
}

@androidx.compose.runtime.Composable
internal fun CodeDisclosure(content: String, body: @androidx.compose.runtime.Composable () -> Unit) {
    val revealed = androidx.compose.runtime.remember(content) { androidx.compose.runtime.mutableStateOf(false) }
    if (!revealed.value && sensitiveCode(content)) {
        androidx.compose.material3.TextButton({ revealed.value = true }) {
            androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.ob_reveal))
        }
    } else body()
}

internal suspend fun readGlassesCode(bitmap: Bitmap): GlassesCode? {
    val width = bitmap.width
    val height = bitmap.height
    val side = maxOf(width, height)
    val sample = if (side > 1600) Bitmap.createScaledBitmap(bitmap,
        (width * 1600L / side).toInt().coerceAtLeast(1),
        (height * 1600L / side).toInt().coerceAtLeast(1), true) else bitmap
    val pixels = IntArray(sample.width * sample.height)
    sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
    val source = RGBLuminanceSource(sample.width, sample.height, pixels)
    val reader = MultiFormatReader()
    reader.setHints(mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX,
            BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
            BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.AZTEC, BarcodeFormat.PDF_417),
        DecodeHintType.TRY_HARDER to true
    ))
    for (input in listOf(source, source.invert())) {
        currentCoroutineContext().ensureActive()
        val decoded = try { reader.decodeWithState(BinaryBitmap(HybridBinarizer(input))) }
        catch (_: NotFoundException) { continue } finally { reader.reset() }
        val value = displayCode(decoded.text.orEmpty())
        if (value.isNotEmpty()) return GlassesCode(decoded.barcodeFormat.name.replace('_', ' '), value)
    }
    return null
}
