package com.ak.akonvert

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ak.akonvert.domain.model.LocalFileItem
import com.ak.akonvert.filemanager.FileDeleteResult
import com.ak.akonvert.filemanager.LocalFileManager
import com.ak.akonvert.ui.screens.files.MyFilesScreen
import com.ak.akonvert.ui.screens.files.MyFilesViewModel
import com.ak.akonvert.ui.theme.AkonvertTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MyFilesSafeDeleteTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun deleteIconRequiresConfirmationAndCancelLeavesFileIntactBeforeConfirmRemovesOnlySelectedFile() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileManager = LocalFileManager(context)
        val outDir = fileManager.outputDirectory
        val subdir = File(outDir, "keep_folder").apply { mkdirs() }
        val alphaFile = File(outDir, "alpha_test.txt").apply { writeText("alpha payload") }
        val betaFile = File(outDir, "beta_keep.txt").apply { writeText("beta payload") }
        val nestedFile = File(subdir, "nested_keep.txt").apply { writeText("nested payload") }

        try {
            val viewModel = MyFilesViewModel(fileManager)
            composeRule.setContent {
                AkonvertTheme(darkTheme = true) {
                    MyFilesScreen(viewModel = viewModel)
                }
            }

            composeRule.onNodeWithText("alpha_test.txt").assertIsDisplayed()
            composeRule.onNodeWithText("beta_keep.txt").assertIsDisplayed()

            // 1. Tap Delete opens confirmation dialog and does NOT delete file yet
            composeRule.onNodeWithContentDescription("Delete alpha_test.txt").performClick()
            composeRule.onNodeWithText("Delete file permanently?").assertIsDisplayed()
            composeRule.onNodeWithText(
                "This action permanently deletes only this selected file and cannot be undone."
            ).assertIsDisplayed()
            assertTrue(alphaFile.exists())

            // 2. Cancel closes dialog without modifying file
            composeRule.onNodeWithText("Cancel").performClick()
            composeRule.onNodeWithText("Delete file permanently?").assertDoesNotExist()
            assertTrue(alphaFile.exists())
            assertTrue(betaFile.exists())

            // 3. Confirmed Delete removes only alpha_test.txt and refreshes list
            composeRule.onNodeWithContentDescription("Delete alpha_test.txt").performClick()
            composeRule.onNodeWithText("Delete").performClick()

            composeRule.waitUntil(timeoutMillis = 5_000L) { !alphaFile.exists() }
            assertFalse(alphaFile.exists())
            assertTrue(betaFile.exists())
            assertTrue(subdir.exists())
            assertTrue(nestedFile.exists())
            assertTrue(outDir.exists())

            composeRule.onNodeWithText("alpha_test.txt").assertDoesNotExist()
            composeRule.onNodeWithText("beta_keep.txt").assertIsDisplayed()
        } finally {
            alphaFile.delete()
            betaFile.delete()
            nestedFile.delete()
            subdir.delete()
        }
    }

    @Test
    fun internalSafetyRejectsOutsidePathsDirectoriesAndMissingFiles() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fileManager = LocalFileManager(context)

        val outsideFile = File(context.cacheDir, "outside_do_not_delete.txt").apply {
            writeText("protected")
        }
        val nestedDir = File(fileManager.outputDirectory, "protected_dir").apply { mkdirs() }

        try {
            val outsideResult = fileManager.deleteFile(
                LocalFileItem(
                    id = outsideFile.absolutePath,
                    name = outsideFile.name,
                    extension = "TXT",
                    mimeType = "text/plain",
                    sizeBytes = outsideFile.length(),
                    lastModifiedMillis = outsideFile.lastModified(),
                    uriString = Uri.fromFile(outsideFile).toString(),
                    isAppOutput = true
                )
            )
            assertTrue(outsideResult is FileDeleteResult.Failure)
            assertTrue(outsideFile.exists())

            val dirResult = fileManager.deleteFile(
                LocalFileItem(
                    id = nestedDir.absolutePath,
                    name = nestedDir.name,
                    extension = "DIR",
                    mimeType = "inode/directory",
                    sizeBytes = 0L,
                    lastModifiedMillis = nestedDir.lastModified(),
                    uriString = Uri.fromFile(nestedDir).toString(),
                    isAppOutput = true
                )
            )
            assertTrue(dirResult is FileDeleteResult.Failure)
            assertTrue(nestedDir.exists())

            val missingResult = fileManager.deleteFile(
                LocalFileItem(
                    id = File(fileManager.outputDirectory, "does_not_exist.txt").absolutePath,
                    name = "does_not_exist.txt",
                    extension = "TXT",
                    mimeType = "text/plain",
                    sizeBytes = 0L,
                    lastModifiedMillis = 0L,
                    uriString = "",
                    isAppOutput = true
                )
            )
            assertTrue(missingResult is FileDeleteResult.Failure)
        } finally {
            outsideFile.delete()
            nestedDir.delete()
        }
    }
}
