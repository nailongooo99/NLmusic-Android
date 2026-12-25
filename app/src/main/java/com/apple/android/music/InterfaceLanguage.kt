package com.apple.android.music

import android.app.LocaleManager
import android.os.LocaleList
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

@Composable
internal fun InterfaceLanguagePreference() {
    val context = LocalContext.current
    val manager = context.getSystemService(LocaleManager::class.java)
    val system = stringResource(R.string.locale_system)
    val choices = linkedMapOf("" to system, "zh-Hans" to "简体中文", "zh-Hant" to "繁體中文",
        "en" to "English", "ja" to "日本語", "ru" to "Русский", "ko" to "한국어")
    val selected = manager?.applicationLocales?.toLanguageTags()?.substringBefore(',').orEmpty()
    val label = choices[selected] ?: if (selected.isBlank()) system else selected
    GlasmioCascadeChoiceRow(stringResource(R.string.interface_language), label,
        choices.values.toList(), showTopSeparator = true) { chosen ->
        choices.entries.firstOrNull { it.value == chosen }?.let { entry ->
            manager?.applicationLocales = if (entry.key.isBlank()) LocaleList.getEmptyLocaleList()
                else LocaleList.forLanguageTags(entry.key)
        }
    }
    InfoNote(stringResource(R.string.locale_partial_note))
}
