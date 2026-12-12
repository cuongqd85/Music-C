package com.cloudpulse.music.cloud

import com.cloudpulse.music.domain.model.CloudProviderType

data class CloudItem(
  val remoteId: String,
  val name: String,
  val isFolder: Boolean,
  val mimeType: String? = null,
  val sizeBytes: Long = 0L,
  val path: String? = null,
  val modifiedAtEpochMs: Long? = null,
  val thumbnailUrl: String? = null
)

data class CloudFolderPage(
  val items: List<CloudItem>,
  val nextPageToken: String? = null
)

/**
 * Represents a single folder containing one or more audio tracks discovered during
 * recursive cloud scanning. Each non-empty folder maps to its own distinct Album.
 */
data class ScannedFolderAlbum(
  val folderId: String,
  val folderName: String,
  val folderPath: String,
  val audioItems: List<CloudItem>,
  val cueItems: List<CloudItem> = emptyList()
)

/**
 * Pure-Kotlin helper that turns scanned folder albums into cleanly named Albums,
 * applying an optional user override for single-folder imports and disambiguating
 * colliding subfolder names using their parent folder name.
 */
object FolderAlbumPlanner {
  fun resolveDisplayNames(
    folderAlbums: List<ScannedFolderAlbum>,
    customSingleAlbumTitle: String = ""
  ): List<ScannedFolderAlbum> {
    val nonEmpty = folderAlbums.filter { album -> album.audioItems.any { !it.isFolder } }
    if (nonEmpty.isEmpty()) return emptyList()

    val cleanOverride = customSingleAlbumTitle.trim()
    if (nonEmpty.size == 1 && cleanOverride.isNotBlank()) {
      return listOf(nonEmpty.first().copy(folderName = cleanOverride))
    }

    val nameCounts = nonEmpty.groupingBy { it.folderName.trim().lowercase() }.eachCount()
    return nonEmpty.map { album ->
      val baseName = album.folderName.trim().ifBlank { "Thư mục Google Drive" }
      val hasCollision = (nameCounts[baseName.lowercase()] ?: 0) > 1
      val resolvedName = if (hasCollision) {
        val parentSegment = album.folderPath
          .split('/')
          .map { it.trim() }
          .filter { it.isNotBlank() }
          .dropLast(1)
          .lastOrNull()
        if (!parentSegment.isNullOrBlank() && !parentSegment.equals(baseName, ignoreCase = true)) {
          "$parentSegment - $baseName"
        } else {
          baseName
        }
      } else {
        baseName
      }
      album.copy(folderName = resolvedName)
    }
  }

  /**
   * Flattens all subfolders' audio files into a single [ScannedFolderAlbum] named after the parent folder.
   * Useful when a shared parent folder has many tiny subfolders (1–2 songs each).
   */
  fun flattenToSingleParentAlbum(
    folderAlbums: List<ScannedFolderAlbum>,
    rootFolderId: String,
    rootFolderName: String,
    rootPath: String,
    customSingleAlbumTitle: String = ""
  ): List<ScannedFolderAlbum> {
    val allAudio = folderAlbums
      .flatMap { it.audioItems }
      .filterNot { it.isFolder }
      .distinctBy { it.remoteId }
    if (allAudio.isEmpty()) return emptyList()

    val allCue = folderAlbums
      .flatMap { it.cueItems }
      .filterNot { it.isFolder }
      .distinctBy { it.remoteId }

    val effectiveName = customSingleAlbumTitle.trim().takeIf { it.isNotBlank() }
      ?: rootFolderName.trim().takeIf { it.isNotBlank() }
      ?: folderAlbums.firstOrNull()?.folderName?.trim()?.takeIf { it.isNotBlank() }
      ?: "Album Thư Mục"

    val effectiveId = rootFolderId.trim().takeIf { it.isNotBlank() }
      ?: folderAlbums.first().folderId

    val effectivePath = rootPath.trim().takeIf { it.isNotBlank() }
      ?: folderAlbums.first().folderPath

    return listOf(
      ScannedFolderAlbum(
        folderId = effectiveId,
        folderName = effectiveName,
        folderPath = effectivePath,
        audioItems = allAudio,
        cueItems = allCue
      )
    )
  }
}

/**
 * Resolved HTTP request needed by Media3 CloudDataSource to stream with HTTP Range (206).
 * For Dropbox, [headers] includes `Dropbox-API-Arg` alongside `Authorization`.
 */
data class CloudStreamRequest(
  val url: String,
  val headers: Map<String, String> = emptyMap()
)

/**
 * Unified contract implemented by Google Drive, Direct URL/Local (Phase 2 MVP),
 * and pluggable OneDrive, Dropbox, WebDAV connectors.
 */
interface CloudProvider {
  val type: CloudProviderType

  suspend fun listFolder(
    accountId: String,
    folderId: String?,
    pageToken: String? = null
  ): Result<CloudFolderPage>

  suspend fun resolveStreamRequest(
    accountId: String,
    remoteFileId: String
  ): Result<CloudStreamRequest>

  suspend fun refreshAccessToken(accountId: String): Result<String>
}
