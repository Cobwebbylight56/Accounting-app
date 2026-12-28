package com.rhys.financetracker.data.sync

import androidx.room.withTransaction
import com.rhys.financetracker.data.local.AppDatabase
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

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

/**
 * Changes the app makes by itself: sorting, and putting right. Tracked, but
 * as only just after what they change, so a person's change on the other
 * phone is never lost to them. See SyncTriggers.
 */
suspend fun <T> AppDatabase.byItself(block: suspend () -> T): T {
    syncDao().setByItself(true)
    try {
        return block()
    } finally {
        withContext(NonCancellable) { syncDao().setByItself(false) }
    }
}
