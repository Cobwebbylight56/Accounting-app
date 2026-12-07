package com.rhys.financetracker.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A record deleted on this phone, so the other phone deletes it too when they
 * next sync. Written by the database itself (see SyncTriggers), never by hand.
 */
@Entity(tableName = "deleted_records")
data class DeletedRecordEntity(
    @PrimaryKey val uid: String,
    @ColumnInfo(name = "table_name") val tableName: String,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
)
