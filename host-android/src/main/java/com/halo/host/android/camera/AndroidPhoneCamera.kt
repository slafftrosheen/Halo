package com.halo.host.android.camera

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore

/** The user takes the picture in Android's camera UI and returns it to Halo's owned URI. */
object AndroidPhoneCamera {
    fun captureIntent(output: Uri? = null): Intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
        if (output != null) {
            require(output.scheme == "content")
            putExtra(MediaStore.EXTRA_OUTPUT, output)
            clipData = ClipData.newRawUri("Halo photo output", output)
            addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun available(context: Context): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) &&
            captureIntent().resolveActivity(context.packageManager) != null
}
