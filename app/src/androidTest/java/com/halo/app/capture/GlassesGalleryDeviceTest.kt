package com.halo.app.capture

import android.graphics.Bitmap
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.sdk.runtime.wearables.media.DeviceMediaSavedFile
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GlassesGalleryDeviceTest {
    @Test fun exportOnlyVerifiedBytes() = runBlocking {
        assumeTrue(Build.VERSION.SDK_INT >= 29 && Build.MODEL.contains("sdk", ignoreCase = true) &&
            InstrumentationRegistry.getArguments().getString("syntheticGallery") == "true")
        val resolver = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver
        val bytes = ByteArrayOutputStream().also {
            Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val file = DeviceMediaSavedFile("fixture", sha, "fixture.png", "image/png")
        val uri = publishGlassesMedia(resolver, file, bytes.inputStream()) {}
        try {
            assertArrayEquals(bytes, resolver.openInputStream(uri)!!.use { it.readBytes() })
        } finally { resolver.delete(uri, null, null) }
        assertTrue(runCatching {
            publishGlassesMedia(resolver, file, (bytes + byteArrayOf(1)).inputStream()) {}
        }.isFailure)
        var allowed = true
        assertTrue(runCatching {
            publishGlassesMedia(resolver, file, bytes.inputStream()) { check(allowed); allowed = false }
        }.isFailure)
    }
}
