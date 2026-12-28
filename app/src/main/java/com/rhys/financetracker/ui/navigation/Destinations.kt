package com.rhys.financetracker.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Every screen in the app, in one place.
 *
 * Routes are plain strings with typed helpers for the ones that take an
 * argument, so adding a screen means adding one object here and one entry in
 * [FinanceNavHost] — nothing else has to change.
 */
object Routes {
    const val DASHBOARD = "dashboard"
    const val SPENDING = "spending"
    const val TRANSACTIONS = "transactions"
    const val SAVINGS = "savings"
    const val REPORTS = "reports"
    const val MORE = "more"

    const val TRANSACTION_EDIT = "transaction/edit"
    const val TRANSACTION_SPLIT = "transaction/split"
    const val TRANSACTION_VIEW = "transaction/view"
    const val ACCOUNTS = "accounts"
    const val ACCOUNT_EDIT = "account/edit"
    const val ACCOUNT_VIEW = "account/view"
    const val PEOPLE = "people"
    const val PERSON_EDIT = "person/edit"
    const val PERSON_HUB = "person/view"
    const val DOUBLE_CHECK = "person/check"
    const val STATEMENT = "statement"
    const val SORT_SPENDING = "spending/sort"
    const val SENT_TO_PEOPLE = "spending/people"
    const val SORT_EVERYTHING = "tidy"
    const val SETUP = "setup"
    const val CATEGORIES = "categories"
    const val CATEGORY_EDIT = "category/edit"
    const val RECURRING = "recurring"
    const val RECURRING_EDIT = "recurring/edit"
    const val SAVINGS_EDIT = "savings/edit"
    const val REPORT_DETAIL = "report"
    const val INSIGHTS = "insights"
    const val SETTINGS = "settings"
    const val SETTINGS_APPEARANCE = "settings/appearance"
    const val SETTINGS_SECURITY = "settings/security"
    const val SETTINGS_NOTIFICATIONS = "settings/notifications"
    const val SETTINGS_BACKUP = "settings/backup"
    const val SETTINGS_EXTERNAL_DATA = "settings/external"
    const val SETTINGS_DASHBOARD = "settings/dashboard"
    const val SETTINGS_LIVE_PAYMENTS = "settings/live"
    const val SETTINGS_TWO_PHONES = "settings/two-phones"
    const val SETTINGS_TIPS = "settings/tips"
    const val WHATS_NEW = "settings/whats-new"
    const val RECEIPT_SCAN = "receipts/scan"
    const val INBOX = "inbox"

    /** How each month went, and each half-month, against the one before. */
    const val PROGRESS = "progress"

    /** The household budget, and how well each month kept to it. */
    const val BUDGET = "budget"

    /** A month's summary, shared with the Claude app to ask about. */
    const val ASK_CLAUDE = "ask-claude"
    const val IMPORT = "import"

    /** Subscriptions and regular payments, and whether each is still being paid. */
    const val SUBSCRIPTIONS = "subscriptions"

    /** Each credit card and pay-later account: what is owed and what goes on it. */
    const val CARDS = "cards"

    /** Payments filtered by another page, as a page of its own with a back arrow. */
    const val LEDGER = "ledger"

    /** Set on [LEDGER]: the list takes the filter another page left for it. */
    const val ARG_DRILL_DOWN = "drill"
    const val LEDGER_PATTERN = "$LEDGER?$ARG_DRILL_DOWN={$ARG_DRILL_DOWN}"

    /** Argument name shared by every "edit this record" screen. */
    const val ARG_ID = "id"

    /** `0` means "create a new one". */
    const val NEW_ID = 0L

    fun transactionEdit(id: Long = NEW_ID, startType: com.rhys.financetracker.domain.model.TransactionType? = null): String =
        "$TRANSACTION_EDIT/$id" + (startType?.let { "?$ARG_START_TYPE=${it.name}" } ?: "")
    fun transactionSplit(id: Long): String = "$TRANSACTION_SPLIT/$id"
    fun transactionView(id: Long): String = "$TRANSACTION_VIEW/$id"
    fun accountEdit(id: Long = NEW_ID): String = "$ACCOUNT_EDIT/$id"
    fun accountView(id: Long): String = "$ACCOUNT_VIEW/$id"
    fun personEdit(id: Long = NEW_ID): String = "$PERSON_EDIT/$id"
    fun personHub(id: Long): String = "$PERSON_HUB/$id"
    fun doubleCheck(personId: Long): String = "$DOUBLE_CHECK/$personId"
    fun statement(batchId: Long): String = "$STATEMENT/$batchId"
    fun categoryEdit(id: Long = NEW_ID): String = "$CATEGORY_EDIT/$id"
    fun recurringEdit(id: Long = NEW_ID): String = "$RECURRING_EDIT/$id"
    fun savingsEdit(id: Long = NEW_ID): String = "$SAVINGS_EDIT/$id"
    fun reportDetail(type: String): String = "$REPORT_DETAIL/$type"

