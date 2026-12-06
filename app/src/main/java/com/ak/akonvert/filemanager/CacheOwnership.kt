package com.ak.akonvert.filemanager

import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.write

enum class ManagedCacheCategory {
    WORK_TMP,
    SHARED_IMPORTS,
    UPDATES
}

/**
 * Coordinates cache file ownership across conversion workers, share staging, and APK updates,
 * backed by an explicit lock and durable pending-update marker file across process restarts.
 */
class CacheOwnershipCoordinator(
    private val pendingUpdateMarkerFile: File? = null
) {
    private val lock = ReentrantReadWriteLock()
    private val activeSharedPaths = hashSetOf<String>()
    private val activeWorkTempPaths = hashSetOf<String>()
    private val activeUpdateDownloadPaths = hashSetOf<String>()
    private val sharedStagingLeases = AtomicInteger(0)

    private var updateDownloadActive: Boolean = false
    private var markerLoaded: Boolean = false
    private var pendingUpdatePath: String? = null
    private var pendingUpdateVersionCode: Long = -1L

    val isUpdateDownloadActive: Boolean
        get() = lock.write { updateDownloadActive }

    /**
     * Atomically prunes stale inactive temp files, creates a new temp file inside [tempDir],
     * and marks it active before it becomes visible to cache cleanup.
     */
    fun createAndProtectWorkTemp(
        tempDir: File,
        prefix: String,
        suffix: String,
        nowMillis: Long = System.currentTimeMillis(),
        pruneMaxAgeMillis: Long = CacheCleaner.DEFAULT_WORK_TMP_AUTO_PRUNE_AGE_MS
    ): File = lock.write {
        if (!tempDir.exists()) tempDir.mkdirs()
        val cutoff = nowMillis - pruneMaxAgeMillis
        tempDir.listFiles()?.forEach { stale ->
            if (stale.isFile && !isActiveWorkTempLocked(stale) && stale.lastModified() < cutoff) {
                stale.delete()
            }
        }
        File.createTempFile(prefix, suffix, tempDir).also { created ->
            canonicalOrRaw(created)?.let { activeWorkTempPaths.add(it) }
        }
    }

    fun registerActiveWorkTemp(file: File) {
        lock.write {
            canonicalOrRaw(file)?.let { activeWorkTempPaths.add(it) }
        }
    }

    fun unregisterActiveWorkTemp(file: File) {
        lock.write {
            canonicalOrRaw(file)?.let { activeWorkTempPaths.remove(it) }
        }
    }

    fun isActiveWorkTemp(file: File): Boolean = lock.write { isActiveWorkTempLocked(file) }

    @PublishedApi
    internal fun beginSharedStagingLease(
        sharedDir: File,
        nowMillis: Long = System.currentTimeMillis(),
        autoPruneMaxAgeMillis: Long = CacheCleaner.DEFAULT_SHARED_IMPORT_AUTO_PRUNE_AGE_MS
    ) {
        lock.write {
            sharedStagingLeases.incrementAndGet()
            if (!sharedDir.exists()) sharedDir.mkdirs()
            val cutoff = nowMillis - autoPruneMaxAgeMillis
            sharedDir.listFiles()?.forEach { old ->
                if (old.isFile && !isProtectedSharedImportLocked(old) && old.lastModified() < cutoff) {
                    old.delete()
                }
            }
        }
    }

    @PublishedApi
    internal fun endSharedStagingLease() {
        lock.write {
            sharedStagingLeases.decrementAndGet().coerceAtLeast(0)
        }
    }

    /**
     * Acquires a staging lease before writing any shared import files so concurrent cache clearing
     * cannot delete files between disk creation and Share-to-Convert ViewModel registration.
     */
    inline fun <T> withSharedStagingLease(
        sharedDir: File,
        nowMillis: Long = System.currentTimeMillis(),
        autoPruneMaxAgeMillis: Long = CacheCleaner.DEFAULT_SHARED_IMPORT_AUTO_PRUNE_AGE_MS,
        block: (registerStaged: (Collection<String>) -> Unit) -> T
    ): T {
        beginSharedStagingLease(sharedDir, nowMillis, autoPruneMaxAgeMillis)
        try {
            return block { paths ->
                setActiveSharedImports(paths)
            }
        } finally {
            endSharedStagingLease()
        }
    }

    fun setActiveSharedImports(paths: Collection<String>) {
        lock.write {
            activeSharedPaths.clear()
            paths.forEach { raw ->
                canonicalOrRaw(File(raw))?.let { activeSharedPaths.add(it) }
            }
        }
    }

    fun clearActiveSharedImports() {
        lock.write {
            activeSharedPaths.clear()
        }
    }

    fun isProtectedSharedImport(file: File): Boolean = lock.write { isProtectedSharedImportLocked(file) }

    fun beginUpdateDownload(partFile: File) {
        lock.write {
            updateDownloadActive = true
            canonicalOrRaw(partFile)?.let { activeUpdateDownloadPaths.add(it) }
        }
    }

    fun finishUpdateDownload(
        partFile: File,
        completedApkFile: File?,
        expectedVersionCode: Long = -1L
    ) {
        lock.write {
            canonicalOrRaw(partFile)?.let { activeUpdateDownloadPaths.remove(it) }
            updateDownloadActive = false
            if (completedApkFile != null && completedApkFile.exists()) {
                val canonical = canonicalOrRaw(completedApkFile)
                pendingUpdatePath = canonical
                pendingUpdateVersionCode = expectedVersionCode
                persistPendingUpdateMarkerLocked(canonical, expectedVersionCode)
            }
        }
    }

    fun markPendingUpdateApk(apkFile: File, expectedVersionCode: Long = -1L) {
        lock.write {
            val canonical = canonicalOrRaw(apkFile) ?: return@write
            pendingUpdatePath = canonical
            pendingUpdateVersionCode = expectedVersionCode
            persistPendingUpdateMarkerLocked(canonical, expectedVersionCode)
        }
    }

    /**
     * Reconciles durable pending-update protection after restart or update completion:
     * clears protection once [installedVersionCode] matches or exceeds the staged update,
     * or if the referenced APK file no longer exists.
     */
    fun reconcilePendingUpdate(installedVersionCode: Long) {
        lock.write {
            ensureMarkerLoadedLocked()
            val path = pendingUpdatePath ?: return@write
            val file = File(path)
            val alreadyInstalled = pendingUpdateVersionCode > 0L && installedVersionCode >= pendingUpdateVersionCode
            if (!file.exists() || alreadyInstalled) {
                clearPendingUpdateLocked()
            }
        }
    }

    fun clearPendingUpdate() {
        lock.write {
            clearPendingUpdateLocked()
        }
    }

    fun registerProtectedUpdateFile(file: File) {
        lock.write {
            if (file.name.endsWith(".part", ignoreCase = true)) {
                canonicalOrRaw(file)?.let { activeUpdateDownloadPaths.add(it) }
            } else {
                val canonical = canonicalOrRaw(file)
                pendingUpdatePath = canonical
                persistPendingUpdateMarkerLocked(canonical, pendingUpdateVersionCode)
            }
        }
    }

    fun unregisterProtectedUpdateFile(file: File) {
        lock.write {
            val path = canonicalOrRaw(file) ?: return@write
            activeUpdateDownloadPaths.remove(path)
            if (pendingUpdatePath == path) {
                clearPendingUpdateLocked()
            }
        }
    }

    fun clearProtectedUpdateFiles() {
        lock.write {
            activeUpdateDownloadPaths.clear()
            clearPendingUpdateLocked()
        }
    }

    fun setUpdateDownloadActive(active: Boolean) {
        lock.write {
            updateDownloadActive = active
        }
    }

    fun isProtectedUpdateFile(file: File): Boolean = lock.write { isProtectedUpdateFileLocked(file) }

    /**
     * Evaluates ownership protection and deletes [file] inside a single exclusive lock so cleanup
     * cannot race with active operations creating or promoting files.
     */
    internal fun tryDeleteIfUnprotected(
        category: ManagedCacheCategory,
        file: File,
        nowMillis: Long,
        policy: CacheCleanupPolicy
    ): CacheEntryOutcome = lock.write {
        if (!file.exists() || !file.isFile) return@write CacheEntryOutcome.SKIPPED_NOT_FILE

        val isProtected = when (category) {
            ManagedCacheCategory.WORK_TMP -> isActiveWorkTempLocked(file)
            ManagedCacheCategory.SHARED_IMPORTS ->
                sharedStagingLeases.get() > 0 || isProtectedSharedImportLocked(file)
            ManagedCacheCategory.UPDATES -> isProtectedUpdateFileLocked(file)
        }
        if (isProtected) {
            return@write CacheEntryOutcome.SKIPPED_PROTECTED
        }

        val maxAge = when (category) {
            ManagedCacheCategory.WORK_TMP -> policy.workTempInactiveMaxAgeMillis
            ManagedCacheCategory.SHARED_IMPORTS -> policy.sharedImportInactiveMaxAgeMillis
            ManagedCacheCategory.UPDATES -> {
                if (file.name.endsWith(".part", ignoreCase = true)) 0L else policy.updateApkInactiveMaxAgeMillis
            }
        }
        val age = (nowMillis - file.lastModified()).coerceAtLeast(0L)
        if (maxAge > 0L && age < maxAge) {
            return@write CacheEntryOutcome.SKIPPED_RECENT
        }

        val size = file.length()
        val deleted = runCatching { file.delete() }.getOrDefault(false)
        if (deleted && !file.exists()) {
            CacheEntryOutcome.Deleted(size)
        } else {
            CacheEntryOutcome.FAILED
        }
    }

    private fun isActiveWorkTempLocked(file: File): Boolean {
        val path = canonicalOrRaw(file) ?: return false
        return path in activeWorkTempPaths
    }

    private fun isProtectedSharedImportLocked(file: File): Boolean {
        val path = canonicalOrRaw(file) ?: return false
        return path in activeSharedPaths
    }

    private fun isProtectedUpdateFileLocked(file: File): Boolean {
        ensureMarkerLoadedLocked()
        val path = canonicalOrRaw(file) ?: return false
        if (updateDownloadActive && file.name.endsWith(".part", ignoreCase = true)) {
            return true
        }
        if (path in activeUpdateDownloadPaths) {
            return true
        }
        return pendingUpdatePath != null && pendingUpdatePath == path
    }

    private fun clearPendingUpdateLocked() {
        markerLoaded = true
        pendingUpdatePath = null
        pendingUpdateVersionCode = -1L
        pendingUpdateMarkerFile?.let { marker ->
            runCatching { if (marker.exists()) marker.delete() }
        }
    }

    private fun ensureMarkerLoadedLocked() {
        if (markerLoaded) return
        markerLoaded = true
        val marker = pendingUpdateMarkerFile ?: return
        if (!marker.exists() || !marker.isFile) return
        runCatching {
            val props = Properties()
            marker.bufferedReader(Charsets.UTF_8).use { props.load(it) }
            val path = props.getProperty(KEY_APK_PATH)?.trim()
            val verCode = props.getProperty(KEY_VERSION_CODE)?.toLongOrNull() ?: -1L
            if (!path.isNullOrBlank() && File(path).exists()) {
                pendingUpdatePath = canonicalOrRaw(File(path))
                pendingUpdateVersionCode = verCode
            } else {
                marker.delete()
            }
        }
    }

    private fun persistPendingUpdateMarkerLocked(apkPath: String?, expectedVersionCode: Long) {
        markerLoaded = true
        val marker = pendingUpdateMarkerFile ?: return
        if (apkPath.isNullOrBlank()) {
            runCatching { if (marker.exists()) marker.delete() }
            return
        }
        runCatching {
            marker.parentFile?.let { if (!it.exists()) it.mkdirs() }
            val tempMarker = File(marker.parentFile, "${marker.name}.tmp")
            val props = Properties().apply {
                setProperty(KEY_APK_PATH, apkPath)
                setProperty(KEY_VERSION_CODE, expectedVersionCode.toString())
                setProperty(KEY_UPDATED_AT_MILLIS, System.currentTimeMillis().toString())
            }
            FileOutputStream(tempMarker).use { out ->
                props.store(out, "AKONVERT pending update protection marker")
            }
            if (!tempMarker.renameTo(marker)) {
                tempMarker.copyTo(marker, overwrite = true)
                tempMarker.delete()
            }
        }
    }

    private fun canonicalOrRaw(file: File): String? =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    companion object {
        private const val KEY_APK_PATH = "apkPath"
        private const val KEY_VERSION_CODE = "versionCode"
        private const val KEY_UPDATED_AT_MILLIS = "updatedAtMillis"
    }
}

