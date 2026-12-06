package com.ak.akonvert

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ak.akonvert.data.local.HistoryDatabaseHelper
import com.ak.akonvert.data.repository.ConversionHistoryRepositoryImpl
import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.model.ConversionStatus
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.filemanager.CacheCleaner
import com.ak.akonvert.filemanager.LocalFileManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class HistoryDatabaseMigrationTest {

    @Test
    fun upgradeFromRealV1SchemaToV2PreservesAllHistoryRecordsAndMetadata() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "test_migration_v1_to_v2.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        try {
            // Seed exact v1 database schema & records prior to opening with v2 HistoryDatabaseHelper
            val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            rawDb.execSQL(
                """
                CREATE TABLE conversion_history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    source_file_name TEXT NOT NULL,
                    target_file_name TEXT NOT NULL,
                    source_format TEXT NOT NULL,
                    target_format TEXT NOT NULL,
                    category_id TEXT NOT NULL,
                    output_uri TEXT,
                    output_size_bytes INTEGER NOT NULL,
                    timestamp_millis INTEGER NOT NULL,
                    status TEXT NOT NULL
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO conversion_history (
                    source_file_name, target_file_name, source_format, target_format,
                    category_id, output_uri, output_size_bytes, timestamp_millis, status
                ) VALUES
                ('vacation.png', 'vacation.webp', 'PNG', 'WEBP', 'image', 'content://com.ak.akonvert.fileprovider/akonvert_outputs/vacation.webp', 45120, 1700000001000, 'COMPLETED'),
                ('broken.doc', 'broken.pdf', 'DOC', 'PDF', 'document', NULL, 0, 1700000002000, 'FAILED'),
                ('clip.mp4', 'clip.webm', 'MP4', 'WEBM', 'video', NULL, 0, 1700000003000, 'CANCELLED')
                """.trimIndent()
            )
            rawDb.version = 1
            rawDb.close()

            val helper = HistoryDatabaseHelper(context, databaseName = dbName)
            try {
                val upgradedDb = helper.readableDatabase
                assertEquals(HistoryDatabaseHelper.DATABASE_VERSION, upgradedDb.version)

                val records = helper.queryAll()
                assertEquals(3, records.size)

                // Ordered descending by timestamp_millis
                assertEquals("clip.mp4", records[0].sourceFileName)
                assertEquals(ConversionStatus.CANCELLED, records[0].status)
                assertEquals(ToolCategory.VIDEO, records[0].category)

                assertEquals("broken.doc", records[1].sourceFileName)
                assertEquals(ConversionStatus.FAILED, records[1].status)
                assertNull(records[1].outputUri)

                assertEquals("vacation.png", records[2].sourceFileName)
                assertEquals("vacation.webp", records[2].targetFileName)
                assertEquals("PNG", records[2].sourceFormat)
                assertEquals("WEBP", records[2].targetFormat)
                assertEquals(ToolCategory.IMAGE, records[2].category)
                assertEquals(
                    "content://com.ak.akonvert.fileprovider/akonvert_outputs/vacation.webp",
                    records[2].outputUri
                )
                assertEquals(45120L, records[2].outputSizeBytes)
                assertEquals(1700000001000L, records[2].timestampMillis)
                assertEquals(ConversionStatus.COMPLETED, records[2].status)

                // Post-migration inserts continue functioning seamlessly
                val insertedId = helper.insert(
                    ConversionRecord(
                        sourceFileName = "post.docx",
                        targetFileName = "post.pdf",
                        sourceFormat = "DOCX",
                        targetFormat = "PDF",
                        category = ToolCategory.DOCUMENT,
                        outputUri = "content://com.ak.akonvert.fileprovider/akonvert_outputs/post.pdf",
                        outputSizeBytes = 10240L,
                        timestampMillis = 1700000004000L,
                        status = ConversionStatus.COMPLETED
                    )
                )
                assertTrue(insertedId > 0L)
                assertEquals(4, helper.queryAll().size)
            } finally {
                helper.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrationIsIdempotentIfColumnsExistAndInvalidUpgradePreservesExistingData() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "test_migration_idempotent.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        try {
            val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            rawDb.execSQL(
                """
                CREATE TABLE conversion_history (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    source_file_name TEXT NOT NULL,
                    target_file_name TEXT NOT NULL,
                    source_format TEXT NOT NULL,
                    target_format TEXT NOT NULL,
                    category_id TEXT NOT NULL,
                    output_uri TEXT,
                    output_size_bytes INTEGER NOT NULL,
                    timestamp_millis INTEGER NOT NULL,
                    status TEXT NOT NULL,
                    tool_id TEXT NOT NULL DEFAULT '',
                    detail_note TEXT
                )
                """.trimIndent()
            )
            rawDb.execSQL(
                """
                INSERT INTO conversion_history (
                    source_file_name, target_file_name, source_format, target_format,
                    category_id, output_uri, output_size_bytes, timestamp_millis, status
                ) VALUES ('keep_me.png', 'keep_me.jpg', 'PNG', 'JPG', 'image', 'content://test/keep', 1000, 1700000005000, 'COMPLETED')
                """.trimIndent()
            )
            rawDb.version = 1
            rawDb.close()

            val helper = HistoryDatabaseHelper(context, databaseName = dbName)
            try {
                val upgraded = helper.writableDatabase
                assertEquals(HistoryDatabaseHelper.DATABASE_VERSION, upgraded.version)
                val rows = helper.queryAll()
                assertEquals(1, rows.size)
                assertEquals("keep_me.png", rows.first().sourceFileName)

                // Invalid downgrade must fail loudly without dropping table or wiping rows
                var threwDowngrade = false
                try {
                    helper.onDowngrade(upgraded, 2, 1)
                } catch (_: IllegalStateException) {
                    threwDowngrade = true
                }
                assertTrue(threwDowngrade)
                assertEquals(1, helper.queryAll().size)
            } finally {
                helper.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun repositoryLoadsOnBackgroundDispatcherAndCacheCleanerProtectsActiveFiles() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "test_repo_async.db"
        val helper = HistoryDatabaseHelper(context, databaseName = dbName)
        val fileManager = LocalFileManager(context)

        val activeTemp = fileManager.createTempOutputFile("active_", ".tmp").apply { writeText("busy") }
        val sharedDir = File(context.cacheDir, CacheCleaner.SHARED_IMPORTS_DIR).apply { mkdirs() }
        val activeShare = File(sharedDir, "active_share.png").apply { writeText("share") }
        val inactiveShare = File(sharedDir, "inactive_share.png").apply { writeText("stale") }
        fileManager.setActiveSharedImports(listOf(activeShare.absolutePath))

        try {
            val repo = ConversionHistoryRepositoryImpl(helper)
            repo.loadInitialHistory()
            repo.insertRecord(
                ConversionRecord(
                    sourceFileName = "a.png",
                    targetFileName = "a.jpg",
                    sourceFormat = "PNG",
                    targetFormat = "JPG",
                    category = ToolCategory.IMAGE,
                    outputUri = "content://test/a.jpg",
                    outputSizeBytes = 512L,
                    timestampMillis = 1000L,
                    status = ConversionStatus.COMPLETED
                )
            )
            assertEquals(1, repo.observeHistory().first().size)

            val clearResult = fileManager.clearAppCacheSafe()
            assertTrue(activeTemp.exists())
            assertTrue(activeShare.exists())
            assertFalse(inactiveShare.exists())
            assertTrue(clearResult.skippedProtectedCount >= 2)
        } finally {
            fileManager.cleanupTempFile(activeTemp)
            fileManager.clearActiveSharedImports()
            activeShare.delete()
            inactiveShare.delete()
            helper.close()
            context.deleteDatabase(dbName)
        }
    }
}
