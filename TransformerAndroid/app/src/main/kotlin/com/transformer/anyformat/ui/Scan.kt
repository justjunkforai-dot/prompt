package com.transformer.anyformat.ui

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.transformer.anyformat.core.App
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** The scanner for paper that comes with Google's services: it finds the page, straightens it and needs no permission for the camera.
 *  All pages become one PDF in the open folder. */
object Scan {
    /** Set by the activity. */
    internal var open: (() -> Unit)? = null

    /** Phones without Google's services don't have it. */
    val isPossible: Boolean by lazy { runCatching { GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(App.context) == ConnectionResult.SUCCESS }.getOrDefault(false) }

    fun start() { open?.invoke() }

    internal fun begin(activity: Activity, show: (IntentSender) -> Unit) {
        val wishes = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        GmsDocumentScanning.getClient(wishes).getStartScanIntent(activity)
            .addOnSuccessListener { sender -> runCatching { show(sender) }.onFailure { Library.failure = SORRY } }
            .addOnFailureListener { e -> Library.failure = if ((e as? MlKitException)?.errorCode == MlKitException.UNAVAILABLE) "The scanner is still being fetched by Google Play. Try again in a minute." else SORRY }
    }
    internal fun done(result: Int, answer: Intent?) {
        if (result != Activity.RESULT_OK) return
        val paper = GmsDocumentScanningResult.fromActivityResultIntent(answer)?.pdf ?: return
        Library.add(listOf(paper.uri), named = name())
    }
    internal fun name(now: LocalDateTime = LocalDateTime.now()): String = "Scan " + now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd 'at' HH.mm", java.util.Locale.ROOT)) + ".pdf"

    private const val SORRY = "The scanner of this phone couldn't be opened. Update the Google Play services, then try again."
}