internal sealed interface CacheEntryOutcome {
    data object SKIPPED_NOT_FILE : CacheEntryOutcome
    data object SKIPPED_PROTECTED : CacheEntryOutcome
    data object SKIPPED_RECENT : CacheEntryOutcome
    data object FAILED : CacheEntryOutcome
    data class Deleted(val bytesFreed: Long) : CacheEntryOutcome
}

data class CacheCleanupPolicy(
    val workTempInactiveMaxAgeMillis: Long = 0L,
    val sharedImportInactiveMaxAgeMillis: Long = 0L,
    val updateApkInactiveMaxAgeMillis: Long = 24L * 60L * 60L * 1000L
)

data class CacheClearResult(
    val deletedCount: Int,
    val failedCount: Int,
    val skippedProtectedCount: Int,
    val bytesFreed: Long,
    val remainingBytes: Long
) {
    val isFullySuccessful: Boolean get() = failedCount == 0
}

/**
 * Pure-Kotlin cache cleanup engine enforcing directory scoping, synchronized ownership leases,
 * persistent pending-update protection, and accurate failure reporting.
 */
object CacheCleaner {

    const val WORK_TMP_DIR = "work_tmp"
    const val SHARED_IMPORTS_DIR = "shared_imports"
    const val UPDATES_DIR = "updates"
    const val DEFAULT_WORK_TMP_AUTO_PRUNE_AGE_MS = 12L * 60L * 60L * 1000L
    const val DEFAULT_SHARED_IMPORT_AUTO_PRUNE_AGE_MS = 12L * 60L * 60L * 1000L

