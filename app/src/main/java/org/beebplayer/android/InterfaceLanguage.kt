// SPDX-License-Identifier: GPL-3.0-or-later
package org.beebplayer.android

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList

internal enum class InterfaceLanguage(val tag: String, val label: Int) {
    SYSTEM("", R.string.use_system),
    ENGLISH("en", R.string.english),
    WELSH("cy", R.string.welsh);

    fun select(activity: Activity) {
        if (this == current(activity)) return
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tag)
        } else {
            preferences(activity).edit().putString(KEY, tag).apply()
            activity.recreate()
        }
    }

    companion object {
        private const val KEY = "interfaceLanguage"
        private fun preferences(context: Context) = context.getSharedPreferences("BeebLocal", Context.MODE_PRIVATE)

        fun current(context: Context): InterfaceLanguage {
            val tag = if (Build.VERSION.SDK_INT >= 33) {
                val locales = context.getSystemService(LocaleManager::class.java).applicationLocales
                if (locales.isEmpty) null else locales[0].language
            } else {
                preferences(context).getString(KEY, "")
            }
            return entries.firstOrNull { it.tag == tag } ?: SYSTEM
        }

        // Only override locales so density, font scale and other TV configuration changes still propagate.
        fun attach(activity: Activity, base: Context) {
            if (Build.VERSION.SDK_INT >= 33) return
            val language = current(base)
            if (language != SYSTEM) activity.applyOverrideConfiguration(Configuration().apply {
                setLocales(LocaleList.forLanguageTags(language.tag))
            })
        }
    }
}
