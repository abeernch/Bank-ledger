package com.abeernch.ledger.logic

import com.abeernch.ledger.parse.TextUtil
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One transaction read from someone else's CSV export. */
data class ImportRow(
    val timestamp: Long,
    val amountMinor: Long,
    val credit: Boolean,
    val description: String?,
    val category: String?,
    val account: String?,
    val note: String?
)

data class ImportResult(val rows: List<ImportRow>, val skipped: Int, val columns: Map<String, String>)

/**
 * Reads CSV files from other money apps (Rolly, Wallet, Money Manager, bank statements, Ledger itself).
 * Columns are found by their header names. Amounts can be signed (-450),
 * come with a Type column (Expense/Income, Debit/Credit), or sit in separate Debit and Credit columns.
 */
object CsvImport {

    private val headerNames = mapOf(
        "date" to listOf("date", "transaction date", "txn date", "posting date", "value date", "datetime", "created", "day"),
        "time" to listOf("time"),
        "amount" to listOf("amount", "amount (pkr)", "value", "sum", "price", "total", "amt"),
        "debit" to listOf("debit", "withdrawal", "withdrawals", "money out", "paid out", "dr"),
        "credit" to listOf("credit", "deposit", "deposits", "money in", "paid in", "cr"),
        "type" to listOf("type", "transaction type", "income/expense", "kind", "direction", "flow"),
        "description" to listOf("description", "counterparty", "payee", "merchant", "title", "name", "details", "narration", "particulars", "memo"),
        "category" to listOf("category", "categories", "subcategory"),
        "account" to listOf("account", "wallet", "account name", "bank"),
        "note" to listOf("note", "notes", "comment", "remarks")
    )

    fun parse(text: String, zone: ZoneId): ImportResult {
        val clean = text.removePrefix("﻿")
        val firstLine = clean.lineSequence().firstOrNull() ?: return ImportResult(emptyList(), 0, emptyMap())
        val delimiter = listOf(',', ';', '\t').maxBy { d -> firstLine.count { it == d } }
        val records = records(clean, delimiter)
        if (records.size < 2) return ImportResult(emptyList(), 0, emptyMap())

        val header = records.first().map { it.trim().lowercase() }
        val col = mutableMapOf<String, Int>()
        for ((key, names) in headerNames) {
            val i = header.indexOfFirst { it in names }.takeIf { it >= 0 }
                ?: header.indexOfFirst { h -> names.any { n -> n.length > 3 && h.contains(n) } }.takeIf { it >= 0 }
            if (i != null && i !in col.values) col[key] = i
        }
        val usable = col.containsKey("date") && (col.containsKey("amount") || col.containsKey("debit") || col.containsKey("credit"))
        if (!usable) return ImportResult(emptyList(), records.size - 1, col.mapValues { header[it.value] })

        val signedFile = col["amount"]?.let { i -> records.drop(1).any { it.getOrNull(i)?.trim()?.startsWith("-") == true } } ?: false
        var skipped = 0
        val rows = records.drop(1).mapNotNull { r ->
            fun get(k: String) = col[k]?.let { r.getOrNull(it)?.trim() }?.takeIf { it.isNotEmpty() }
            val row = toRow(::get, zone, signedFile)
            if (row == null) skipped++
            row
        }
        return ImportResult(rows, skipped, col.mapValues { header[it.value] })
    }

    private fun toRow(get: (String) -> String?, zone: ZoneId, signedFile: Boolean): ImportRow? {
        val date = get("date")?.let { parseDate(it) } ?: return null
        val time = get("time")?.let { parseTime(it) } ?: date.second ?: LocalTime.NOON
        val ts = date.first.atTime(time).atZone(zone).toInstant().toEpochMilli()

        val (minor, credit) = amount(get, signedFile) ?: return null
        if (minor == 0L) return null
        return ImportRow(ts, minor, credit, get("description"), get("category"), get("account"), get("note"))
    }

