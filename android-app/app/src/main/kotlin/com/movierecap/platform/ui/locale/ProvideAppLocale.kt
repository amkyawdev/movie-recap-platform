package com.movierecap.platform.ui.locale

import android.content.res.Configuration
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

/**
 * Resolves string resources against the language chosen in Settings without an
 * app restart.
 *
 * The project has no androidx.appcompat dependency, so `AppCompatDelegate` /
 * `LocaleManager` per-app-language APIs are unavailable. Instead the subtree
 * gets a context whose configuration carries the requested locale, which is
 * what `stringResource` reads. System-level per-app language (launcher label,
 * notifications) still needs appcompat and is left as a TODO.
 */
@Composable
fun ProvideAppLocale(localeTag: String, content: @Composable () -> Unit) {
    val context = LocalContext.current
    // LocalActivityResultRegistryOwner resolves from LocalContext (the Activity).
    // Replacing LocalContext with a localised wrapper would hide it and make
    // rememberLauncherForActivityResult throw, so it is captured here and
    // re-provided unchanged.
    val activityResultRegistryOwner = LocalActivityResultRegistryOwner.current
    if (localeTag.isBlank()) {
        content()
        return
    }
    val localized = remember(localeTag, context) {
        runCatching {
            val base = context.resources.configuration
            if (base.locales[0].language == localeTag) {
                context
            } else {
                val config = Configuration(base)
                config.setLocale(Locale.forLanguageTag(localeTag))
                context.createConfigurationContext(config)
            }
        }.getOrDefault(context)
    }
    if (activityResultRegistryOwner != null) {
        CompositionLocalProvider(
            LocalContext provides localized,
            LocalConfiguration provides localized.resources.configuration,
            LocalActivityResultRegistryOwner provides activityResultRegistryOwner,
            content = content,
        )
    } else {
        CompositionLocalProvider(
            LocalContext provides localized,
            LocalConfiguration provides localized.resources.configuration,
            content = content,
        )
    }
}
