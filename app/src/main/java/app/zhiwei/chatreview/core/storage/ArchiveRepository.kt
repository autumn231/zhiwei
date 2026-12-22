package app.zhiwei.chatreview.core.storage

import app.zhiwei.chatreview.core.model.AnalysisRecord
import app.zhiwei.chatreview.core.model.ContactProfile
import app.zhiwei.chatreview.core.model.ContactSummary
import app.zhiwei.chatreview.core.model.RelationTag
import kotlinx.coroutines.flow.StateFlow

interface ArchiveRepository {
    val contacts: StateFlow<List<ContactSummary>>
    val allRecords: StateFlow<List<AnalysisRecord>>

    fun hasDatabaseOnDisk(): Boolean

    suspend fun refresh()

    suspend fun createContact(
        displayName: String,
        relationTag: RelationTag,
        avatarColorIndex: Int,
        isGroupChat: Boolean = false,
        aliases: List<String> = emptyList(),
        note: String? = null,
    ): ContactProfile

    suspend fun updateContact(
        contactId: String,
        newDisplayName: String,
        newRelationTag: RelationTag,
        newAliases: List<String>,
        newNote: String?,
    ): ContactProfile?

    suspend fun addAlias(contactId: String, alias: String)

    suspend fun deleteContact(contactId: String)

    suspend fun deleteRecordsForContact(contactId: String): Int

    suspend fun insertRecord(record: AnalysisRecord)

    suspend fun deleteRecord(recordId: String)

    suspend fun updateRecordMeta(
        recordId: String,
        newContactId: String?,
        newHappenedAtMs: Long,
        newMemo: String?,
    )

    suspend fun purgeAllStoredDialogueTexts()

    suspend fun wipeAllData()

    suspend fun getContactById(contactId: String): ContactProfile?

    suspend fun getRecordsForContact(contactId: String): List<AnalysisRecord>

    suspend fun exportJson(includeDialogueText: Boolean): String

    suspend fun exportCsv(includeDialogueText: Boolean): String
}