    /**
     * Amount and direction from whichever columns the file has.
     * With a Type column, its word decides. Without one: if the file uses minus signs anywhere,
     * positive means money in; otherwise every row is money out unless marked "+" or "CR".
     */
    private fun amount(get: (String) -> String?, signedFile: Boolean): Pair<Long, Boolean>? {
        val debit = get("debit")?.let { money(it) }?.takeIf { it != 0L }
        val credit = get("credit")?.let { money(it) }?.takeIf { it != 0L }
        if (debit != null) return kotlin.math.abs(debit) to false
        if (credit != null) return kotlin.math.abs(credit) to true

        val raw = get("amount") ?: return null
        val signed = money(raw) ?: return null
        val type = get("type")?.lowercase()
        val isCredit = when {
            type != null -> Regex("income|credit|deposit|\\bin\\b|received|\\bcr\\b|refund").containsMatchIn(type)
            raw.trim().startsWith("+") || raw.trim().endsWith("CR", true) -> true
            signedFile -> signed > 0
            else -> false
        }
        return kotlin.math.abs(signed) to isCredit
    }

    /** "1,250.50", "-450", "(450)", "Rs 450", "450 DR" -> minor units with sign. */
    fun money(s: String): Long? {
        var t = s.trim()
        val negative = t.startsWith("-") || (t.startsWith("(") && t.endsWith(")")) || t.endsWith("DR", true)
        t = t.replace(Regex("[^0-9.,]"), "")
        // "1.250,50" (European) -> "1250.50"
        if (Regex("^[0-9.]+,[0-9]{1,2}$").matches(t)) t = t.replace(".", "").replace(',', '.')
        val v = TextUtil.toMinor(t) ?: return null
        return if (negative) -v else v
    }

    private val dateTimeFormats = listOf(
        "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd'T'HH:mm:ss", "yyyy/MM/dd HH:mm",
        "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm", "dd-MM-yyyy HH:mm", "d MMM yyyy HH:mm", "MMM d, yyyy h:mm a"
    ).map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    private val dateFormats = listOf(
        "yyyy-MM-dd", "yyyy/MM/dd", "dd/MM/yyyy", "dd-MM-yyyy", "dd.MM.yyyy", "d/M/yyyy", "d-M-yyyy",
        "d MMM yyyy", "dd MMM yyyy", "d-MMM-yyyy", "dd-MMM-yy", "MMM d, yyyy", "MMMM d, yyyy", "d/M/yy"
    ).map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    /** Day-first, as used in Pakistan. US month-first dates are used only when the day-first reading is impossible. */
    fun parseDate(s: String): Pair<LocalDate, LocalTime?>? {
        val t = s.trim().replace(Regex("\\s+"), " ").replace(Regex("(?i)(\\d)(st|nd|rd|th)\\b"), "$1")
        for (f in dateTimeFormats) {
            try { return LocalDateTime.parse(t, f).let { it.toLocalDate() to it.toLocalTime() } } catch (e: Exception) { }
        }
        val datePart = t.substringBefore(' ').takeIf { Regex("^[0-9]").containsMatchIn(t) && !t.contains(Regex("[A-Za-z]")) } ?: t
        for (f in dateFormats) {
            try { return LocalDate.parse(datePart, f) to null } catch (e: Exception) { }
        }
        // Month-first fallback: 12/31/2026
        try { return LocalDate.parse(datePart, DateTimeFormatter.ofPattern("M/d/yyyy", Locale.ENGLISH)) to null } catch (e: Exception) { }
        return null
    }

    private fun parseTime(s: String): LocalTime? = TextUtil.parseTime(s.trim())

    /** Splits CSV text into records, honouring quotes and line breaks inside quotes. */
    fun records(text: String, delimiter: Char): List<List<String>> {
        val out = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == delimiter -> { row.add(cell.toString()); cell.clear() }
                !quoted && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row.add(cell.toString()); cell.clear()
                    if (row.any { it.isNotBlank() }) out.add(row)
                    row = mutableListOf()
                }
                else -> cell.append(c)
            }
            i++
        }
        row.add(cell.toString())
        if (row.any { it.isNotBlank() }) out.add(row)
        return out
    }
}
