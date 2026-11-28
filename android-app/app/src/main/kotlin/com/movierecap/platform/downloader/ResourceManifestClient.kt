package com.movierecap.platform.downloader

import com.movierecap.platform.core.network.BackendClient
import com.movierecap.platform.core.network.Json

/**
 * Fetches the resource manifest from the Worker. When an access token is set
 * on the client, the manifest includes private (AI model) artifacts; otherwise
 * only public essential/optional resources are returned.
 */
class ResourceManifestClient(
    private val client: BackendClient,
) {
    suspend fun fetchManifest(): ResourceManifest {
        val res = client.get("/resources/manifest")
        res.use { body ->
            return Json.json.decodeFromString<ResourceManifest>(body.body()!!.string())
        }
    }

    suspend fun fetchVersion(): ResourceVersionResponse {
        val res = client.get("/resources/version")
        res.use { body ->
            return Json.json.decodeFromString<ResourceVersionResponse>(body.body()!!.string())
        }
    }
}