package com.abeernch.ledger.logic

import com.abeernch.ledger.parse.TextUtil
import java.time.LocalDate

/** What could be read off a receipt photo. Any field may be missing. */
data class ReceiptInfo(val totalMinor: Long?, val merchant: String?, val date: LocalDate?)

/**
 * Turns the text lines found on a receipt (by the phone's on-device text reader)
 * into a total, a shop name and a date.
 *
 * Total: the amount on the most specific "total" line (Grand total > Net total > Total > Amount due),
 * ignoring Sub total. If no such line, the largest amount with paisa on the receipt.
 */
object ReceiptText {

    private val amountRx = Regex("(?<![0-9.,])([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(\\.[0-9]{1,2})?(?![0-9])")

    // Higher rank wins
    private val totalLabels = listOf(
        Regex("grand\\s*total|total\\s*payable|net\\s*payable|amount\\s*payable", RegexOption.IGNORE_CASE) to 4,
        Regex("net\\s*(total|amount)|bill\\s*amount|amount\\s*due|total\\s*due", RegexOption.IGNORE_CASE) to 3,
        Regex("\\btotal\\b|\\btotal\\s*amount|\\bamount\\b|\\bpayable\\b", RegexOption.IGNORE_CASE) to 2
    )
    private val notTotal = Regex("sub\\s*-?\\s*total|total\\s*items|total\\s*qty|quantity|items?\\s*:|discount|tax\\b|gst|change|tendered|cash\\s*paid|saving", RegexOption.IGNORE_CASE)

    private val headerNoise = Regex(
        "receipt|invoice|tax|ntn|strn|gst|tel|phone|ph\\b|www\\.|http|@|address|cashier|order|table|date|time|bill\\s*no|pos|welcome|thank",
        RegexOption.IGNORE_CASE
    )

    private val dateRx = Regex("\\b(\\d{1,2}[-/.](?:\\d{1,2}|[A-Za-z]{3})[-/.]\\d{2,4})\\b")

    fun parse(lines: List<String>): ReceiptInfo {
        val clean = lines.map { it.trim() }.filter { it.isNotBlank() }
        return ReceiptInfo(total(clean), merchant(clean), date(clean))
    }

    private fun amountsIn(line: String): List<Long> =
        amountRx.findAll(line).mapNotNull { m ->
            val whole = m.groupValues[1]
            if (whole.replace(",", "").length > 9) return@mapNotNull null   // phone numbers, IDs
            TextUtil.toMinor(whole + m.groupValues[2])
        }.toList()

    private fun total(lines: List<String>): Long? {
        var best: Pair<Int, Long>? = null
        lines.forEachIndexed { i, line ->
            if (notTotal.containsMatchIn(line)) return@forEachIndexed
            val rank = totalLabels.firstOrNull { it.first.containsMatchIn(line) }?.second ?: return@forEachIndexed
            // The amount is on the same line, or the receipt prints it on the next line.
            val amount = amountsIn(line).maxOrNull() ?: lines.getOrNull(i + 1)?.let { amountsIn(it).maxOrNull() }
            if (amount != null && amount > 0 && (best == null || rank > best!!.first || (rank == best!!.first && amount > best!!.second))) {
                best = rank to amount
            }
        }
        best?.let { return it.second }
        // No total line: the largest amount written with paisa, e.g. "1,250.00".
        return lines.flatMap { l -> Regex("[0-9][0-9,]*\\.[0-9]{2}").findAll(l).mapNotNull { TextUtil.toMinor(it.value) }.toList() }.maxOrNull()
    }

    /** The shop name is usually the first real line at the top. */
    private fun merchant(lines: List<String>): String? =
        lines.take(6).firstOrNull { l ->
            l.count { it.isLetter() } >= 3 && !headerNoise.containsMatchIn(l) && amountsIn(l).isEmpty()
        }?.take(40)

    private fun date(lines: List<String>): LocalDate? {
        for (l in lines) {
            val d = dateRx.find(l)?.groupValues?.get(1) ?: continue
            TextUtil.parseDate(d.replace('.', '-'))?.let { return it }
            TextUtil.parseDate(d.replace('.', '/').replace('-', '/'))?.let { return it }
        }
        return null
    }
}
