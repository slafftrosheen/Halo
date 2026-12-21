package com.halo.app.ui

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import java.io.File

/** Render synthetic fixtures only. No user documents or screenshots leave the build directory. */
internal fun ComposeContentTestRule.saveToolPreview(name: String) {
    val image = onRoot().captureToImage().asAndroidBitmap()
    val target = File("build/reports/halo-tools/$name.png")
    target.parentFile?.mkdirs()
    target.outputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
}
