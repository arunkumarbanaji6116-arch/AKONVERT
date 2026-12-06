package com.ak.akonvert.filemanager

import com.ak.akonvert.utils.FormatUtils

sealed interface StorageCheckResult {
    data object Sufficient : StorageCheckResult
    data class Insufficient(
        val requiredBytes: Long,
        val availableBytes: Long,
        val message: String
    ) : StorageCheckResult
}

/**
 * Pure-Kotlin storage space estimation and preflight validation helpers.
 */
object StoragePreflight {
    const val SAFETY_BUFFER_BYTES: Long = 10L * 1024L * 1024L
    const val DEFAULT_UNKNOWN_INPUT_ESTIMATE_BYTES: Long = 25L * 1024L * 1024L
    const val MIN_CONVERSION_ESTIMATE_BYTES: Long = 2L * 1024L * 1024L

    fun estimateRequiredBytes(
        knownInputBytes: Long,
        multiplier: Double = 1.5,
        minimumBytes: Long = MIN_CONVERSION_ESTIMATE_BYTES
    ): Long {
        val safeMultiplier = multiplier.coerceAtLeast(0.5)
        val outputEstimate = if (knownInputBytes <= 0L) {
            DEFAULT_UNKNOWN_INPUT_ESTIMATE_BYTES
        } else {
            (knownInputBytes.toDouble() * safeMultiplier).toLong().coerceAtLeast(minimumBytes)
        }
        return outputEstimate + SAFETY_BUFFER_BYTES
    }

    fun checkAvailableSpace(
        availableBytes: Long,
        requiredBytes: Long,
        operationLabel: String
    ): StorageCheckResult {
        if (availableBytes < 0L) {
            return StorageCheckResult.Insufficient(
                requiredBytes = requiredBytes,
                availableBytes = 0L,
                message = "Unable to verify free storage space for $operationLabel."
            )
        }
        if (availableBytes >= requiredBytes) {
            return StorageCheckResult.Sufficient
        }
        return StorageCheckResult.Insufficient(
            requiredBytes = requiredBytes,
            availableBytes = availableBytes,
            message = "Insufficient storage for $operationLabel (needs ~${FormatUtils.formatBytes(requiredBytes)}, available ${FormatUtils.formatBytes(availableBytes)})."
        )
    }
}
