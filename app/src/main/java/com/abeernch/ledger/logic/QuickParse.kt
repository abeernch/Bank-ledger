package com.abeernch.ledger.logic

import com.abeernch.ledger.category.Categorizer
import com.abeernch.ledger.parse.Channel
import com.abeernch.ledger.parse.Direction
import java.math.BigDecimal
import java.math.RoundingMode

/** One entry read from a Quick add line. */
data class QuickItem(
    val amountMinor: Long,
    val credit: Boolean,
    val description: String,     // what it was for, e.g. "Chai"
    val category: String,
    val daysAgo: Int,            // 0 today, 1 yesterday
    val accountName: String?     // an account named in the text, if any
)

/**
 * Reads short typed or spoken entries, offline, with no AI service:
 *
 *   "chai 150, careem 820, rent 35000"      -> three expenses
 *   "lunch 1.2k and petrol 5000 from meezan" -> account picked by name
 *   "+salary 250000" or "got 5000 from ali"  -> money in
 *   "groceries 3500 yesterday"               -> dated yesterday
 *
 * Entries are separated by commas, semicolons, new lines, "and", "aur", or "then".
 */
object QuickParse {

    // amount with an optional multiplier: 150, 1,500, 1.2k, 2 thousand, 3 hazar, 1.5 lakh, 2m
    private val amountRx = Regex(
        "(?<![A-Za-z0-9])(?:rs\\.?|pkr|₨)?\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)\\s*" +
            "(k|thousand|hazar|hazaar|hazār|lakh|lac|lakhs|m|million|crore)?(?![A-Za-z])\\s*(?:rs\\.?|rupees|rupay|pkr)?",
        RegexOption.IGNORE_CASE
    )

    private val splitRx = Regex("\\s*(?:[,;\\n]|\\band\\b|\\baur\\b|\\bthen\\b|\\bphir\\b)\\s*", RegexOption.IGNORE_CASE)

    private val creditWords = Regex(
        "\\b(received|got|income|salary|tankhwah|bonus|refund|earned|mila|milay|returned|cashback|profit)\\b",
        RegexOption.IGNORE_CASE
    )

    private val fillerWords = setOf(
        "rs", "pkr", "rupees", "rupay", "paid", "pay", "spent", "on", "for", "the", "a", "an", "of", "to", "at", "in",
        "ka", "ki", "ke", "say", "se", "from", "via", "with", "today", "aaj", "yesterday", "kal", "got", "received", "mila"
    )

    fun parse(
        text: String,
        rules: List<Pair<String, String>>,
        accountNames: List<String> = emptyList()
    ): List<QuickItem> {
        // "1,500" must not be split as two entries: protect commas between digits first.
        val protected = text.replace(Regex("(?<=\\d),(?=\\d{3}\\b)"), "")
        return protected.split(splitRx).mapNotNull { parseOne(it.trim(), rules, accountNames) }
    }

    private fun parseOne(segment: String, rules: List<Pair<String, String>>, accountNames: List<String>): QuickItem? {
        if (segment.isBlank()) return null
        val m = amountRx.findAll(segment).firstOrNull { it.groupValues[1].isNotBlank() } ?: return null
        val minor = toMinor(m.groupValues[1], m.groupValues[2]) ?: return null
        if (minor <= 0) return null

        var rest = segment.removeRange(m.range).trim()
        val credit = rest.startsWith("+") || segment.trimStart().startsWith("+") || creditWords.containsMatchIn(segment)
        rest = rest.trimStart('+', '-').trim()

        val lower = segment.lowercase()
        val daysAgo = when {
            Regex("\\b(yesterday|kal)\\b").containsMatchIn(lower) -> 1
            Regex("\\b(day before yesterday|parson)\\b").containsMatchIn(lower) -> 2
            else -> 0
        }

        // An account named after "from", "via" or "with", or anywhere for longer names.
        val account = accountNames
            .sortedByDescending { it.length }
            .firstOrNull { name -> name.isNotBlank() && Regex("\\b" + Regex.escape(name.lowercase()) + "\\b").containsMatchIn(lower) }
            ?: accountNames.firstOrNull { name ->
                val first = name.lowercase().split(" ").first()
                first.length >= 4 && Regex("\\b(from|via|with|se)\\s+$first\\b").containsMatchIn(lower)
            }
        if (account != null) {
            rest = rest.replace(Regex("\\b(from|via|with|se)?\\s*" + Regex.escape(account), RegexOption.IGNORE_CASE), " ")
            val first = account.split(" ").first()
            rest = rest.replace(Regex("\\b(from|via|with|se)\\s+" + Regex.escape(first) + "\\b", RegexOption.IGNORE_CASE), " ")
        }

        val words = rest.split(Regex("\\s+")).filter { it.isNotBlank() && it.lowercase().trim('.', '!', '?') !in fillerWords }
        val description = words.joinToString(" ").trim('.', ' ').ifBlank { if (credit) "Income" else "Expense" }
            .replaceFirstChar { it.uppercase() }

        val category = guessCategory(description, credit, rules)
        return QuickItem(minor, credit, description, category, daysAgo, account)
    }

    /**
     * Money in is always Income. Money out takes the first matching rule
     * (yours, then merchants, then everyday words), else Other.
     */
    fun guessCategory(description: String, credit: Boolean, rules: List<Pair<String, String>>): String {
        if (credit) return Categorizer.INCOME
        val name = description.uppercase()
        for ((k, c) in rules + Categorizer.spokenRules) {
            if (c != Categorizer.INCOME && Categorizer.matchesKeyword(name, k)) return c
        }
        return Categorizer.categorize(null, Channel.OTHER, Direction.DEBIT, emptyList())
    }

    private fun toMinor(number: String, multiplier: String): Long? = try {
        val base = BigDecimal(number.replace(",", ""))
        val factor = when (multiplier.lowercase()) {
            "k", "thousand", "hazar", "hazaar", "hazār" -> BigDecimal(1_000)
            "lakh", "lac", "lakhs" -> BigDecimal(100_000)
            "m", "million" -> BigDecimal(1_000_000)
            "crore" -> BigDecimal(10_000_000)
            else -> BigDecimal.ONE
        }
        base.multiply(factor).setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()
    } catch (e: Exception) {
        null
    }
}
