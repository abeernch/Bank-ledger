package com.abeernch.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.abeernch.ledger.R
import com.abeernch.ledger.data.AppDb
import com.abeernch.ledger.data.CategoryStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Settings → Categories: create categories with an icon and colour, and hide ones you never use. */
@Composable
fun CategoriesScreen(data: AppData, onBack: () -> Unit) {
    var editing by remember { mutableStateOf<String?>(null) }   // name, or "" for new
    val ctx = LocalContext.current
    val hidden = data.categoryStyles.filter { it.hidden }.map { it.name }.toSet()
    val all = (data.categories + hidden).distinct()
    val counts = data.txns.groupingBy { it.category }.eachCount()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Categories", onBack) { CircleIconButton(R.drawable.ic_add, "New category") { editing = "" } }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = Gutter)) {
            item {
                Text(
                    "Tap a category to change its icon and colour. Hidden categories are not offered when adding, but old entries keep them.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
            items(all, key = { it }) { c ->
                val isHidden = c in hidden
                Row(Modifier.fillMaxWidth().clickable { editing = c }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CategoryIcon(c, 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c, fontWeight = FontWeight.Medium, color = if (isHidden) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                        Text(
                            "${counts[c] ?: 0} transactions" + if (Palette.isBuiltIn(c)) " · built in" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(!isHidden, { show ->
                        val st = data.categoryStyles.firstOrNull { it.name == c }
                            ?: CategoryStyle(c, "other", Palette.colorFor(c))
                        AppScope.launch(Dispatchers.IO) { AppDb.get(ctx).categoryStyles().put(st.copy(hidden = !show)) }
                    })
                }
                HorizontalDivider(color = LedgerTheme.colors.cardBorder)
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    editing?.let { name -> CategoryEditDialog(data, name.ifEmpty { null }) { editing = null } }
}

/** New category (name null) or restyle an existing one. Built-in categories keep their look. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryEditDialog(data: AppData, name: String?, onDismiss: (String?) -> Unit) {
    val ctx = LocalContext.current
    val existing = name?.let { n -> data.categoryStyles.firstOrNull { it.name == n } }
    val builtIn = name != null && Palette.isBuiltIn(name)
    var text by remember { mutableStateOf(name ?: "") }
    var icon by remember { mutableStateOf(existing?.iconKey ?: "other") }
    var color by remember { mutableStateOf(existing?.color ?: Palette.swatches[(data.categoryStyles.size + 4) % Palette.swatches.size]) }
    val taken = name == null && data.categories.any { it.equals(text.trim(), true) }

    AlertDialog(
        onDismissRequest = { onDismiss(null) },
        title = { Text(if (name == null) "New category" else name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (builtIn) {
                    Text("Built-in categories keep their icon and colour. You can hide it from the list instead.", style = MaterialTheme.typography.bodySmall)
                } else {
                    if (name == null) {
                        OutlinedTextField(
                            text, { text = it }, label = { Text("Name, e.g. Kids") }, singleLine = true,
                            isError = taken, supportingText = { if (taken) Text("That category already exists") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color(color).copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                            Icon(painterResource(Palette.iconFor(icon)), null, tint = Color(color), modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(text.ifBlank { "Preview" }, fontWeight = FontWeight.SemiBold)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((key, res) in Palette.icons) {
                            Surface(
                                onClick = { icon = key }, shape = RoundedCornerShape(10.dp),
                                color = if (key == icon) Color(color).copy(alpha = 0.18f) else LedgerTheme.colors.subtle,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(painterResource(res), key, tint = if (key == icon) Color(color) else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    SwatchRow(color) { color = it }
                }
            }
        },
        confirmButton = {
            if (!builtIn) {
                TextButton(enabled = text.isNotBlank() && !taken, onClick = {
                    val n = text.trim()
                    AppScope.launch(Dispatchers.IO) { AppDb.get(ctx).categoryStyles().put(CategoryStyle(n, icon, color, existing?.hidden ?: false)) }
                    onDismiss(n)
                }) { Text("Save") }
            }
        },
        dismissButton = { TextButton(onClick = { onDismiss(null) }) { Text(if (builtIn) "Close" else "Cancel") } }
    )
}
