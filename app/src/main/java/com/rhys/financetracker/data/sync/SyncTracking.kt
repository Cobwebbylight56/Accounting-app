package com.rhys.financetracker.data.sync

import androidx.room.withTransaction
import com.rhys.financetracker.data.local.AppDatabase

/**
 * Writes that aren't this phone's own changes: the other phone's, being
 * merged in, or a whole household replaced at once (a restore, Delete
 * everything). In one transaction, with the triggers standing aside, so the
 * rows keep their own dates and nothing is noted as deleted.
 */
suspend fun <T> AppDatabase.withoutTracking(block: suspend () -> T): T = withTransaction {
    syncDao().setApplying(true)
    try {
        block()
    } finally {
        syncDao().setApplying(false)
    }
}
