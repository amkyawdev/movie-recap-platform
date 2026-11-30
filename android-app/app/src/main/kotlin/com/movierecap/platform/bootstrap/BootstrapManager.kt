package com.movierecap.platform.bootstrap

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.movierecap.platform.downloader.ResourceManager

/**
 * Post-install bootstrap: the app installs first, only then does it fetch the
 * resource manifest and download essential resources in the background.
 * Large AI models are NEVER auto-downloaded here — they are on-demand only,
 * gated behind explicit user action and device/storage checks.
 */
class BootstrapManager(
    private val context: Context,
    private val resourceManager: ResourceManager,
) {
    sealed interface Outcome {
        data object Done : Outcome
        data class Blocked(val reason: String) : Outcome
    }

    /**
     * Runs after first launch (or after feature-flag trigger). Enqueues the
     * essential resources when network + storage allow it. Returns Blocked with
     * a concrete reason otherwise (reported, never silently ignored).
     */
    suspend fun ensurePostInstallResources(): Outcome {
        if (!hasNetwork(context)) {
            return Outcome.Blocked("No network connection. Resources will download when online.")
        }
        val manifest = runCatching { resourceManager.refreshManifest() }
            .getOrElse { return Outcome.Blocked("Could not fetch resource manifest: ${it.message}") }

        val essentials = manifest.packs
            .filter { it.category == "essential" }
            .flatMap { it.resources }
            .filter { resourceManager.canDownload(it) } // never models: AI is server-side
        for (entry in essentials) {
            val problems = resourceManager.downloadManager.preflightChecks(entry)
            if (problems.isNotEmpty()) {
                // Keep going only if storage is short; report as blocked once.
                return Outcome.Blocked(problems.joinToString(" "))
            }
            resourceManager.enqueue(entry)
        }
        return Outcome.Done
    }

    private fun hasNetwork(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}