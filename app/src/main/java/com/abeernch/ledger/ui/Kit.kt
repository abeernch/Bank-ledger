package com.abeernch.ledger.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.abeernch.ledger.R
import com.abeernch.ledger.data.Txn

/**
 * App-wide scope for saving data. Sheets close right after a tap, which would cancel a
 * scope tied to the sheet before the save finished; this one lives as long as the app.
 */
val AppScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)

@Composable
fun rememberAppScope(): kotlinx.coroutines.CoroutineScope = AppScope

/** Shows a short message at the bottom, with an optional action such as Undo. Provided by MainActivity. */
fun interface Snack {
    fun show(message: String, action: String?, onAction: (() -> Unit)?)
}

val LocalSnack = staticCompositionLocalOf<Snack> { Snack { _, _, _ -> } }

/** Pill-shaped segmented control, e.g. Out | In | Transfer. */
@Composable
fun Segmented(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val c = LedgerTheme.colors
    Row(
        modifier.clip(RoundedCornerShape(22.dp)).background(c.subtle).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .background(if (on) c.card else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label, style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Amount that counts up to its value when it changes. Shows the exact value when settled. */
@Composable
fun AnimatedMoney(minor: Long, color: Color, currency: String = "PKR") {
    val anim by animateFloatAsState(minor / 100f, tween(600), label = "money")
    val shown = if (kotlin.math.abs(anim - minor / 100f) < 1f) minor else (anim * 100).toLong()
    BigMoney(shown, color, currency)
}

/** Ring chart of spending by category. [slices] are (category, amount). */
@Composable
fun Donut(slices: List<Pair<String, Long>>, size: Dp = 132.dp, center: @Composable () -> Unit = {}) {
    val total = slices.sumOf { it.second }.toFloat()
    val track = LedgerTheme.colors.subtle
    val colors = slices.map { Palette.category(it.first).color }
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = this.size.minDimension * 0.13f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            val topLeft = Offset(stroke / 2, stroke / 2)
            drawArc(track, 0f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
            if (total > 0f) {
                var start = -90f
                val gap = if (slices.size > 1) 2f else 0f
                slices.forEachIndexed { i, (_, v) ->
                    val sweep = v / total * 360f
                    if (sweep > gap) drawArc(colors[i], start + gap / 2, sweep - gap, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
                    start += sweep
                }
            }
        }
        center()
    }
}

/** Category grid in a bottom sheet: tap an icon to pick. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategorySheet(
    title: String,
    categories: List<String>,
    current: String?,
    onDismiss: () -> Unit,
    onNew: (() -> Unit)? = null,
    onPick: (String) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (onNew != null) TextButton(onClick = onNew) { Text("+ New") }
            }
            Spacer(Modifier.height(8.dp))
            CategoryGrid(categories, current, columns = 4, onPick = onPick)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun CategoryGrid(categories: List<String>, current: String?, columns: Int = 4, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    LazyVerticalGrid(
        GridCells.Fixed(columns), modifier.fillMaxWidth().height(((categories.size + columns - 1) / columns * 92).coerceAtMost(460).dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        items(categories) { c -> CategoryCell(c, c == current) { onPick(c) } }
    }
}

@Composable
fun CategoryCell(name: String, selected: Boolean, onClick: () -> Unit) {
    val s = Palette.category(name)
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)
            .background(if (selected) s.color.copy(alpha = 0.12f) else Color.Transparent)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                .background(if (selected) s.color else s.color.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(s.icon), null, tint = if (selected) Color.White else s.color, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            name, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}

/** A transaction row that can be swiped left to delete. [onDelete] should offer Undo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeTxnRow(t: Txn, data: AppData, onClick: () -> Unit, onDelete: (Txn) -> Unit, showDivider: Boolean = true) {
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        if (v == SwipeToDismissBoxValue.EndToStart) { onDelete(t); true } else false
    })
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Row(
                Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.error.copy(alpha = 0.12f)).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Delete", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Icon(painterResource(R.drawable.ic_delete), null, tint = MaterialTheme.colorScheme.error)
            }
        }
    ) {
        Box(Modifier.background(LedgerTheme.colors.card)) { TxnRow(t, data, onClick, showDivider) }
    }
}

/** Big round action tile used in the Add menu. */
@Composable
fun ActionTile(icon: Int, title: String, subtitle: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    LedgerCard(modifier, onClick = onClick, padding = 16.dp) {
        TintedIcon(icon, color, 44.dp)
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
