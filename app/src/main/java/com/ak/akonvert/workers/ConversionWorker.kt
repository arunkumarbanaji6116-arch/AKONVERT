package com.ak.akonvert.workers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.ak.akonvert.AkonvertApplication
import com.ak.akonvert.R
import com.ak.akonvert.domain.model.ToolCategory
import com.ak.akonvert.engine.ConversionRequest
import com.ak.akonvert.engine.ConversionResult

/**
 * WorkManager worker skeleton for executing long-running local file conversions
 * in the background with foreground notification progress on API 26+.
 */
class ConversionWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val categoryId = inputData.getString(KEY_CATEGORY_ID) ?: return Result.failure()
        val toolId = inputData.getString(KEY_TOOL_ID) ?: return Result.failure()
        val sourceUri = inputData.getString(KEY_SOURCE_URI) ?: return Result.failure()
        val sourceName = inputData.getString(KEY_SOURCE_NAME) ?: "file"
        val sourceFormat = inputData.getString(KEY_SOURCE_FORMAT) ?: "FILE"
        val targetFormat = inputData.getString(KEY_TARGET_FORMAT) ?: return Result.failure()
        val category = ToolCategory.fromId(categoryId) ?: return Result.failure()

        setForeground(createForegroundInfo(sourceName))

        val registry = (applicationContext as AkonvertApplication).container.engineRegistry
        val outcome = registry.executeConversion(
            ConversionRequest(
                toolId = toolId,
                category = category,
                sourceUriString = sourceUri,
                sourceFileName = sourceName,
                sourceFormat = sourceFormat,
                targetFormat = targetFormat
            )
        ) {}

        return when (outcome) {
            is ConversionResult.Success -> Result.success(
                workDataOf(
                    KEY_OUTPUT_URI to outcome.outputUriString,
                    KEY_OUTPUT_NAME to outcome.outputFileName
                )
            )
            is ConversionResult.NotImplementedYet -> Result.failure(
                workDataOf(KEY_ERROR_MESSAGE to outcome.reason)
            )
            is ConversionResult.Failure -> Result.failure(
                workDataOf(KEY_ERROR_MESSAGE to outcome.errorMessage)
            )
        }
    }

    private fun createForegroundInfo(fileName: String): ForegroundInfo {
        ensureNotificationChannel()
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_akonvert)
            .setContentTitle(applicationContext.getString(R.string.app_name))
            .setContentText("Processing $fileName locally")
            .setOngoing(true)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val manager =
            applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.channel_conversion_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = applicationContext.getString(R.string.channel_conversion_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "akonvert_local_conversions"
        const val NOTIFICATION_ID = 4101
        const val KEY_CATEGORY_ID = "category_id"
        const val KEY_TOOL_ID = "tool_id"
        const val KEY_SOURCE_URI = "source_uri"
        const val KEY_SOURCE_NAME = "source_name"
        const val KEY_SOURCE_FORMAT = "source_format"
        const val KEY_TARGET_FORMAT = "target_format"
        const val KEY_OUTPUT_URI = "output_uri"
        const val KEY_OUTPUT_NAME = "output_name"
        const val KEY_ERROR_MESSAGE = "error_message"
    }
}