    /**
     * The importer, already filed against one account.
     *
     * [NEW_ID] means "ask which account", which is what the general Import
     * entries use.
     */
    fun importForAccount(accountId: Long = NEW_ID): String = "$IMPORT?$ARG_ACCOUNT_ID=$accountId"

    /** Scanning a receipt: to keep with payment [attachTo], or to find or add one; [image] when shared in. */
    fun receiptScan(attachTo: Long = NEW_ID, image: android.net.Uri? = null): String =
        "$RECEIPT_SCAN?$ARG_ATTACH_TO=$attachTo" +
            image?.let { "&$ARG_IMAGE=" + android.net.Uri.encode(it.toString()) }.orEmpty()

    /** Money with people for one person's accounts. */
    fun sentToPeople(personId: Long): String = "$SENT_TO_PEOPLE?$ARG_PERSON_ID=$personId"

    /** The importer, started from a person's page: their name is checked against the statement's. */
    fun importForPerson(personId: Long): String = "$IMPORT?$ARG_PERSON_ID=$personId"

    /** Route patterns, with the argument placeholder Navigation expects. */
    /** A new payment can start as a particular type: "Move money" starts as a transfer. */
    const val ARG_START_TYPE = "startType"
    const val TRANSACTION_EDIT_PATTERN = "$TRANSACTION_EDIT/{$ARG_ID}?$ARG_START_TYPE={$ARG_START_TYPE}"
    const val TRANSACTION_SPLIT_PATTERN = "$TRANSACTION_SPLIT/{$ARG_ID}"
    const val TRANSACTION_VIEW_PATTERN = "$TRANSACTION_VIEW/{$ARG_ID}"
    const val ACCOUNT_EDIT_PATTERN = "$ACCOUNT_EDIT/{$ARG_ID}"
    const val ACCOUNT_VIEW_PATTERN = "$ACCOUNT_VIEW/{$ARG_ID}"
    const val PERSON_EDIT_PATTERN = "$PERSON_EDIT/{$ARG_ID}"
    const val PERSON_HUB_PATTERN = "$PERSON_HUB/{$ARG_ID}"
    const val DOUBLE_CHECK_PATTERN = "$DOUBLE_CHECK/{$ARG_ID}"
    const val STATEMENT_PATTERN = "$STATEMENT/{$ARG_ID}"
    const val CATEGORY_EDIT_PATTERN = "$CATEGORY_EDIT/{$ARG_ID}"
    const val RECURRING_EDIT_PATTERN = "$RECURRING_EDIT/{$ARG_ID}"
    const val SAVINGS_EDIT_PATTERN = "$SAVINGS_EDIT/{$ARG_ID}"
    const val REPORT_DETAIL_PATTERN = "$REPORT_DETAIL/{type}"

    /** Optional so the plain `import` route still matches. */
    const val ARG_ACCOUNT_ID = "accountId"
    const val ARG_ATTACH_TO = "attachTo"
    const val ARG_IMAGE = "image"
    const val RECEIPT_SCAN_PATTERN = "$RECEIPT_SCAN?$ARG_ATTACH_TO={$ARG_ATTACH_TO}&$ARG_IMAGE={$ARG_IMAGE}"
    const val ARG_PERSON_ID = "personId"
    const val SENT_TO_PEOPLE_PATTERN = "$SENT_TO_PEOPLE?$ARG_PERSON_ID={$ARG_PERSON_ID}"
    const val IMPORT_PATTERN =
        "$IMPORT?$ARG_ACCOUNT_ID={$ARG_ACCOUNT_ID}&$ARG_PERSON_ID={$ARG_PERSON_ID}"
}

/**
 * The tabs along the bottom: how the month is going, where the money went,
 * every payment, the budget, and everything else — the accounts among it.
 */
enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    DASHBOARD(Routes.DASHBOARD, "Home", Icons.Outlined.Home),
    SPENDING(Routes.SPENDING, "Spending", Icons.Outlined.PieChart),
    TRANSACTIONS(Routes.TRANSACTIONS, "Payments", Icons.Outlined.ReceiptLong),
    BUDGET(Routes.BUDGET, "Budget", Icons.Outlined.TableChart),
    MORE(Routes.MORE, "More", Icons.Outlined.MoreHoriz),
    ;

    companion object {
        fun fromRoute(route: String?): TopLevelDestination? =
            entries.firstOrNull { it.route == route }
    }
}
