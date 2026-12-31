package com.cpsauldev.sapere

import android.view.View

/** Whether [createPenOverlay] has one for this device. */
const val hasMakerPen = false

/** This build doesn't have the libraries of any maker. Those of Onyx are added with `-Ponyx`. */
@Suppress("UNUSED_PARAMETER")
fun createPenOverlay(view: View): PenOverlay? = null
