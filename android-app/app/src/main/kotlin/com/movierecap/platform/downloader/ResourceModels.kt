package com.movierecap.platform.downloader

import kotlinx.serialization.Serializable

/** Mirrors the Worker /api/v1/resources/manifest contract. */
@Serializable
data class ResourceManifest(
    val manifestVersion: Int = 1,
    val generatedAt: String? = null,
    val authenticated: Boolean = false,
    val packs: List<ResourcePack> = emptyList(),
)

@Serializable
data class ResourcePack(
    val id: String,
    val displayName: String? = null,
    val category: String = "optional", // essential | optional | ai
    val description: String? = null,
    val resources: List<ResourceEntry> = emptyList(),
)

@Serializable
data class ResourceEntry(
    val id: String,
    val kind: String = "file", // lut | transition | sfx | font | template | model
    val name: String? = null,
    val version: String = "0.0.0",
    val sizeBytes: Long = 0,
    val sha256: String = "",
    val optional: Boolean = false,
    val requires: List<String> = emptyList(),
    val downloadUrl: String = "",
)

@Serializable
data class ResourceVersionResponse(
    val manifestVersion: Int = 1,
    val generatedAt: String? = null,
)

/** Download lifecycle state surfaced to the UI. */
enum class DownloadState { PENDING, DOWNLOADING, VERIFYING, INSTALLING, ACTIVE, FAILED, CANCELLED }

data class ResourceStatus(
    val resourceId: String,
    val version: String,
    val state: DownloadState,
    val bytesDownloaded: Long = 0,
    val totalBytes: Long = 0,
    val error: String? = null,
)