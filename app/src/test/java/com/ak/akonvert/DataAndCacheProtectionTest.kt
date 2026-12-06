package com.ak.akonvert

import com.ak.akonvert.data.local.HistoryStorage
import com.ak.akonvert.data.repository.ConversionHistoryRepositoryImpl
import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.model.ConversionStatus
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.filemanager.CacheCleaner
import com.ak.akonvert.filemanager.CacheCleanupPolicy
import com.ak.akonvert.filemanager.CacheOwnershipCoordinator
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class DataAndCacheProtectionTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun cacheCleanupPreservesActiveSharedImportsAndCleansInactiveOnes() {
        val cacheRoot = tempFolder.newFolder("cache_shared")
        val sharedDir = File(cacheRoot, CacheCleaner.SHARED_IMPORTS_DIR).apply { mkdirs() }
        val activeShared = File(sharedDir, "active_photo.png").apply { writeBytes(ByteArray(1200)) }
        val inactiveShared = File(sharedDir, "stale_photo.png").apply { writeBytes(ByteArray(800)) }

        val ownership = CacheOwnershipCoordinator().apply {
            setActiveSharedImports(listOf(activeShared.absolutePath))
        }

        val result = CacheCleaner.clearManagedCaches(cacheRoot, ownership)

        assertTrue(result.isFullySuccessful)
        assertTrue(activeShared.exists())
        assertFalse(inactiveShared.exists())
        assertEquals(1, result.deletedCount)
        assertEquals(1, result.skippedProtectedCount)
        assertEquals(800L, result.bytesFreed)
        assertEquals(1200L, result.remainingBytes)
    }

    @Test
    fun cacheCleanupPreservesDownloadingAndPendingInstallApksAndCleansStaleLeftovers() {
        val cacheRoot = tempFolder.newFolder("cache_updates")
        val updatesDir = File(cacheRoot, CacheCleaner.UPDATES_DIR).apply { mkdirs() }
        val downloadingPart = File(updatesDir, "AKONVERT-update.apk.part").apply { writeBytes(ByteArray(2048)) }
        val readyApk = File(updatesDir, "AKONVERT-update.apk").apply { writeBytes(ByteArray(4096)) }

        val now = 10_000_000_000L

        // 1. Active download protects .part and existing apk
        val ownershipDownloading = CacheOwnershipCoordinator().apply {
            setUpdateDownloadActive(true)
            registerProtectedUpdateFile(downloadingPart)
        }
        val duringDownload = CacheCleaner.clearManagedCaches(cacheRoot, ownershipDownloading, nowMillis = now)
        assertTrue(downloadingPart.exists())
        assertTrue(readyApk.exists())
        assertEquals(0, duringDownload.deletedCount)

        // 2. Awaiting installation protects final APK, while unreferenced .part leftover is cleaned
        val ownershipPendingInstall = CacheOwnershipCoordinator().apply {
            setUpdateDownloadActive(false)
            registerProtectedUpdateFile(readyApk)
        }
        val duringPendingInstall = CacheCleaner.clearManagedCaches(cacheRoot, ownershipPendingInstall, nowMillis = now)
        assertFalse(downloadingPart.exists())
        assertTrue(readyApk.exists())
        assertEquals(1, duringPendingInstall.deletedCount)
        assertEquals(4096L, duringPendingInstall.remainingBytes)

        // 3. Once no longer pending and past inactive age threshold, stale APK is cleaned safely
        readyApk.setLastModified(now - 48L * 60L * 60L * 1000L)
        val ownershipIdle = CacheOwnershipCoordinator()
        val afterExpired = CacheCleaner.clearManagedCaches(
            cacheRoot = cacheRoot,
            ownership = ownershipIdle,
            nowMillis = now,
            policy = CacheCleanupPolicy(updateApkInactiveMaxAgeMillis = 24L * 60L * 60L * 1000L)
        )
        assertFalse(readyApk.exists())
        assertEquals(0L, afterExpired.remainingBytes)
    }

    @Test
    fun cacheCleanupPreservesActiveWorkTempAndUnrelatedCacheDirectories() {
        val cacheRoot = tempFolder.newFolder("cache_work")
        val workDir = File(cacheRoot, CacheCleaner.WORK_TMP_DIR).apply { mkdirs() }
        val activeWorkTmp = File(workDir, "vid_converting.mp4").apply { writeBytes(ByteArray(3000)) }
        val abandonedTmp = File(workDir, "old_crashed.tmp").apply { writeBytes(ByteArray(1500)) }

        // Unrelated framework / system cache dirs inside cacheRoot must never be deleted
        val unrelatedDir = File(cacheRoot, "code_cache").apply { mkdirs() }
        val unrelatedFile = File(unrelatedDir, "shader_cache.bin").apply { writeBytes(ByteArray(500)) }

        val ownership = CacheOwnershipCoordinator().apply {
            registerActiveWorkTemp(activeWorkTmp)
        }

        val result = CacheCleaner.clearManagedCaches(cacheRoot, ownership)

        assertTrue(result.isFullySuccessful)
        assertTrue(activeWorkTmp.exists())
        assertFalse(abandonedTmp.exists())
        assertTrue(unrelatedDir.exists())
        assertTrue(unrelatedFile.exists())
        assertEquals(1, result.deletedCount)
        assertEquals(1, result.skippedProtectedCount)
        assertEquals(3000L, result.remainingBytes)
    }

    @Test
    fun historyRepositoryDefersReadsAndRunsAllDbWorkOffCallerThread() = runBlocking {
        val callerThreadId = Thread.currentThread().id
        val dbThreadExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "TestDbIoThread")
        }
        val dbDispatcher = dbThreadExecutor.asCoroutineDispatcher()
        val observedThreadIds = mutableListOf<Long>()
        val backingRows = mutableListOf(
            ConversionRecord(
                id = 1L,
                sourceFileName = "existing.docx",
                targetFileName = "existing.pdf",
                sourceFormat = "DOCX",
                targetFormat = "PDF",
                category = ToolCategory.DOCUMENT,
                outputUri = "content://ak/1",
                outputSizeBytes = 2048L,
                timestampMillis = 1234L,
                status = ConversionStatus.COMPLETED
            )
        )

        val storage = object : HistoryStorage {
            override fun insert(record: ConversionRecord): Long {
                observedThreadIds += Thread.currentThread().id
                val newId = (backingRows.maxOfOrNull { it.id } ?: 0L) + 1L
                backingRows.add(0, record.copy(id = newId))
                return newId
            }

            override fun queryAll(limit: Int?): List<ConversionRecord> {
                observedThreadIds += Thread.currentThread().id
                return if (limit == null) backingRows.toList() else backingRows.take(limit)
            }

            override fun deleteById(id: Long) {
                observedThreadIds += Thread.currentThread().id
                backingRows.removeAll { it.id == id }
            }

            override fun deleteAll() {
                observedThreadIds += Thread.currentThread().id
                backingRows.clear()
            }
        }

        try {
            // Constructor with autoLoad = false performs zero synchronous DB calls
            val lazyRepo = ConversionHistoryRepositoryImpl(
                dbStorage = storage,
                ioDispatcher = dbDispatcher,
                autoLoad = false
            )
            assertTrue(observedThreadIds.isEmpty())

            lazyRepo.loadInitialHistory()
            val initial = lazyRepo.observeHistory().first()
            assertEquals(1, initial.size)
            assertEquals("existing.docx", initial.first().sourceFileName)

            val insertedId = lazyRepo.insertRecord(
                ConversionRecord(
                    sourceFileName = "photo.png",
                    targetFileName = "photo.webp",
                    sourceFormat = "PNG",
                    targetFormat = "WEBP",
                    category = ToolCategory.IMAGE,
                    outputUri = "content://ak/2",
                    outputSizeBytes = 1024L,
                    timestampMillis = 5678L,
                    status = ConversionStatus.COMPLETED
                )
            )
            assertTrue(insertedId > 1L)
            assertEquals(2, lazyRepo.observeHistory().first().size)

            lazyRepo.deleteRecord(1L)
            assertEquals(1, lazyRepo.observeHistory().first().size)

            assertTrue(observedThreadIds.isNotEmpty())
            assertTrue(observedThreadIds.none { it == callerThreadId })
        } finally {
            dbDispatcher.close()
            dbThreadExecutor.shutdownNow()
        }
    }

    @Test
    fun pendingUpdateApkProtectionSurvivesProcessRestartWithoutProtectingUnrelatedApks() {
        val cacheRoot = tempFolder.newFolder("cache_restart")
        val filesRoot = tempFolder.newFolder("files_restart")
        val markerFile = File(filesRoot, "pending_update_apk.marker")
        val updatesDir = File(cacheRoot, CacheCleaner.UPDATES_DIR).apply { mkdirs() }

        val pendingApk = File(updatesDir, "AKONVERT-update.apk").apply { writeBytes(ByteArray(4096)) }
        val orphanedPart = File(updatesDir, "AKONVERT-update.apk.part").apply { writeBytes(ByteArray(1024)) }
        val randomApk = File(updatesDir, "old_abandoned.apk").apply { writeBytes(ByteArray(2048)) }

        // Process #1 completes download -> durable marker written
        val process1Ownership = CacheOwnershipCoordinator(pendingUpdateMarkerFile = markerFile)
        process1Ownership.beginUpdateDownload(orphanedPart)
        process1Ownership.finishUpdateDownload(
            partFile = orphanedPart,
            completedApkFile = pendingApk,
            expectedVersionCode = 4L
        )
        assertTrue(markerFile.exists())

        // Simulate full app restart (brand new coordinator instance with empty memory maps)
        val process2Ownership = CacheOwnershipCoordinator(pendingUpdateMarkerFile = markerFile)
        process2Ownership.reconcilePendingUpdate(installedVersionCode = 3L) // Still awaiting v4 install

        val clearResult = CacheCleaner.clearManagedCaches(
            cacheRoot = cacheRoot,
            ownership = process2Ownership,
            policy = CacheCleanupPolicy(updateApkInactiveMaxAgeMillis = 0L)
        )

        // Pending APK MUST survive across process restart; incomplete .part & unrelated APK MUST be cleaned
        assertTrue(clearResult.isFullySuccessful)
        assertTrue(pendingApk.exists())
        assertFalse(orphanedPart.exists())
        assertFalse(randomApk.exists())
        assertEquals(2, clearResult.deletedCount)
        assertEquals(1, clearResult.skippedProtectedCount)

        // Once app restarts on installedVersionCode == 4, reconciliation releases protection cleanly
        val process3Ownership = CacheOwnershipCoordinator(pendingUpdateMarkerFile = markerFile)
        process3Ownership.reconcilePendingUpdate(installedVersionCode = 4L)
        assertFalse(markerFile.exists())

        val afterInstallClear = CacheCleaner.clearManagedCaches(
            cacheRoot = cacheRoot,
            ownership = process3Ownership,
            policy = CacheCleanupPolicy(updateApkInactiveMaxAgeMillis = 0L)
        )
        assertFalse(pendingApk.exists())
        assertEquals(1, afterInstallClear.deletedCount)
    }

    @Test
    fun concurrentCacheCleanupCannotDeleteFilesDuringWorkOrSharedLeaseAcquisition() {
        val cacheRoot = tempFolder.newFolder("cache_race")
        val filesRoot = tempFolder.newFolder("files_race")
        val workDir = File(cacheRoot, CacheCleaner.WORK_TMP_DIR).apply { mkdirs() }
        val sharedDir = File(cacheRoot, CacheCleaner.SHARED_IMPORTS_DIR).apply { mkdirs() }
        val ownership = CacheOwnershipCoordinator(File(filesRoot, "pending_update_apk.marker"))

        val pool = Executors.newFixedThreadPool(4)
        val cleanupSweeps = AtomicInteger(0)
        try {
            val workerA = pool.submit(Callable {
                repeat(80) { idx ->
                    val tmp = ownership.createAndProtectWorkTemp(workDir, "conv_a_", ".tmp")
                    tmp.writeText("payload_a_$idx")
                    Thread.yield()
                    assertTrue("Active work_tmp file was deleted prematurely at iter $idx", tmp.exists())
                    ownership.unregisterActiveWorkTemp(tmp)
                    tmp.delete()
                }
            })
            val workerB = pool.submit(Callable {
                repeat(60) { idx ->
                    ownership.withSharedStagingLease(sharedDir) { registerStaged ->
                        val shared = File(sharedDir, "shared_$idx.png")
                        shared.writeText("share_$idx")
                        Thread.yield()
                        assertTrue("Leased shared import deleted before registration at iter $idx", shared.exists())
                        registerStaged(listOf(shared.absolutePath))
                        Thread.yield()
                        assertTrue("Registered shared import deleted while active at iter $idx", shared.exists())
                    }
                    ownership.clearActiveSharedImports()
                }
            })
            val cleanerTask = pool.submit(Callable {
                repeat(150) {
                    CacheCleaner.clearManagedCaches(cacheRoot, ownership)
                    cleanupSweeps.incrementAndGet()
                    Thread.yield()
                }
            })

            workerA.get()
            workerB.get()
            cleanerTask.get()
            assertEquals(150, cleanupSweeps.get())
        } finally {
            pool.shutdownNow()
        }
    }
}
