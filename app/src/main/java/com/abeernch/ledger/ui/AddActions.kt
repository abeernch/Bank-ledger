package com.abeernch.ledger.ui

import android.content.Context
import android.net.Uri
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.Txn
import com.abeernch.ledger.ingest.Ingest
import com.abeernch.ledger.logic.CsvImport
import com.abeernch.ledger.logic.QuickItem
import com.abeernch.ledger.logic.ReceiptInfo
import com.abeernch.ledger.logic.ReceiptText
import com.abeernch.ledger.widget.SpendWidget
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.coroutines.resume

/** Quick add, receipt scanning and CSV import. Call from Dispatchers.IO. */
object AddActions {

    /** Saves Quick add entries. Returns the new ids, for Undo. */
    suspend fun saveQuick(ctx: Context, items: List<QuickItem>, data: AppData, defaultAccountId: Long): List<Long> {
        val ids = mutableListOf<Long>()
        for (q in items) {
            val accountId = q.accountName?.let { n -> data.accounts.firstOrNull { it.name == n }?.id } ?: defaultAccountId
            val day = LocalDate.now().minusDays(q.daysAgo.toLong())
            val time = if (q.daysAgo == 0) LocalTime.now() else LocalTime.NOON
            ids += Actions.addManual(
                ctx,
                Actions.Entry(
                    amountMinor = q.amountMinor, credit = q.credit, accountId = accountId, category = q.category,
                    counterparty = q.description, timestamp = day.atTime(time).atZone(Format.zone).toInstant().toEpochMilli(),
                    note = null, fundId = null
                )
            )
        }
        return ids
    }

    /** Copies a receipt photo into app storage. Returns its path. */
    fun keepReceipt(ctx: Context, uri: Uri): String {
        val dir = File(ctx.filesDir, "receipts").apply { mkdirs() }
        val file = File(dir, "scan-${System.currentTimeMillis()}.jpg")
        ctx.contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { input.copyTo(it) } }
        return file.absolutePath
    }

    /**
     * Reads a receipt with the phone's on-device text reader (no internet).
     * Text on the same printed row is joined left to right, so "Grand Total ..... 1,415.20" stays one line.
     */
    suspend fun readReceipt(ctx: Context, uri: Uri): ReceiptInfo {
        val image = InputImage.fromFilePath(ctx, uri)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val text: Text = suspendCancellableCoroutine<Text?> { cont ->
            recognizer.process(image)
                .addOnSuccessListener { cont.resume(it) }
                .addOnFailureListener { cont.resume(null) }
        } ?: return ReceiptInfo(null, null, null)
        recognizer.close()

        data class L(val text: String, val cx: Float, val cy: Float, val h: Float)
        val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { l ->
            val b = l.boundingBox ?: return@mapNotNull null
            L(l.text, b.exactCenterX(), b.exactCenterY(), b.height().toFloat())
        }.sortedBy { it.cy }

        val rows = mutableListOf<MutableList<L>>()
        for (l in lines) {
            val row = rows.lastOrNull()
            if (row != null && kotlin.math.abs(row.map { it.cy }.average().toFloat() - l.cy) < 0.6f * maxOf(l.h, row.first().h)) row.add(l)
            else rows.add(mutableListOf(l))
        }
        return ReceiptText.parse(rows.map { r -> r.sortedBy { it.cx }.joinToString("   ") { it.text } })
    }

    data class ImportSummary(val added: Int, val duplicates: Int, val skipped: Int)

    /**
     * Imports rows from another app's CSV into [accountId] (or into the account named in the file
     * when one with that name exists). Rows already imported are skipped, so running it twice is safe.
     */
    suspend fun importCsv(ctx: Context, uri: Uri, accountId: Long, data: AppData): ImportSummary {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return ImportSummary(0, 0, 0)
        val parsed = CsvImport.parse(text, Format.zone)
        val db = AppDb.get(ctx)
        var added = 0
        var dupes = 0
        for (r in parsed.rows) {
            val acc = r.account?.let { n -> data.accounts.firstOrNull { it.name.equals(n, true) } } ?: data.account(accountId)
            val category = r.category?.let { c -> data.categories.firstOrNull { it.equals(c, true) } ?: Format.title(c) }
                ?: com.abeernch.ledger.logic.QuickParse.guessCategory(r.description ?: "", r.credit, data.rules.map { it.keyword to it.category })
            val hash = Ingest.sha1("csv|${r.timestamp}|${r.amountMinor}|${r.credit}|${r.description}|${r.note}")
            val t = Txn(
                timestamp = r.timestamp, receivedAt = System.currentTimeMillis(), bank = acc?.name ?: "Imported",
                direction = if (r.credit) "CREDIT" else "DEBIT", channel = "OTHER", amountMinor = r.amountMinor,
                counterparty = r.description?.let { Format.title(it) }, location = null, accountTail = null, balanceMinor = null,
                feeMinor = null, reference = null, category = category, source = "IMPORT", senderKey = "csv",
                isGeneric = false, rawText = "", hash = hash, accountId = acc?.id, note = r.note,
                currency = acc?.currency ?: "PKR"
            )
            if (db.txns().insert(t) > 0) added++ else dupes++
        }
        SpendWidget.refresh(ctx)
        return ImportSummary(added, dupes, parsed.skipped)
    }
}
