package com.abeernch.ledger.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Txn::class, Unparsed::class, Rule::class, Alias::class, Account::class, Fund::class, Budget::class, Debt::class, SavingsLock::class, LockEvent::class, Scheduled::class, CategoryStyle::class, DebtPayment::class],
    version = 5,
    exportSchema = false
)
abstract class AppDb : RoomDatabase() {
    abstract fun txns(): TxnDao
    abstract fun unparsed(): UnparsedDao
    abstract fun rules(): RuleDao
    abstract fun aliases(): AliasDao
    abstract fun accounts(): AccountDao
    abstract fun funds(): FundDao
    abstract fun budgets(): BudgetDao
    abstract fun debts(): DebtDao
    abstract fun locks(): LockDao
    abstract fun lockEvents(): LockEventDao
    abstract fun scheduled(): ScheduledDao
    abstract fun categoryStyles(): CategoryStyleDao
    abstract fun debtPayments(): DebtPaymentDao

    companion object {
        const val FILE_NAME = "ledger.db"

        @Volatile private var instance: AppDb? = null

        fun get(context: Context): AppDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDb::class.java, FILE_NAME)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
                .also { instance = it }
        }

        /** Used by restore: closes the database so its file can be replaced. */
        fun closeForRestore() = synchronized(this) {
            instance?.close()
            instance = null
        }

        /**
         * Version 1 -> 2: keeps every logged transaction.
         * Adds the new columns, the new tables, and one account per bank already seen.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE txn ADD COLUMN accountId INTEGER")
                db.execSQL("ALTER TABLE txn ADD COLUMN fundId INTEGER")
                db.execSQL("ALTER TABLE txn ADD COLUMN note TEXT")
                db.execSQL("ALTER TABLE txn ADD COLUMN isTransfer INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE txn ADD COLUMN isSplit INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE txn ADD COLUMN splitParentId INTEGER")
                db.execSQL("ALTER TABLE txn ADD COLUMN currency TEXT NOT NULL DEFAULT 'PKR'")
                db.execSQL("ALTER TABLE txn ADD COLUMN receiptPath TEXT")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS account (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL, bank TEXT NOT NULL, kind TEXT NOT NULL, color INTEGER NOT NULL, " +
                        "currency TEXT NOT NULL, openingMinor INTEGER NOT NULL, openingDate INTEGER NOT NULL, " +
                        "archived INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS fund (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL, kind TEXT NOT NULL, color INTEGER NOT NULL, targetMinor INTEGER, " +
                        "startMinor INTEGER NOT NULL, note TEXT, archived INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS budget (category TEXT PRIMARY KEY NOT NULL, " +
                        "limitMinor INTEGER NOT NULL, rollover INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS debt (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "person TEXT NOT NULL, direction TEXT NOT NULL, amountMinor INTEGER NOT NULL, " +
                        "date INTEGER NOT NULL, note TEXT, settledAt INTEGER, txnId INTEGER)"
                )

                // One account per bank already in the log, then link the transactions to it.
                // Colour is a fixed teal; the user can change it on the Accounts tab.
                db.execSQL(
                    "INSERT INTO account (name, bank, kind, color, currency, openingMinor, openingDate, archived) " +
                        "SELECT DISTINCT bank, bank, 'BANK', 4279203438, 'PKR', 0, 0, 0 FROM txn"
                )
                db.execSQL("UPDATE txn SET accountId = (SELECT id FROM account WHERE account.bank = txn.bank)")
            }
        }

        /** Version 2 -> 3: adds savings locks and their history. Nothing else changes. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS savings_lock (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "accountId INTEGER NOT NULL, name TEXT NOT NULL, amountMinor INTEGER NOT NULL, fundId INTEGER, " +
                        "note TEXT, createdAt INTEGER NOT NULL, autoMode TEXT NOT NULL, autoValue INTEGER NOT NULL, " +
                        "autoMinCreditMinor INTEGER NOT NULL, autoIncludeTransfers INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS lock_event (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "lockId INTEGER NOT NULL, lockName TEXT NOT NULL, deltaMinor INTEGER NOT NULL, " +
                        "at INTEGER NOT NULL, reason TEXT NOT NULL, txnId INTEGER)"
                )
            }
        }

        /** Version 3 -> 4: budget periods, recurring items, custom category styles. Nothing removed. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE budget ADD COLUMN period TEXT NOT NULL DEFAULT 'MONTHLY'")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS scheduled (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "name TEXT NOT NULL, amountMinor INTEGER NOT NULL, direction TEXT NOT NULL, category TEXT NOT NULL, " +
                        "accountId INTEGER, fundId INTEGER, frequency TEXT NOT NULL, anchorDay INTEGER NOT NULL, " +
                        "nextDue INTEGER NOT NULL, mode TEXT NOT NULL, matchKeyword TEXT, remindDaysBefore INTEGER NOT NULL, " +
                        "active INTEGER NOT NULL, lastPaidDay INTEGER, lastTxnId INTEGER, note TEXT)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS category_style (name TEXT PRIMARY KEY NOT NULL, " +
                        "iconKey TEXT NOT NULL, color INTEGER NOT NULL, hidden INTEGER NOT NULL)"
                )
            }
        }

        /**
         * Version 4 -> 5: partial debt payments, and loans kept out of spending.
         * Transactions already marked as a loan are linked to their debt, and debts already
         * marked settled get one payment for the full amount, so nothing changes for them.
         */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE txn ADD COLUMN debtId INTEGER")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS debt_payment (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "debtId INTEGER NOT NULL, amountMinor INTEGER NOT NULL, date INTEGER NOT NULL, note TEXT, txnId INTEGER)"
                )
                db.execSQL("UPDATE txn SET debtId = (SELECT debt.id FROM debt WHERE debt.txnId = txn.id) WHERE id IN (SELECT txnId FROM debt WHERE txnId IS NOT NULL)")
                db.execSQL(
                    "INSERT INTO debt_payment (debtId, amountMinor, date, note, txnId) " +
                        "SELECT id, amountMinor, settledAt, 'Settled', NULL FROM debt WHERE settledAt IS NOT NULL"
                )
            }
        }
    }
}
