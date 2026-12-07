package com.rhys.financetracker.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One row: whether the other phone's changes are being written in. While
 * they are, the triggers leave dates and deletions as the other phone had
 * them, rather than stamping them as this phone's own changes.
 */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "applying", defaultValue = "0") val applying: Boolean = false,
)
