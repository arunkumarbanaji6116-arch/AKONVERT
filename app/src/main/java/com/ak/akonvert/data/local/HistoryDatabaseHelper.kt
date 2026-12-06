package com.ak.akonvert.data.local

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.ak.akonvert.domain.model.ConversionRecord
import com.ak.akonvert.domain.model.ConversionStatus
import com.ak.akonvert.domain.model.ToolCategory

/**
 * Persistence contract implemented by [HistoryDatabaseHelper] so repository operations
 * can be verified cleanly on both JVM and Android SQLite.
 */
interface HistoryStorage {
    fun insert(record: ConversionRecord): Long
    fun queryAll(limit: Int? = null): List<ConversionRecord>
    fun deleteById(id: Long)
    fun deleteAll()
}

/**
 * Local SQLite persistence for conversion history with explicit non-destructive schema migrations.
 */
class HistoryDatabaseHelper(
    context: Context,
    databaseName: String = DATABASE_NAME
) : SQLiteOpenHelper(context, databaseName, null, DATABASE_VERSION), HistoryStorage {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_HISTORY (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_SOURCE_NAME TEXT NOT NULL,
                $COL_TARGET_NAME TEXT NOT NULL,
                $COL_SOURCE_FORMAT TEXT NOT NULL,
                $COL_TARGET_FORMAT TEXT NOT NULL,
                $COL_CATEGORY_ID TEXT NOT NULL,
                $COL_OUTPUT_URI TEXT,
                $COL_OUTPUT_SIZE INTEGER NOT NULL,
                $COL_TIMESTAMP INTEGER NOT NULL,
                $COL_STATUS TEXT NOT NULL,
                $COL_TOOL_ID TEXT NOT NULL DEFAULT '',
                $COL_DETAIL_NOTE TEXT
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS $IDX_HISTORY_TIMESTAMP ON $TABLE_HISTORY($COL_TIMESTAMP DESC)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        for (version in oldVersion until newVersion) {
            when (version) {
                1 -> migrateV1ToV2(db)
                else -> throw IllegalStateException(
                    "Unsupported conversion history database upgrade step: $version -> ${version + 1}"
                )
            }
        }
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        throw IllegalStateException(
            "Refusing destructive downgrade of conversion history database ($oldVersion -> $newVersion)."
        )
    }

    override fun insert(record: ConversionRecord): Long {
        val values = ContentValues().apply {
            put(COL_SOURCE_NAME, record.sourceFileName)
            put(COL_TARGET_NAME, record.targetFileName)
            put(COL_SOURCE_FORMAT, record.sourceFormat)
            put(COL_TARGET_FORMAT, record.targetFormat)
            put(COL_CATEGORY_ID, record.category.id)
            put(COL_OUTPUT_URI, record.outputUri)
            put(COL_OUTPUT_SIZE, record.outputSizeBytes)
            put(COL_TIMESTAMP, record.timestampMillis)
            put(COL_STATUS, record.status.name)
        }
        return writableDatabase.insert(TABLE_HISTORY, null, values)
    }

    override fun queryAll(limit: Int?): List<ConversionRecord> {
        val records = mutableListOf<ConversionRecord>()
        val limitClause = limit?.toString()
        readableDatabase.query(
            TABLE_HISTORY,
            null,
            null,
            null,
            null,
            null,
            "$COL_TIMESTAMP DESC",
            limitClause
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val categoryId = cursor.getString(cursor.getColumnIndexOrThrow(COL_CATEGORY_ID))
                val statusName = cursor.getString(cursor.getColumnIndexOrThrow(COL_STATUS))
                records += ConversionRecord(
                    id = cursor.getLong(cursor.getColumnIndexOrThrow(COL_ID)),
                    sourceFileName = cursor.getString(cursor.getColumnIndexOrThrow(COL_SOURCE_NAME)),
                    targetFileName = cursor.getString(cursor.getColumnIndexOrThrow(COL_TARGET_NAME)),
                    sourceFormat = cursor.getString(cursor.getColumnIndexOrThrow(COL_SOURCE_FORMAT)),
                    targetFormat = cursor.getString(cursor.getColumnIndexOrThrow(COL_TARGET_FORMAT)),
                    category = ToolCategory.fromId(categoryId) ?: ToolCategory.DOCUMENT,
                    outputUri = cursor.getString(cursor.getColumnIndexOrThrow(COL_OUTPUT_URI)),
                    outputSizeBytes = cursor.getLong(cursor.getColumnIndexOrThrow(COL_OUTPUT_SIZE)),
                    timestampMillis = cursor.getLong(cursor.getColumnIndexOrThrow(COL_TIMESTAMP)),
                    status = ConversionStatus.entries.firstOrNull { it.name == statusName }
                        ?: ConversionStatus.COMPLETED
                )
            }
        }
        return records
    }

    override fun deleteById(id: Long) {
        writableDatabase.delete(TABLE_HISTORY, "$COL_ID = ?", arrayOf(id.toString()))
    }

    override fun deleteAll() {
        writableDatabase.delete(TABLE_HISTORY, null, null)
    }

    companion object {
        const val DATABASE_NAME = "akonvert_history.db"
        const val DATABASE_VERSION = 2
        const val TABLE_HISTORY = "conversion_history"
        const val COL_ID = "id"
        const val COL_SOURCE_NAME = "source_file_name"
        const val COL_TARGET_NAME = "target_file_name"
        const val COL_SOURCE_FORMAT = "source_format"
        const val COL_TARGET_FORMAT = "target_format"
        const val COL_CATEGORY_ID = "category_id"
        const val COL_OUTPUT_URI = "output_uri"
        const val COL_OUTPUT_SIZE = "output_size_bytes"
        const val COL_TIMESTAMP = "timestamp_millis"
        const val COL_STATUS = "status"
        const val COL_TOOL_ID = "tool_id"
        const val COL_DETAIL_NOTE = "detail_note"
        private const val IDX_HISTORY_TIMESTAMP = "idx_history_timestamp"

        /**
         * Explicit non-destructive migration from v1 to v2: preserves every existing row and column,
         * adding optional additive metadata columns and a timestamp index only if missing.
         */
        internal fun migrateV1ToV2(db: SQLiteDatabase) {
            val existingColumns = readExistingColumns(db, TABLE_HISTORY)
            if (existingColumns.isEmpty()) {
                throw IllegalStateException("Expected table '$TABLE_HISTORY' not found during v1->v2 migration.")
            }
            if (COL_TOOL_ID !in existingColumns) {
                db.execSQL("ALTER TABLE $TABLE_HISTORY ADD COLUMN $COL_TOOL_ID TEXT NOT NULL DEFAULT ''")
            }
            if (COL_DETAIL_NOTE !in existingColumns) {
                db.execSQL("ALTER TABLE $TABLE_HISTORY ADD COLUMN $COL_DETAIL_NOTE TEXT")
            }
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS $IDX_HISTORY_TIMESTAMP ON $TABLE_HISTORY($COL_TIMESTAMP DESC)"
            )
        }

        private fun readExistingColumns(db: SQLiteDatabase, tableName: String): Set<String> {
            val cols = mutableSetOf<String>()
            db.rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.let { cols += it }
                    }
                }
            }
            return cols
        }
    }
}
