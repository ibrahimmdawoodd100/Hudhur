package com.hudhur.core.ui

import java.util.Locale

/** Tiny bilingual helper: Arabic when the phone is in Arabic, English otherwise. */
object L {
    val isArabic: Boolean get() = Locale.getDefault().language == "ar"
    fun t(ar: String, en: String): String = if (isArabic) ar else en
}
