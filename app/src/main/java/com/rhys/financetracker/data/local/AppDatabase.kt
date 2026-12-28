package com.rhys.financetracker.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.rhys.financetracker.data.local.dao.AccountDao
import com.rhys.financetracker.data.local.dao.CashPotDao
import com.rhys.financetracker.data.local.dao.CategoryDao
import com.rhys.financetracker.data.local.dao.DashboardWidgetDao
import com.rhys.financetracker.data.local.dao.ExternalDataDao
import com.rhys.financetracker.data.local.dao.ImportProfileDao
import com.rhys.financetracker.data.local.dao.IncomeChangeDao
import com.rhys.financetracker.data.local.dao.MonthlySnapshotDao
import com.rhys.financetracker.data.local.dao.PersonDao
import com.rhys.financetracker.data.local.dao.RecurringRuleDao
import com.rhys.financetracker.data.local.dao.SavingsGoalDao
import com.rhys.financetracker.data.local.dao.TransactionDao
import com.rhys.financetracker.data.local.entity.AccountEntity
import com.rhys.financetracker.data.local.entity.CashPotEntryEntity
import com.rhys.financetracker.data.local.entity.CategoryEntity
import com.rhys.financetracker.data.local.entity.DashboardWidgetEntity
import com.rhys.financetracker.data.local.entity.ExternalDataEntity
import com.rhys.financetracker.data.local.entity.ImportProfileEntity
import com.rhys.financetracker.data.local.entity.IncomeChangeEntity
import com.rhys.financetracker.data.local.entity.MonthlySnapshotEntity
import com.rhys.financetracker.data.local.entity.PersonEntity
import com.rhys.financetracker.data.local.entity.RecurringRuleEntity
import com.rhys.financetracker.data.local.entity.SavingsGoalEntity
import com.rhys.financetracker.data.local.entity.TransactionEntity

/**
 * The application database.
 *
 * ## Changing the schema
 * 1. Edit the entity.
 * 2. Increase [DATABASE_VERSION].
 * 3. Add a `Migration` to `data/local/migration/Migrations.kt` and register it
 *    in `di/DatabaseModule.kt`.
 *
 * Never use `fallbackToDestructiveMigration()` in a release build — the whole
 * point of this app is that the user's history is never lost.  The exported
 * schema files under `app/schemas` let migrations be tested.
 */
@Database(
    entities = [
        PersonEntity::class,
        AccountEntity::class,
        CategoryEntity::class,
        TransactionEntity::class,
        RecurringRuleEntity::class,
        SavingsGoalEntity::class,
        MonthlySnapshotEntity::class,
        ExternalDataEntity::class,
        DashboardWidgetEntity::class,
        ImportProfileEntity::class,
        CashPotEntryEntity::class,
        IncomeChangeEntity::class,
        com.rhys.financetracker.data.local.entity.ImportBatchEntity::class,
        com.rhys.financetracker.data.local.entity.ImportBatchEntryEntity::class,
        com.rhys.financetracker.data.local.entity.StatementLineEntity::class,
        com.rhys.financetracker.data.local.entity.ReceiptEntity::class,
        com.rhys.financetracker.data.local.entity.TransactionSplitEntity::class,
        com.rhys.financetracker.data.local.entity.ReceiptItemChoiceEntity::class,
        com.rhys.financetracker.data.local.entity.BudgetLineEntity::class,
        com.rhys.financetracker.data.local.entity.BudgetChangeEntity::class,
        com.rhys.financetracker.data.local.entity.BudgetShareEntity::class,
        com.rhys.financetracker.data.local.entity.DeletedRecordEntity::class,
        com.rhys.financetracker.data.local.entity.SyncStateEntity::class,
    ],
    version = AppDatabase.DATABASE_VERSION,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun personDao(): PersonDao
    abstract fun accountDao(): AccountDao
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao
    abstract fun recurringRuleDao(): RecurringRuleDao
    abstract fun savingsGoalDao(): SavingsGoalDao
    abstract fun monthlySnapshotDao(): MonthlySnapshotDao
    abstract fun externalDataDao(): ExternalDataDao
    abstract fun dashboardWidgetDao(): DashboardWidgetDao
    abstract fun importProfileDao(): ImportProfileDao
    abstract fun cashPotDao(): CashPotDao
    abstract fun incomeChangeDao(): IncomeChangeDao
    abstract fun importBatchDao(): com.rhys.financetracker.data.local.dao.ImportBatchDao
    abstract fun receiptDao(): com.rhys.financetracker.data.local.dao.ReceiptDao
    abstract fun splitDao(): com.rhys.financetracker.data.local.dao.SplitDao
    abstract fun budgetDao(): com.rhys.financetracker.data.local.dao.BudgetDao
    abstract fun syncDao(): com.rhys.financetracker.data.local.dao.SyncDao

    companion object {
        const val DATABASE_VERSION = 20
        const val DATABASE_NAME = "finance_tracker.db"
    }
}
