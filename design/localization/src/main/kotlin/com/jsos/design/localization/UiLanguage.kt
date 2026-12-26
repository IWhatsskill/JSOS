package com.jsos.design.localization

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.text.TextUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.util.Locale

data class UiLanguage(
    val tag: String,
    val nativeName: String,
)

object UiLanguages {
    val options =
        listOf(
            UiLanguage("", "System language"),
            UiLanguage("en", "English"),
            UiLanguage("de", "Deutsch"),
            UiLanguage("es", "Español"),
            UiLanguage("fr", "Français"),
            UiLanguage("pt", "Português"),
            UiLanguage("it", "Italiano"),
            UiLanguage("tr", "Türkçe"),
            UiLanguage("ar", "العربية"),
            UiLanguage("hi", "हिन्दी"),
            UiLanguage("zh-CN", "简体中文"),
            UiLanguage("ja", "日本語"),
            UiLanguage("ko", "한국어"),
        )

    fun normalizedTag(tag: String): String? = options.firstOrNull { it.tag.equals(tag, ignoreCase = true) }?.tag

    fun isSupported(tag: String): Boolean = normalizedTag(tag) != null

    fun resolvedTag(
        tag: String,
        system: LocaleList,
    ): String = resolve(tag, system).toLanguageTag()

    internal fun resolve(
        tag: String,
        system: LocaleList,
    ): Locale {
        normalizedTag(tag)?.takeIf(String::isNotEmpty)?.let { return Locale.forLanguageTag(it) }
        for (index in 0 until system.size()) {
            val preferred = system[index]
            val option =
                options.firstOrNull {
                    it.tag.isNotEmpty() && Locale.forLanguageTag(it.tag).language == preferred.language
                } ?: continue
            if (option.tag == "zh-CN" &&
                (preferred.script == "Hant" || preferred.country in setOf("HK", "MO", "TW"))
            ) {
                continue
            }
            return Locale.forLanguageTag(option.tag)
        }
        return Locale.ENGLISH
    }
}

/** Reads translated app labels without changing the app's Android or speech configuration. */
// The application convention packages all locales. Library-only lint cannot see that setting.
@SuppressLint("AppBundleLocaleChanges")
class UiResources(
    context: Context,
    tag: String,
) {
    val locale = UiLanguages.resolve(tag, context.resources.configuration.locales)
    private val translated =
        context
            .createConfigurationContext(
                Configuration(context.resources.configuration).also { config ->
                    config.setLocales(
                        if (locale ==
                            Locale.ENGLISH
                        ) {
                            LocaleList(locale)
                        } else {
                            LocaleList(locale, Locale.ENGLISH)
                        },
                    )
                },
            ).resources

    // Technical labels can use English while preferences and voice keep the selected language.
    val tools: UiResources by lazy { if (locale.language == "de") UiResources(context, "en") else this }

    fun text(
        id: Int,
        vararg args: Any,
    ): String = if (args.isEmpty()) translated.getString(id) else translated.getString(id, *args)
}

private val LocalUiResources = staticCompositionLocalOf<UiResources?> { null }

@Composable
fun ProvideUiLanguage(
    tag: String,
    mirrorLayout: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val locales = LocalConfiguration.current.locales
    val resources = remember(context, tag, locales) { UiResources(context, tag) }
    val direction =
        if (!mirrorLayout) {
            LocalLayoutDirection.current
        } else if (TextUtils.getLayoutDirectionFromLocale(resources.locale) == 1) {
            LayoutDirection.Rtl
        } else {
            LayoutDirection.Ltr
        }
    CompositionLocalProvider(
        LocalUiResources provides resources,
        LocalLayoutDirection provides direction,
        content = content,
    )
}

@Composable
fun uiLocale(): Locale = LocalUiResources.current?.locale ?: LocalConfiguration.current.locales[0]

@Composable
fun uiString(
    id: Int,
    vararg args: Any,
): String = LocalUiResources.current?.text(id, *args) ?: stringResource(id, *args)

@Composable
fun toolString(id: Int, vararg args: Any): String {
    val current = LocalUiResources.current
    if (current != null) return current.tools.text(id, *args)
    if (uiLocale().language != "de") return stringResource(id, *args)
    val context = LocalContext.current
    return remember(context) { UiResources(context, "en") }.text(id, *args)
}

@Composable
fun UiLanguagePicker(
    selectedTag: String,
    onSelected: (String) -> Unit,
) {
    var showLanguages by rememberSaveable { mutableStateOf(false) }
    val title = uiString(R.string.ui_language_title)
    val system = uiString(R.string.ui_language_system)
    val selectedName =
        UiLanguages.options.firstOrNull { it.tag.isNotEmpty() && it.tag == selectedTag }?.nativeName ?: system
    TextButton(onClick = { showLanguages = true }) { Text("$title · $selectedName") }
    if (showLanguages) {
        AlertDialog(
            onDismissRequest = { showLanguages = false },
            title = { Text(title) },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    for (language in UiLanguages.options) {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                showLanguages = false
                                onSelected(language.tag)
                            },
                        ) {
                            val name = if (language.tag.isEmpty()) system else language.nativeName
                            Text(if (language.tag == selectedTag) "✓ $name" else name)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguages = false }) { Text(uiString(R.string.ui_language_cancel)) }
            },
        )
    }
}
