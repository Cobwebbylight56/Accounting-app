package com.rhys.financetracker.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import com.rhys.financetracker.data.local.entity.DeletedRecordEntity

/** What sync needs from the database beyond the usual tables. */
@Dao
interface SyncDao {

    @Query("SELECT * FROM deleted_records")
    suspend fun deletions(): List<DeletedRecordEntity>

    @Query("DELETE FROM deleted_records")
    suspend fun forgetDeletions()

    /** Pauses or resumes the triggers' own stamping: see SyncStateEntity. */
    @Query("UPDATE sync_state SET applying = :applying WHERE id = 1")
    suspend fun setApplying(applying: Boolean)

    /** Marks what follows as the app's own doing, or as people's again: see byItself. */
    @Query("UPDATE sync_state SET applying = CASE WHEN :on THEN 3 ELSE 0 END WHERE id = 1 AND applying IN (0, 3)")
    suspend fun setByItself(on: Boolean)
}
