package com.rhys.financetracker.data.sync

import java.time.LocalDate
import java.util.UUID

/**
 * Names for records that are the same on both phones.
 *
 * Each phone numbers its rows 1, 2, 3…, so a row's number means nothing on
 * the other phone. Its uid does: made once, when the row is, and never
 * changed — the database's triggers put it back if anything tries.
 */
object SyncIds {

    /** A new record's name. */
    fun newUid(): String = UUID.randomUUID().toString().replace("-", "")

    /**
     * The payment a regular payment adds on [date]. Both phones add it, each
     * by itself; named the same, the two are one payment once they've synced.
     */
    fun ruleOccurrence(ruleUid: String, date: LocalDate): String = "rule:$ruleUid:$date"
}
