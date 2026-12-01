package com.movierecap.platform.di

import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkManager
import com.movierecap.platform.ai.AiClient
import com.movierecap.platform.auth.AuthRepository
import com.movierecap.platform.bootstrap.BootstrapManager
import com.movierecap.platform.core.network.BackendClient
import com.movierecap.platform.core.network.DeviceInfo
import com.movierecap.platform.core.network.TokenStore
import com.movierecap.platform.core.security.KeystorePrefs
import com.movierecap.platform.core.settings.AppSettings
import com.movierecap.platform.downloader.FileIntegrityVerifier
import com.movierecap.platform.downloader.ResourceCleanupManager
import com.movierecap.platform.downloader.ResourceDownloadManager
import com.movierecap.platform.downloader.ResourceInstaller
import com.movierecap.platform.downloader.ResourceManager
import com.movierecap.platform.downloader.ResourceManifestClient
import com.movierecap.platform.downloader.ResourceRegistry
import com.movierecap.platform.downloader.ResourceVersionManager
import com.movierecap.platform.editor.engine.VideoExportPipeline
import com.movierecap.platform.editor.livepreview.PreviewTimelineRepository
import com.movierecap.platform.editor.project.ProjectRepository
import com.movierecap.platform.flags.FeatureFlags
import com.movierecap.platform.render.RenderController
import com.movierecap.platform.render.RenderHistoryStore
import com.movierecap.platform.translate.GeminiTranslator
import com.movierecap.platform.translate.OpenAiTranslator
import com.movierecap.platform.translate.TextTranslator
import com.movierecap.platform.translate.TranslatorFactory
import com.movierecap.platform.tts.DeviceTtsProvider
import com.movierecap.platform.tts.GeminiTtsProvider
import com.movierecap.platform.tts.ElevenLabsTtsProvider
import com.movierecap.platform.tts.HuggingFaceTtsProvider
import com.movierecap.platform.tts.nara.NaraTtsProvider
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Manual dependency container (no DI framework) — matches the project's style.
 * Wires shared singletons; the Android ViewModel factory and WorkManager
 * retrieve dependencies through [com.movierecap.platform.MovieRecapApp.container].
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // Network / auth --------------------------------------------------------
    val tokenStore = TokenStore(appContext)
    val deviceId: String = DeviceInfo.deviceId(appContext)
    val deviceName: String = DeviceInfo.deviceName(appContext)

    val backendClient = BackendClient(tokenStore)
    val authRepository = AuthRepository(backendClient, tokenStore)

    init {
        // Wire the 401-refresh hook once AuthRepository exists.
        backendClient.refreshHook = { authRepository.refreshCurrentSession() }
        // Restore the in-memory access token from disk on cold start.
        applicationScope.launch {
            // A corrupt DataStore file must not take the whole app down: this
            // runs on the main dispatcher, so an uncaught throw would crash.
            runCatching {
                val stored = tokenStore.tokens.first()
                backendClient.accessToken = stored.accessToken
            }
        }
    }

    // Resources ---------------------------------------------------------------
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    private val resourceManifestClient = ResourceManifestClient(backendClient)
    private val registry = ResourceRegistry(appContext)
    val resourceDownloadManager by lazy {
        ResourceDownloadManager(
            appContext,
            httpClient,
            FileIntegrityVerifier(),
            ResourceInstaller(registry),
            registry,
        )
    }
    // WorkManager is only needed for resource downloads; constructing it lazily
    // keeps startup working even if the platform initializer is unavailable.
    val resourceManager by lazy {
        ResourceManager(
            appContext,
            resourceManifestClient,
            resourceDownloadManager,
            ResourceVersionManager(registry),
            registry,
            ResourceCleanupManager(appContext),
            workManager(),
        )
    }
    val bootstrapManager by lazy { BootstrapManager(appContext, resourceManager) }

    // Features -----------------------------------------------------------------
    val featureFlags = FeatureFlags()
    val aiClient = AiClient(backendClient)
    val previewTimelineRepository = PreviewTimelineRepository()
    val exportPipeline by lazy { VideoExportPipeline() }

    // Local editing / render / settings --------------------------------------
    val keystorePrefs = KeystorePrefs(appContext)
    val appSettings = AppSettings(appContext)
    val projectRepository = ProjectRepository(appContext)
    val renderHistoryStore = RenderHistoryStore(appContext)
    val renderController by lazy {
        RenderController(appContext, exportPipeline, renderHistoryStore, applicationScope)
    }

    // TTS providers. Tokens/keys are injected at call time from KeystorePrefs,
    // never baked into the app or build config.
    val deviceTtsProvider = DeviceTtsProvider(appContext)
    val huggingFaceTtsProvider = HuggingFaceTtsProvider {
        keystorePrefs.get(KeystorePrefs.HF_TOKEN)
    }
    val elevenLabsTtsProvider = ElevenLabsTtsProvider {
        keystorePrefs.get(KeystorePrefs.ELEVENLABS_API_KEY)
    }
    // Offline Burmese TTS (Nara Mini v1, Apache-2.0). The TTS screen uses this
    // provider only; the cloud providers below are kept for future use.
    val naraTtsProvider by lazy { NaraTtsProvider(appContext) }

    val geminiTtsProvider = GeminiTtsProvider {
        keystorePrefs.get(KeystorePrefs.GEMINI_API_KEY)
    }

    // Translation for SRT/TXT scripts: Gemini first, then OpenAI. Both keys are
    // optional and Keystore-backed; without one the UI explains what is missing.
    private val geminiTranslator = GeminiTranslator(apiKeyProvider = { keystorePrefs.get(KeystorePrefs.GEMINI_API_KEY) })
    private val openAiTranslator = OpenAiTranslator(apiKeyProvider = { keystorePrefs.get(KeystorePrefs.OPENAI_API_KEY) })

    /**
     * WorkManager without androidx.startup: the default initialiser is removed
     * from the manifest, so the first real use configures it. This keeps a
     * failing WorkManager out of the app-start path entirely.
     */
    private fun workManager(): WorkManager {
        runCatching { WorkManager.getInstance(appContext) }.getOrNull()?.let { return it }
        WorkManager.initialize(appContext, Configuration.Builder().build())
        return WorkManager.getInstance(appContext)
    }

    fun translator(): TextTranslator = TranslatorFactory.resolve(
        geminiKey = keystorePrefs.get(KeystorePrefs.GEMINI_API_KEY),
        openAiKey = keystorePrefs.get(KeystorePrefs.OPENAI_API_KEY),
    )
}