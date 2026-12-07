package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

/**
 * v1.63 his bottom shadow (files/reel_nov1/bottom_shadow.jpg, a pure grey gradient) bundled as assets/edit/bottom_shadow.png:
 * black with alpha = 255 − grey, so drawing it over the frame is exactly a MULTIPLY by the original ([V163Edit.overBlack] == [V163Edit.multiply]).
 * 360x640 (9:16), stretched to the frame. Loaded once.
 */
object V163Shadow {
    const val ASSET = "edit/bottom_shadow.png"
    @Volatile private var bmp: Bitmap? = null
    fun get(ctx: Context): Bitmap? = bmp ?: try { ctx.assets.open(ASSET).use { BitmapFactory.decodeStream(it) }?.also { bmp = it } } catch (_: Throwable) { null }
}
