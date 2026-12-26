package app.zhiwei.chatreview

import app.zhiwei.chatreview.core.storage.SqlCipherArchiveRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression test for v1.4.1 SQLCipher onConfigure regressions:
 * 1) SQLCipher's SQLiteDatabase.execSQL() throws SQLiteException ("Queries can be performed using
 *    SQLiteDatabase query or rawQuery methods only.") when executing a PRAGMA that returns a
 *    result row, such as `PRAGMA secure_delete = ON;`.
 * 2) Foreign key constraints must be enabled via setForeignKeyConstraintsEnabled(true) so
 *    ON DELETE CASCADE is preserved across connection lifecycle without WAL sidecar interference.
 */
class SqlCipherPragmaRegressionTest {

    @Test
    fun configurePragmasUsesRawQueryForSecureDeleteAndEnablesForeignKeys() {
        var foreignKeysEnabled = false
        val nonQuerySqls = mutableListOf<String>()
        val queryPragmaSqls = mutableListOf<String>()

        SqlCipherArchiveRepository.applyConfigurePragmas(
            enableForeignKeys = { foreignKeysEnabled = true },
            execNonQuery = { sql ->
                assertFalse(
                    "Row-returning PRAGMA must not be executed via execSQL: $sql",
                    sql.contains("secure_delete", ignoreCase = true),
                )
                nonQuerySqls += sql
            },
            execQueryPragma = { sql ->
                queryPragmaSqls += sql
            },
        )

        assertTrue("Foreign key constraints must be enabled via SQLiteDatabase API", foreignKeysEnabled)
        assertEquals(listOf("PRAGMA secure_delete = ON;"), queryPragmaSqls)
        assertEquals(listOf("PRAGMA temp_store = MEMORY;"), nonQuerySqls)
    }
}
