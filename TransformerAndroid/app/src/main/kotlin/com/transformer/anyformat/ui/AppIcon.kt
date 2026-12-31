package com.transformer.anyformat.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import com.transformer.anyformat.core.App
import java.io.File

/** The picture of an app that's still in its package. */
internal fun appIcon(file: File, side: Int): Bitmap? {
    val packages = App.context.packageManager
    val about = packages.getPackageArchiveInfo(file.path, 0)?.applicationInfo ?: return null
    about.sourceDir = file.path
    about.publicSourceDir = file.path
    val icon = about.loadIcon(packages)
    return Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { icon.setBounds(0, 0, side, side); icon.draw(Canvas(it)) }
}
