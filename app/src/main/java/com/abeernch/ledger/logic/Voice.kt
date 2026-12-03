package com.abeernch.ledger.logic

/**
 * How Ledger talks in notifications. Chosen in Settings.
 *  CALM:   plain facts.
 *  COACH:  encouraging, with a nudge.
 *  STRICT: "Strict Ammi". Firm, a little dramatic, always caring.
 * [m] formats an amount, e.g. "PKR 2,291".
 */
object Voice {

    val all = listOf("CALM", "COACH", "STRICT")

    fun name(v: String) = when (v) {
        "COACH" -> "Coach"
        "STRICT" -> "Strict Ammi"
        else -> "Calm"
    }

    fun sample(v: String) = when (v) {
        "COACH" -> "\"Food is at 80%. You've got this, 3,000 to go for 9 days.\""
        "STRICT" -> "\"Beta, Food is already at 80%. Ghar mein khana nahi hai kya?\""
        else -> "\"Food budget at 80%. PKR 3,000 left this month.\""
    }

    data class Msg(val title: String, val text: String)

    fun budget80(v: String, category: String, left: String, period: String) = when (v) {
        "COACH" -> Msg("$category at 80%", "Nice pace so far. $left left for the $period. Small choices now keep you on track.")
        "STRICT" -> Msg("$category at 80%. Beta, careful!", "Only $left left for the whole $period. Paisay darakhton pe nahi lagtay.")
        else -> Msg("$category budget at 80%", "$left left for the $period.")
    }

    fun budget100(v: String, category: String, over: String, period: String) = when (v) {
        "COACH" -> Msg("$category budget reached", "You've used it all for this $period. Over by $over. Let's hold here and reset next $period.")
        "STRICT" -> Msg("$category budget khatam!", "Over by $over this $period. Ab bas. No more $category until next $period, samjhe?")
        else -> Msg("$category budget used up", "Over by $over this $period.")
    }

    fun dip(v: String, account: String, below: String) = when (v) {
        "COACH" -> Msg("Savings dipped in $account", "$below came out of locked savings. Top it up when you can, you'll thank yourself later.")
        "STRICT" -> Msg("Savings ko haath lagaya?!", "$account is $below into your locked savings. Wapas rakho, abhi.")
        else -> Msg("You dipped into locked savings", "$account is $below below its locked amount.")
    }

    fun billSoon(v: String, name: String, amount: String, whenText: String) = when (v) {
        "COACH" -> Msg("$name due $whenText", "About $amount. Paying on time keeps things smooth.")
        "STRICT" -> Msg("$name due $whenText!", "$amount. Late fee doge kya? Pay it on time.")
        else -> Msg("$name due $whenText", "Usually about $amount.")
    }

    fun autoRecorded(v: String, name: String, amount: String) = when (v) {
        "STRICT" -> Msg("$name recorded", "$amount logged for $name. I'm keeping count, beta.")
        else -> Msg("$name recorded", "$amount logged automatically.")
    }

    /** Evening summary. [allowance] is the safe daily amount from budgets, if any. */
    fun daily(v: String, spent: String, spentMinor: Long, allowanceMinor: Long?, allowance: String?): Msg {
        val over = allowanceMinor != null && allowanceMinor > 0 && spentMinor > allowanceMinor
        return when (v) {
            "COACH" -> Msg(
                "Today: $spent",
                if (spentMinor == 0L) "A no-spend day. Great work." else if (over) "A bit above your $allowance daily pace. Tomorrow's a fresh start." else "Within your pace${allowance?.let { " of $it" } ?: ""}. Keep it up."
            )
            "STRICT" -> Msg(
                "Aaj ka hisaab: $spent",
                if (spentMinor == 0L) "Zero spending today. Shabash! Proud of you." else if (over) "More than $allowance a day? Kal se dhyan rakhna." else "Theek hai, within limits today."
            )
            else -> Msg("Today you spent $spent", if (allowance != null) "Your daily pace is $allowance." else "Tap to see the details.")
        }
    }
}