    fun calculateManagedCacheBytes(cacheRoot: File): Long {
        if (!cacheRoot.exists()) return 0L
        return listOf(WORK_TMP_DIR, SHARED_IMPORTS_DIR, UPDATES_DIR).sumOf { sub ->
            directorySize(File(cacheRoot, sub))
        }
    }

    fun clearManagedCaches(
        cacheRoot: File,
        ownership: CacheOwnershipCoordinator,
        nowMillis: Long = System.currentTimeMillis(),
        policy: CacheCleanupPolicy = CacheCleanupPolicy()
    ): CacheClearResult {
        var deletedCount = 0
        var failedCount = 0
        var skippedProtectedCount = 0
        var bytesFreed = 0L

        val targets = listOf(
            ManagedCacheCategory.WORK_TMP to File(cacheRoot, WORK_TMP_DIR),
            ManagedCacheCategory.SHARED_IMPORTS to File(cacheRoot, SHARED_IMPORTS_DIR),
            ManagedCacheCategory.UPDATES to File(cacheRoot, UPDATES_DIR)
        )

        targets.forEach { (category, dir) ->
            if (!dir.exists() || !dir.isDirectory) return@forEach
            dir.listFiles()?.forEach { child ->
                when (val outcome = ownership.tryDeleteIfUnprotected(category, child, nowMillis, policy)) {
                    is CacheEntryOutcome.Deleted -> {
                        deletedCount++
                        bytesFreed += outcome.bytesFreed
                    }
                    CacheEntryOutcome.SKIPPED_PROTECTED -> skippedProtectedCount++
                    CacheEntryOutcome.FAILED -> failedCount++
                    CacheEntryOutcome.SKIPPED_NOT_FILE,
                    CacheEntryOutcome.SKIPPED_RECENT -> Unit
                }
            }
        }

        val remaining = calculateManagedCacheBytes(cacheRoot)
        return CacheClearResult(
            deletedCount = deletedCount,
            failedCount = failedCount,
            skippedProtectedCount = skippedProtectedCount,
            bytesFreed = bytesFreed,
            remainingBytes = remaining
        )
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown()
            .filter { it.isFile }
            .sumOf { it.length() }
    }
}
