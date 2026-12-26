package com.muthukumar.augur.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import javax.inject.Inject

/**
 * Spec (Settings → Data): "Export database (decrypted copy, via the share sheet)". Writes a plain
 * SQLite copy of `augur.db` with SQLCipher's `sqlcipher_export`, for the replay CLI and for you.
 * The copy lives in the app's cache, and the next export replaces it.
 *
 * `ATTACH` runs on a private snapshot, never on Room's live database: SQLCipher's `executeSql`
 * disables WAL on `ATTACH` and replaces the pool's primary connection, which drops Room's temp
 * `room_table_modification_log` table without re-running `onOpen`.
 */
class DatabaseExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: AugurDatabase,
) {
    suspend fun export(): File = withContext(Dispatchers.IO) {
        val out = File(context.cacheDir, "export/augur.db")
        out.parentFile!!.mkdirs()
        out.delete()
        val sql = db.openHelper.writableDatabase
        val path = out.absolutePath.replace("'", "''")
        if (sql !is SQLiteDatabase) {
            // Debug builds can open a plain sim.db; VACUUM INTO copies it without ATTACH.
            sql.execSQL("VACUUM INTO '$path'")
            return@withContext out
        }
        val name = db.openHelper.databaseName ?: error("Cannot export an in-memory database")
        val key = EncryptedDatabase.currentKey(context, DatabaseKey(context).passphrase(), name)
        // Keep the encrypted snapshot outside export/ so FileProvider can never serve it.
        val snap = File(context.cacheDir, "export-snapshot.db")
        SQLiteDatabase.deleteDatabase(snap)
        try {
            val version: Int
            sql.beginTransactionNonExclusive()
            try {
                version = sql.version
                val src = context.getDatabasePath(name)
                src.copyTo(snap, overwrite = true)
                File("${src.path}-wal").takeIf { it.exists() && it.length() > 0L }
                    ?.copyTo(File("${snap.path}-wal"), overwrite = true)
            } finally {
                sql.endTransaction()
            }
            SQLiteDatabase.openDatabase(snap.path, key, null, SQLiteDatabase.CREATE_IF_NECESSARY, null, null).use { copy ->
                copy.execSQL("ATTACH DATABASE '$path' AS plaintext KEY ''")
                try {
                    copy.rawQuery("SELECT sqlcipher_export('plaintext')", null).use { it.moveToFirst() }
                    copy.execSQL("PRAGMA plaintext.user_version = $version")
                } finally {
                    copy.execSQL("DETACH DATABASE plaintext")
                }
            }
        } finally {
            SQLiteDatabase.deleteDatabase(snap)
        }
        out
    }
}
