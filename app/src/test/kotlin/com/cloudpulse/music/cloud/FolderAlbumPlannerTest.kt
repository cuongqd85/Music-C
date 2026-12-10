package com.cloudpulse.music.cloud

import org.junit.Assert.assertEquals
import org.junit.Test

class FolderAlbumPlannerTest {

  private fun audioItem(id: String, name: String) = CloudItem(
    remoteId = id,
    name = name,
    isFolder = false,
    mimeType = "audio/mpeg"
  )

  @Test
  fun resolveDisplayNames_keepsMultipleSubfoldersAsSeparateAlbums() {
    val scanned = listOf(
      ScannedFolderAlbum("f1", "Nhạc Vàng Vol 1", "Google Drive / Nhạc / Nhạc Vàng Vol 1", listOf(audioItem("a1", "Song 1.mp3"))),
      ScannedFolderAlbum("f2", "Nhạc Trịnh Acoustic", "Google Drive / Nhạc / Nhạc Trịnh Acoustic", listOf(audioItem("a2", "Song 2.mp3"))),
      ScannedFolderAlbum("f3", "Empty Folder", "Google Drive / Nhạc / Empty Folder", emptyList())
    )

    val resolved = FolderAlbumPlanner.resolveDisplayNames(scanned, customSingleAlbumTitle = "Ignored Multi Title")
    assertEquals(2, resolved.size)
    assertEquals("Nhạc Vàng Vol 1", resolved[0].folderName)
    assertEquals("Nhạc Trịnh Acoustic", resolved[1].folderName)
  }

  @Test
  fun resolveDisplayNames_appliesCustomTitleOnlyWhenSingleFolderFound() {
    val single = listOf(
      ScannedFolderAlbum("f1", "Old Folder Name", "Google Drive / Old Folder Name", listOf(audioItem("a1", "Song 1.mp3")))
    )
    val resolved = FolderAlbumPlanner.resolveDisplayNames(single, customSingleAlbumTitle = "Tuyển Tập Riêng")
    assertEquals(1, resolved.size)
    assertEquals("Tuyển Tập Riêng", resolved[0].folderName)
  }

  @Test
  fun resolveDisplayNames_disambiguatesCollidingSubfolderNamesWithParentFolder() {
    val scanned = listOf(
      ScannedFolderAlbum("f1", "CD 1", "Google Drive / Khánh Ly / CD 1", listOf(audioItem("a1", "1.mp3"))),
      ScannedFolderAlbum("f2", "CD 1", "Google Drive / Lệ Quyên / CD 1", listOf(audioItem("a2", "2.mp3")))
    )
    val resolved = FolderAlbumPlanner.resolveDisplayNames(scanned)
    assertEquals(2, resolved.size)
    assertEquals("Khánh Ly - CD 1", resolved[0].folderName)
    assertEquals("Lệ Quyên - CD 1", resolved[1].folderName)
  }
}
