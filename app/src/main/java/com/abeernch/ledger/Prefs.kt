package com.abeernch.ledger

import android.content.Context
import android.content.SharedPreferences

/** Small settings kept outside the database. */
class Prefs(context: Context) {

    private val p: SharedPreferences = context.getSharedPreferences("ledger", Context.MODE_PRIVATE)

    var rulesSeeded: Boolean
        get() = p.getBoolean("rules_seeded", false)
        set(v) = p.edit().putBoolean("rules_seeded", v).apply()

    var historyImported: Boolean
        get() = p.getBoolean("history_imported", false)
        set(v) = p.edit().putBoolean("history_imported", v).apply()

    /** SYSTEM, LIGHT or DARK */
    var theme: String
        get() = p.getString("theme", "SYSTEM") ?: "SYSTEM"
        set(v) = p.edit().putString("theme", v).apply()

    var appLock: Boolean
        get() = p.getBoolean("app_lock", false)
        set(v) = p.edit().putBoolean("app_lock", v).apply()

    /** Your name as banks write it. Payments to this name are own transfers. */
    var myName: String
        get() = p.getString("my_name", "") ?: ""
        set(v) = p.edit().putString("my_name", v.trim()).apply()

    var budgetAlerts: Boolean
        get() = p.getBoolean("budget_alerts", true)
        set(v) = p.edit().putBoolean("budget_alerts", v).apply()

    var billReminders: Boolean
        get() = p.getBoolean("bill_reminders", true)
        set(v) = p.edit().putBoolean("bill_reminders", v).apply()

    /** CALM, COACH or STRICT. See logic/Voice.kt. */
    var voice: String
        get() = p.getString("voice", "CALM") ?: "CALM"
        set(v) = p.edit().putString("voice", v).apply()

    /** Evening "today you spent" notification. */
    var dailySummary: Boolean
        get() = p.getBoolean("daily_summary", false)
        set(v) = p.edit().putBoolean("daily_summary", v).apply()

    /** First-run setup finished (or skipped). */
    var onboarded: Boolean
        get() = p.getBoolean("onboarded", false)
        set(v) = p.edit().putBoolean("onboarded", v).apply()

    /** Account picked last time in the add screen, so it is preselected next time. */
    var lastAccountId: Long
        get() = p.getLong("last_account", -1L)
        set(v) = p.edit().putLong("last_account", v).apply()

    /** Remembers which alerts were already shown, e.g. "Food|2026-10|80". */
    fun alertShown(key: String): Boolean = p.getBoolean("alert:$key", false)

    fun markAlertShown(key: String) = p.edit().putBoolean("alert:$key", true).apply()

    fun clearAlert(key: String) = p.edit().remove("alert:$key").apply()

    // ---- Ledger PIN, guards changes to savings locks ----
    // Only a salted SHA-256 hash is stored, never the PIN itself.

    val hasPin: Boolean get() = p.contains("pin_hash")

    fun setPin(pin: String) {
        val salt = java.util.UUID.randomUUID().toString()
        p.edit().putString("pin_salt", salt).putString("pin_hash", hash(salt, pin)).apply()
    }

    fun checkPin(pin: String): Boolean {
        val salt = p.getString("pin_salt", null) ?: return false
        return hash(salt, pin) == p.getString("pin_hash", null)
    }

    private fun hash(salt: String, pin: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest((salt + pin).toByteArray())
            .joinToString("") { "%02x".format(it) }
}
