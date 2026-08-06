package com.yayacash.engine.updates

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class UpdateManifest(
    val schemaVersion: Int = 1,
    val packageName: String = "",
    val latest: UpdateRelease,
)

@Serializable
data class UpdateRelease(
    val versionCode: Int = 0,
    val versionName: String = "",
    val url: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0,
    val releaseDate: String = "",
    val minSdk: Int = 23,
    val releaseNotes: List<String> = emptyList(),
)

object UpdateManifestParser {
    val json = Json { ignoreUnknownKeys = true }

    fun parse(raw: String): UpdateManifest = json.decodeFromString(UpdateManifest.serializer(), raw)
}
