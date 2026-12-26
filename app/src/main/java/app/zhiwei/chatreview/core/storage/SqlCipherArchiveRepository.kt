package app.zhiwei.chatreview.core.storage

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.PatternId
import app.zhiwei.chatreview.core.model.RelationTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Whole-database AES-256 encrypted archive repository backed by SQLCipher + Android Keystore.
 *
 * Privacy invariants:
 * - Lazy DB creation: database file is NEVER created until the user explicitly archives a record
 *   or creates a contact. Unarchived sessions leave 0 rows & 0 DB files on disk.
 * - Zero screenshot columns in schema: never stores original chat images.
 * - `PRAGMA foreign_keys = ON` + `VACUUM` on destructive deletes so deleted plaintext pages are scrubbed.
 */
class SqlCipherArchiveRepository(
    context: Context,
    private val keyManager: KeystoreKeyManager = KeystoreKeyManager(context),
) : ArchiveRepository {

    companion object {
        const val DB_NAME = "zhiwei_archive_v1.db"
        private const val DB_VERSION = 2

        private const val TABLE_CONTACTS = "contacts"
        private const val TABLE_RECORDS = "analysis_records"

        @Volatile
        private var nativeLoaded = false

        private fun ensureNativeLoaded() {
            if (!nativeLoaded) {
                synchronized(this) {
                    if (!nativeLoaded) {
                        System.loadLibrary("sqlcipher")
                        nativeLoaded = true
                    }
                }
            }
        }

        internal fun applyConfigurePragmas(
            enableForeignKeys: () -> Unit,
            execNonQuery: (String) -> Unit,
            execQueryPragma: (String) -> Unit,
        ) {
            // Persist foreign_keys = ON in SQLiteDatabaseConfiguration so every connection
            // honors ON DELETE CASCADE reliably.
            enableForeignKeys()
            // PRAGMA secure_delete = ON returns a result row ("1") in SQLite/SQLCipher;
            // SQLiteDatabase.execSQL() rejects row-returning statements with SQLiteException.
            execQueryPragma("PRAGMA secure_delete = ON;")
            runCatching { execNonQuery("PRAGMA temp_store = MEMORY;") }
        }
    }

    private val appContext = context.applicationContext
    private var helper: VaultOpenHelper? = null

    private val _contacts = MutableStateFlow<List<ContactSummary>>(emptyList())
    override val contacts: StateFlow<List<ContactSummary>> = _contacts.asStateFlow()

    private val _allRecords = MutableStateFlow<List<AnalysisRecord>>(emptyList())
    override val allRecords: StateFlow<List<AnalysisRecord>> = _allRecords.asStateFlow()

    override fun hasDatabaseOnDisk(): Boolean = dbFile().exists()

    fun dbFile(): File = appContext.getDatabasePath(DB_NAME)

    @Synchronized
    private fun openWritableDb(): SQLiteDatabase {
        ensureNativeLoaded()
        val current = helper
        if (current != null) return current.writableDatabase
        val passphrase = keyManager.getOrCreateDatabasePassphrase()
        return try {
            val created = VaultOpenHelper(appContext, passphrase)
            val db = try {
                created.writableDatabase
            } catch (t: Throwable) {
                runCatching { created.close() }
                throw t
            }
            helper = created
            db
        } finally {
            Arrays.fill(passphrase, 0.toByte())
        }
    }

    @Synchronized
    private fun closeHelper() {
        runCatching { helper?.close() }
        helper = null
    }

    override suspend fun refresh() = withContext(Dispatchers.IO) {
        if (!hasDatabaseOnDisk()) {
            _contacts.value = emptyList()
            _allRecords.value = emptyList()
            return@withContext
        }
        val db = openWritableDb()
        reloadLocked(db)
    }

    override suspend fun createContact(
        displayName: String,
        relationTag: RelationTag,
        avatarColorIndex: Int,
        isGroupChat: Boolean,
        aliases: List<String>,
        note: String?,
    ): ContactProfile = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val profile = ContactProfile(
            id = UUID.randomUUID().toString(),
            displayName = displayName.trim(),
            aliases = aliases.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            relationTag = relationTag,
            avatarColorIndex = avatarColorIndex.mod(8),
            isGroupChat = isGroupChat,
            note = note?.trim()?.takeIf { it.isNotEmpty() },
            createdAtMs = now,
            updatedAtMs = now,
        )
        val db = openWritableDb()
        db.insertOrThrow(TABLE_CONTACTS, null, profile.toContentValues())
        reloadLocked(db)
        profile
    }

    override suspend fun updateContact(
        contactId: String,
        newDisplayName: String,
        newRelationTag: RelationTag,
        newAliases: List<String>,
        newNote: String?,
    ): ContactProfile? = withContext(Dispatchers.IO) {
        if (!hasDatabaseOnDisk()) return@withContext null
        val db = openWritableDb()
        val existing = queryContactById(db, contactId) ?: return@withContext null
        val trimmedName = newDisplayName.trim().ifEmpty { existing.displayName }

        // Automatically preserve old display name in aliases on rename
        val mergedAliases = buildList {
            addAll(newAliases.map { it.trim() }.filter { it.isNotEmpty() })
            if (!existing.displayName.equals(trimmedName, ignoreCase = true)) {
                add(existing.displayName)
            }
        }.filterNot { it.equals(trimmedName, ignoreCase = true) }.distinct()

        val updated = existing.copy(
            displayName = trimmedName,
            relationTag = newRelationTag,
            aliases = mergedAliases,
            note = newNote?.trim()?.takeIf { it.isNotEmpty() },
            updatedAtMs = System.currentTimeMillis(),
        )
        db.update(TABLE_CONTACTS, updated.toContentValues(), "id = ?", arrayOf(contactId))
        reloadLocked(db)
        updated
    }

    override suspend fun addAlias(contactId: String, alias: String) = withContext(Dispatchers.IO) {
        val trimmed = alias.trim()
        if (trimmed.isEmpty() || !hasDatabaseOnDisk()) return@withContext
        val db = openWritableDb()
        val existing = queryContactById(db, contactId) ?: return@withContext
        if (existing.displayName.equals(trimmed, ignoreCase = true) ||
            existing.aliases.any { it.equals(trimmed, ignoreCase = true) }
        ) {
            return@withContext
        }
        val merged = (existing.aliases + trimmed).distinct()
        val cv = ContentValues().apply {
            put("aliases_json", encodeStringList(merged))
        }
        db.update(TABLE_CONTACTS, cv, "id = ?", arrayOf(contactId))
        reloadLocked(db)
    }

    override suspend fun deleteContact(contactId: String) = withContext(Dispatchers.IO) {
        if (!hasDatabaseOnDisk()) return@withContext
        val db = openWritableDb()
        db.delete(TABLE_CONTACTS, "id = ?", arrayOf(contactId))
        runCatching { db.execSQL("VACUUM") }
        reloadLocked(db)
    }

    override suspend fun deleteRecordsForContact(contactId: String): Int = withContext(Dispatchers.IO) {
        if (!hasDatabaseOnDisk()) return@withContext 0
        val db = openWritableDb()
        val deleted = db.delete(TABLE_RECORDS, "contact_id = ?", arrayOf(contactId))
        if (deleted > 0) {
            runCatching { db.execSQL("VACUUM") }
            reloadLocked(db)
        }
        deleted
    }

    override suspend fun insertRecord(record: AnalysisRecord) = withContext(Dispatchers.IO) {
        val db = openWritableDb()
        db.beginTransaction()
        try {
            db.insertOrThrow(TABLE_RECORDS, null, record.toContentValues())
            if (record.contactId != null) {
                val cv = ContentValues().apply {
                    put("updated_at_ms", maxOf(record.createdAtMs, record.happenedAtMs))
                }
                db.update(TABLE_CONTACTS, cv, "id = ?", arrayOf(record.contactId))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        reloadLocked(db)
    }

    override suspend fun deleteRecord(recordId: String) = withContext(Dispatchers.IO) {
        if (!hasDatabaseOnDisk()) return@withContext
        val db = openWritableDb()
        db.delete(TABLE_RECORDS, "id = ?", arrayOf(recordId))
        // PRAGMA secure_delete = ON zeroes freed cells in-place without rewriting the entire DB
        reloadLocked(db)
    }

    override suspend fun updateRecordMeta(
        recordId: String,
        newContactId: String?,
        newHappenedAtMs: Long,
        newMemo: String?,
    ) = withContext(Dispatchers.IO) {
        if (!hasDatabaseOnDisk()) return@withContext
        val db = openWritableDb()
        val cv = ContentValues().apply {
            if (newContactId == null) putNull("contact_id") else put("contact_id", newContactId)
            put("happened_at_ms", newHappenedAtMs)
            val cleanMemo = newMemo?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanMemo == null) putNull("memo") else put("memo", cleanMemo)
        }
        db.update(TABLE_RECORDS, cv, "id = ?", arrayOf(recordId))
        reloadLocked(db)
    }

    override suspend fun purgeAllStoredDialogueTexts() = withContext(Dispatchers.IO) {
        if (!hasDatabaseOnDisk()) return@withContext
        val db = openWritableDb()
        db.execSQL("UPDATE $TABLE_RECORDS SET dialogue_turns_json = NULL")
        runCatching { db.execSQL("VACUUM") }
        reloadLocked(db)
    }

    override suspend fun wipeAllData() = withContext(Dispatchers.IO) {
        if (hasDatabaseOnDisk()) {
            runCatching {
                val db = openWritableDb()
                db.delete(TABLE_RECORDS, null, null)
                db.delete(TABLE_CONTACTS, null, null)
                db.execSQL("VACUUM")
            }
        }
        closeHelper()
        val file = dbFile()
        if (file.exists()) file.delete()
        File(file.path + "-journal").delete()
        File(file.path + "-wal").delete()
        File(file.path + "-shm").delete()
        keyManager.wipeWrappedKey()
        _contacts.value = emptyList()
        _allRecords.value = emptyList()
    }

    override suspend fun getContactById(contactId: String): ContactProfile? = withContext(Dispatchers.IO) {
        if (!hasDatabaseOnDisk()) return@withContext null
        queryContactById(openWritableDb(), contactId)
    }

    override suspend fun getRecordsForContact(contactId: String): List<AnalysisRecord> = withContext(Dispatchers.IO) {
        if (!hasDatabaseOnDisk()) return@withContext emptyList()
        queryRecords(openWritableDb(), "contact_id = ?", arrayOf(contactId), "happened_at_ms ASC, created_at_ms ASC")
    }

    override suspend fun exportJson(includeDialogueText: Boolean): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("app", "知微 (app.zhiwei.chatreview)")
        root.put("exported_at_ms", System.currentTimeMillis())
        root.put("includes_dialogue_text", includeDialogueText)

        if (!hasDatabaseOnDisk()) {
            root.put("contacts", JSONArray())
            root.put("records", JSONArray())
            return@withContext root.toString(2)
        }

        val db = openWritableDb()
        val contactList = queryAllContacts(db)
        val recordList = queryRecords(db, null, null, "happened_at_ms DESC, created_at_ms DESC")

        val contactsArr = JSONArray()
        for (c in contactList) {
            contactsArr.put(
                JSONObject().apply {
                    put("id", c.id)
                    put("display_name", c.displayName)
                    put("aliases", JSONArray(c.aliases))
                    put("relation_tag", c.relationTag.name)
                    put("is_group_chat", c.isGroupChat)
                    if (c.note != null) put("note", c.note)
                    put("created_at_ms", c.createdAtMs)
                },
            )
        }

        val recordsArr = JSONArray()
        for (r in recordList) {
            recordsArr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("contact_id", r.contactId ?: JSONObject.NULL)
                    put("happened_at_ms", r.happenedAtMs)
                    put("engagement_score", r.engagementScore.toDouble())
                    put("warmth_score", r.warmthScore.toDouble())
                    put("closing_prob", r.closingProb.toDouble())
                    put("sarcasm_prob", r.sarcasmProb.toDouble())
                    put("gate_applied", r.gateApplied)
                    put("pattern_id", r.patternId.name)
                    put("pattern_label", r.patternId.displayName)
                    put("turn_count", r.turnCount)
                    put("other_turn_count", r.otherTurnCount)
                    put("is_short_dialogue", r.isShortDialogue)
                    put("model_version", r.modelVersion)
                    if (r.memo != null) put("memo", r.memo)
                    if (includeDialogueText && r.dialogueTurnsJson != null) {
                        put("dialogue_turns", JSONArray(r.dialogueTurnsJson))
                    }
                },
            )
        }

        root.put("contacts", contactsArr)
        root.put("records", recordsArr)
        root.toString(2)
    }

    override suspend fun exportCsv(includeDialogueText: Boolean): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.append("record_id,contact_name,happened_date,engagement_score,warmth_score,closing_prob,sarcasm_prob,gate_applied,pattern,turn_count,is_short,memo")
        if (includeDialogueText) sb.append(",dialogue_turns_json")
        sb.append("\n")

        if (!hasDatabaseOnDisk()) return@withContext sb.toString()

        val db = openWritableDb()
        val contactMap = queryAllContacts(db).associateBy { it.id }
        val records = queryRecords(db, null, null, "happened_at_ms DESC, created_at_ms DESC")
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        for (r in records) {
            val cname = r.contactId?.let { contactMap[it]?.displayName } ?: "未分组"
            sb.append(csvEscape(r.id)).append(',')
            sb.append(csvEscape(cname)).append(',')
            sb.append(sdf.format(Date(r.happenedAtMs))).append(',')
            sb.append(String.format(Locale.US, "%.2f", r.engagementScore)).append(',')
            sb.append(String.format(Locale.US, "%.2f", r.warmthScore)).append(',')
            sb.append(String.format(Locale.US, "%.4f", r.closingProb)).append(',')
            sb.append(String.format(Locale.US, "%.4f", r.sarcasmProb)).append(',')
            sb.append(r.gateApplied).append(',')
            sb.append(csvEscape(r.patternId.displayName)).append(',')
            sb.append(r.turnCount).append(',')
            sb.append(r.isShortDialogue).append(',')
            sb.append(csvEscape(r.memo.orEmpty()))
            if (includeDialogueText) {
                sb.append(',').append(csvEscape(r.dialogueTurnsJson.orEmpty()))
            }
            sb.append('\n')
        }
        sb.toString()
    }

    private fun reloadLocked(db: SQLiteDatabase) {
        val contactList = queryAllContacts(db)
        val recordsDesc = queryRecords(db, null, null, "happened_at_ms DESC, created_at_ms DESC")
        val recordsByContact = recordsDesc.groupBy { it.contactId }

        val summaries = contactList.map { contact ->
            val recsDesc = recordsByContact[contact.id].orEmpty()
            val recsAsc = recsDesc.sortedWith(compareBy<AnalysisRecord> { it.happenedAtMs }.thenBy { it.createdAtMs })
            ContactSummary(
                contact = contact,
                recordCount = recsAsc.size,
                latestRecord = recsAsc.lastOrNull(),
                previousRecord = if (recsAsc.size >= 2) recsAsc[recsAsc.size - 2] else null,
                recentScores = recsAsc.takeLast(8).map { it.engagementScore },
            )
        }.sortedByDescending { summary ->
            summary.latestRecord?.happenedAtMs ?: summary.contact.updatedAtMs
        }

        _contacts.value = summaries
        _allRecords.value = recordsDesc
    }

    private fun queryAllContacts(db: SQLiteDatabase): List<ContactProfile> {
        val list = mutableListOf<ContactProfile>()
        db.query(TABLE_CONTACTS, null, null, null, null, null, "updated_at_ms DESC").use { c ->
            while (c.moveToNext()) list.add(c.toContactProfile())
        }
        return list
    }

    private fun queryContactById(db: SQLiteDatabase, id: String): ContactProfile? {
        db.query(TABLE_CONTACTS, null, "id = ?", arrayOf(id), null, null, null).use { c ->
            return if (c.moveToFirst()) c.toContactProfile() else null
        }
    }

    private fun queryRecords(
        db: SQLiteDatabase,
        selection: String?,
        selectionArgs: Array<String>?,
        orderBy: String,
    ): List<AnalysisRecord> {
        val list = mutableListOf<AnalysisRecord>()
        db.query(TABLE_RECORDS, null, selection, selectionArgs, null, null, orderBy).use { c ->
            while (c.moveToNext()) list.add(c.toAnalysisRecord())
        }
        return list
    }

    private fun ContactProfile.toContentValues(): ContentValues = ContentValues().apply {
        put("id", id)
        put("display_name", displayName)
        put("aliases_json", encodeStringList(aliases))
        put("relation_tag", relationTag.name)
        put("avatar_color_index", avatarColorIndex)
        put("is_group_chat", if (isGroupChat) 1 else 0)
        if (note == null) putNull("note") else put("note", note)
        put("created_at_ms", createdAtMs)
        put("updated_at_ms", updatedAtMs)
    }

    private fun AnalysisRecord.toContentValues(): ContentValues = ContentValues().apply {
        put("id", id)
        if (contactId == null) putNull("contact_id") else put("contact_id", contactId)
        put("happened_at_ms", happenedAtMs)
        put("created_at_ms", createdAtMs)
        put("engagement_score", engagementScore)
        put("warmth_score", warmthScore)
        put("closing_prob", closingProb)
        put("sarcasm_prob", sarcasmProb)
        put("gate_applied", if (gateApplied) 1 else 0)
        put("pattern_id", patternId.name)
        put("turn_count", turnCount)
        put("other_turn_count", otherTurnCount)
        put("is_short_dialogue", if (isShortDialogue) 1 else 0)
        put("model_version", modelVersion)
        if (memo == null) putNull("memo") else put("memo", memo)
        if (dialogueTurnsJson == null) putNull("dialogue_turns_json") else put("dialogue_turns_json", dialogueTurnsJson)
    }

    private fun Cursor.toContactProfile(): ContactProfile = ContactProfile(
        id = getString(getColumnIndexOrThrow("id")),
        displayName = getString(getColumnIndexOrThrow("display_name")),
        aliases = decodeStringList(getString(getColumnIndexOrThrow("aliases_json"))),
        relationTag = RelationTag.fromNameOrDefault(getString(getColumnIndexOrThrow("relation_tag"))),
        avatarColorIndex = getInt(getColumnIndexOrThrow("avatar_color_index")),
        isGroupChat = getInt(getColumnIndexOrThrow("is_group_chat")) == 1,
        note = getStringOrNull("note"),
        createdAtMs = getLong(getColumnIndexOrThrow("created_at_ms")),
        updatedAtMs = getLong(getColumnIndexOrThrow("updated_at_ms")),
    )

    private fun Cursor.toAnalysisRecord(): AnalysisRecord = AnalysisRecord(
        id = getString(getColumnIndexOrThrow("id")),
        contactId = getStringOrNull("contact_id"),
        happenedAtMs = getLong(getColumnIndexOrThrow("happened_at_ms")),
        createdAtMs = getLong(getColumnIndexOrThrow("created_at_ms")),
        engagementScore = getFloat(getColumnIndexOrThrow("engagement_score")),
        warmthScore = getFloat(getColumnIndexOrThrow("warmth_score")),
        closingProb = getFloat(getColumnIndexOrThrow("closing_prob")),
        sarcasmProb = getFloat(getColumnIndexOrThrow("sarcasm_prob")),
        gateApplied = getInt(getColumnIndexOrThrow("gate_applied")) == 1,
        patternId = PatternId.fromNameOrDefault(getString(getColumnIndexOrThrow("pattern_id"))),
        turnCount = getInt(getColumnIndexOrThrow("turn_count")),
        otherTurnCount = getInt(getColumnIndexOrThrow("other_turn_count")),
        isShortDialogue = getInt(getColumnIndexOrThrow("is_short_dialogue")) == 1,
        modelVersion = getString(getColumnIndexOrThrow("model_version")),
        memo = getStringOrNull("memo"),
        dialogueTurnsJson = getStringOrNull("dialogue_turns_json"),
    )

    private fun Cursor.getStringOrNull(col: String): String? {
        val idx = getColumnIndexOrThrow(col)
        return if (isNull(idx)) null else getString(idx)
    }

    private fun encodeStringList(list: List<String>): String = JSONArray(list).toString()

    private fun decodeStringList(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            List(arr.length()) { arr.getString(it) }
        }.getOrDefault(emptyList())
    }

    private fun csvEscape(raw: String): String {
        val needsQuote = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        return if (!needsQuote) raw else "\"" + raw.replace("\"", "\"\"") + "\""
    }

    private class VaultOpenHelper(
        context: Context,
        passphrase: ByteArray,
    ) : SQLiteOpenHelper(
        context,
        DB_NAME,
        passphrase,
        null,
        DB_VERSION,
        0,
        null,
        null,
        false,
    ) {
        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            applyConfigurePragmas(
                enableForeignKeys = { db.setForeignKeyConstraintsEnabled(true) },
                execNonQuery = { sql -> db.execSQL(sql) },
                execQueryPragma = { sql ->
                    db.rawQuery(sql, null).use { cursor ->
                        cursor.moveToFirst()
                    }
                },
            )
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE_CONTACTS (
                    id TEXT PRIMARY KEY NOT NULL,
                    display_name TEXT NOT NULL,
                    aliases_json TEXT NOT NULL,
                    relation_tag TEXT NOT NULL,
                    avatar_color_index INTEGER NOT NULL,
                    is_group_chat INTEGER NOT NULL DEFAULT 0,
                    note TEXT,
                    created_at_ms INTEGER NOT NULL,
                    updated_at_ms INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE $TABLE_RECORDS (
                    id TEXT PRIMARY KEY NOT NULL,
                    contact_id TEXT,
                    happened_at_ms INTEGER NOT NULL,
                    created_at_ms INTEGER NOT NULL,
                    engagement_score REAL NOT NULL,
                    warmth_score REAL NOT NULL,
                    closing_prob REAL NOT NULL,
                    sarcasm_prob REAL NOT NULL,
                    gate_applied INTEGER NOT NULL DEFAULT 0,
                    pattern_id TEXT NOT NULL,
                    turn_count INTEGER NOT NULL,
                    other_turn_count INTEGER NOT NULL,
                    is_short_dialogue INTEGER NOT NULL DEFAULT 0,
                    model_version TEXT NOT NULL,
                    memo TEXT,
                    dialogue_turns_json TEXT,
                    FOREIGN KEY(contact_id) REFERENCES $TABLE_CONTACTS(id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX idx_records_contact_happened ON $TABLE_RECORDS(contact_id, happened_at_ms)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS idx_records_happened_created ON $TABLE_RECORDS(happened_at_ms DESC, created_at_ms DESC)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_records_happened_created ON $TABLE_RECORDS(happened_at_ms DESC, created_at_ms DESC)",
                )
            }
        }
    }
}
