package com.example.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardCapslock
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.BorderStroke
import com.example.R
import com.example.data.AppInviteLinkStore
import com.example.data.CollaboratorStatus
import com.example.data.ItemCategory
import com.example.data.MarketCatalog
import com.example.data.MarketFiyatiClient
import com.example.data.MarketFiyatiOffer
import com.example.data.MarketFiyatiResult
import com.example.data.OnlineMarketLinks
import com.example.data.PriceSource
import com.example.data.ProductSuggestion
import com.example.data.ShoppingItem
import com.example.data.ShoppingList
import com.example.data.StoreKey
import com.example.data.SuggestionOrigin
import com.example.data.TrafficLevel
import com.example.ui.theme.StoreCarrefourColor
import com.example.ui.theme.StoreGurmarColor
import com.example.ui.theme.StoreMacroColor
import com.example.ui.theme.StoreMigrosColor
import com.example.ui.theme.StorePehlivanogluColor
import com.example.ui.theme.TrafficHighColor
import com.example.ui.theme.TrafficLowColor
import com.example.ui.theme.TrafficMediumColor
import com.example.ui.theme.TurkishLocaleList
import java.text.NumberFormat
import java.util.Locale

private val turkishLocale = Locale.forLanguageTag("tr-TR")

private val turkishTextKeyboardOptions = KeyboardOptions(
    keyboardType = KeyboardType.Text,
    capitalization = KeyboardCapitalization.Sentences,
    autoCorrectEnabled = true,
    imeAction = ImeAction.Done,
    hintLocales = TurkishLocaleList
)

private val turkishLowerChars = listOf("ş", "ı", "ğ", "ç", "ö", "ü", "i")
private val turkishUpperChars = listOf("Ş", "I", "Ğ", "Ç", "Ö", "Ü", "İ")

private fun insertTurkishChar(
    current: TextFieldValue,
    ch: String,
    maxLength: Int
): TextFieldValue {
    val text = current.text
    val start = current.selection.min.coerceIn(0, text.length)
    val end = current.selection.max.coerceIn(0, text.length)
    val updated = text.substring(0, start) + ch + text.substring(end)
    if (updated.length > maxLength) return current
    val newCursor = start + ch.length
    return TextFieldValue(
        text = updated,
        selection = TextRange(newCursor),
        composition = null
    )
}

@Composable
fun TurkishKeyboardBar(
    onInsertChar: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var uppercase by remember { mutableStateOf(false) }
    val chars = if (uppercase) turkishUpperChars else turkishLowerChars
    val shiftCd = stringResource(R.string.tr_keyboard_shift_cd)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = stringResource(R.string.tr_keyboard_label),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .widthIn(min = 48.dp)
                    .heightIn(min = 48.dp)
                    .focusProperties { canFocus = false }
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { uppercase = !uppercase }
                    .semantics { contentDescription = shiftCd }
                    .testTag("tr_key_shift")
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (uppercase) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .widthIn(min = 40.dp)
                            .height(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardCapslock,
                            contentDescription = null,
                            tint = if (uppercase) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            chars.forEach { ch ->
                val insertCd = stringResource(R.string.tr_keyboard_insert_cd, ch)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .widthIn(min = 48.dp)
                        .heightIn(min = 48.dp)
                        .focusProperties { canFocus = false }
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) { onInsertChar(ch) }
                        .semantics { contentDescription = insertCd }
                        .testTag("tr_key_$ch")
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .widthIn(min = 40.dp)
                                .height(36.dp)
                        ) {
                            Text(
                                text = ch,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

fun formatTry(amount: Double): String {
    val nf = NumberFormat.getNumberInstance(turkishLocale).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }
    return "${nf.format(amount)} ₺"
}

fun formatQty(qty: Double): String {
    return if (qty % 1.0 == 0.0) qty.toInt().toString()
    else NumberFormat.getNumberInstance(turkishLocale).apply {
        maximumFractionDigits = 2
    }.format(qty)
}

fun storeAccentColor(key: StoreKey): Color = when (key) {
    StoreKey.PEHLIVANOGLU -> StorePehlivanogluColor
    StoreKey.GURMAR -> StoreGurmarColor
    StoreKey.MIGROS -> StoreMigrosColor
    StoreKey.MACRO -> StoreMacroColor
    StoreKey.CARREFOUR -> StoreCarrefourColor
}

fun trafficColor(level: TrafficLevel): Color = when (level) {
    TrafficLevel.LOW -> TrafficLowColor
    TrafficLevel.MEDIUM -> TrafficMediumColor
    TrafficLevel.HIGH -> TrafficHighColor
}

@Composable
fun SourceBadge(source: PriceSource?, modifier: Modifier = Modifier) {
    if (source == null) return
    val bg = when (source) {
        PriceSource.MARKET_FIYATI -> MaterialTheme.colorScheme.primaryContainer
        PriceSource.MANUAL -> MaterialTheme.colorScheme.secondaryContainer
        PriceSource.AI_ESTIMATE -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val fg = when (source) {
        PriceSource.MARKET_FIYATI -> MaterialTheme.colorScheme.onPrimaryContainer
        PriceSource.MANUAL -> MaterialTheme.colorScheme.onSecondaryContainer
        PriceSource.AI_ESTIMATE -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    val icon = when (source) {
        PriceSource.MARKET_FIYATI -> Icons.Rounded.Verified
        PriceSource.MANUAL -> Icons.Rounded.CheckCircle
        PriceSource.AI_ESTIMATE -> Icons.Rounded.AutoAwesome
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(11.dp)
            )
            Text(
                text = source.label,
                style = MaterialTheme.typography.labelSmall,
                color = fg
            )
        }
    }
}

@Composable
fun TrafficPill(level: TrafficLevel, minutes: Int, modifier: Modifier = Modifier) {
    val accent = trafficColor(level)
    Surface(
        color = accent.copy(alpha = 0.14f),
        shape = CircleShape,
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = "${level.label} • $minutes dk",
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun CreateListDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(TextFieldValue("")) }
    val canConfirm = name.text.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yeni Alışveriş Listesi", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.text.length <= 80) name = it },
                    label = { Text("Liste adı") },
                    placeholder = { Text("Örn: Haftalık Pazar, Kahvaltılık") },
                    singleLine = true,
                    keyboardOptions = turkishTextKeyboardOptions,
                    keyboardActions = KeyboardActions(
                        onDone = { if (canConfirm) onConfirm(name.text.trim()) }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_list_name_input")
                )
                TurkishKeyboardBar(
                    onInsertChar = { ch -> name = insertTurkishChar(name, ch, maxLength = 80) }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.text.trim()) },
                enabled = canConfirm,
                modifier = Modifier.testTag("create_list_confirm_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun ProductSuggestionsDropdown(
    suggestions: List<ProductSuggestion>,
    isSearching: Boolean,
    query: String = "",
    isSearchingOnline: Boolean = false,
    onSearchOnline: (() -> Unit)? = null,
    onSelect: (ProductSuggestion) -> Unit,
    modifier: Modifier = Modifier
) {
    val canSearchOnline = onSearchOnline != null && query.trim().length >= 2
    if (suggestions.isEmpty() && !isSearching && !isSearchingOnline && !canSearchOnline) return

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .testTag("product_suggestions_dropdown")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.suggestions_header),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold
                )
                if (isSearching || isSearchingOnline) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp
                        )
                        Text(
                            text = if (isSearchingOnline) {
                                stringResource(R.string.suggestions_searching_online)
                            } else {
                                stringResource(R.string.suggestions_searching)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (suggestions.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    suggestions.forEachIndexed { index, suggestion ->
                        val icon = when (suggestion.origin) {
                            SuggestionOrigin.HISTORY -> Icons.Rounded.History
                            SuggestionOrigin.MARKET_FIYATI -> Icons.Rounded.Verified
                            SuggestionOrigin.ONLINE_MARKET -> Icons.Rounded.Public
                            SuggestionOrigin.CATALOG -> Icons.Rounded.Search
                        }
                        val badgeBg = when (suggestion.origin) {
                            SuggestionOrigin.HISTORY -> MaterialTheme.colorScheme.secondaryContainer
                            SuggestionOrigin.MARKET_FIYATI -> MaterialTheme.colorScheme.primaryContainer
                            SuggestionOrigin.ONLINE_MARKET -> MaterialTheme.colorScheme.tertiaryContainer
                            SuggestionOrigin.CATALOG -> MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                        val badgeFg = when (suggestion.origin) {
                            SuggestionOrigin.HISTORY -> MaterialTheme.colorScheme.onSecondaryContainer
                            SuggestionOrigin.MARKET_FIYATI -> MaterialTheme.colorScheme.onPrimaryContainer
                            SuggestionOrigin.ONLINE_MARKET -> MaterialTheme.colorScheme.onTertiaryContainer
                            SuggestionOrigin.CATALOG -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val storeKey = suggestion.sourceStoreKey

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable(role = Role.Button) { onSelect(suggestion) }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("suggestion_item_$index"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = storeKey?.let { storeAccentColor(it) } ?: badgeFg,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = suggestion.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!suggestion.subtitle.isNullOrBlank()) {
                                    Text(
                                        text = suggestion.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Surface(
                                color = badgeBg,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (storeKey != null && suggestion.origin == SuggestionOrigin.ONLINE_MARKET) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(storeAccentColor(storeKey))
                                        )
                                    }
                                    Text(
                                        text = if (suggestion.origin == SuggestionOrigin.ONLINE_MARKET && storeKey != null) {
                                            storeKey.shortName
                                        } else {
                                            suggestion.origin.label
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = badgeFg,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        if (index < suggestions.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        }
                    }
                }
            }

            if (canSearchOnline) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f))
                        .clickable(enabled = !isSearchingOnline, role = Role.Button) {
                            onSearchOnline?.invoke()
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .testTag("search_online_suggestions_button"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isSearchingOnline) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Public,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isSearchingOnline) {
                                stringResource(R.string.suggestions_searching_online)
                            } else {
                                stringResource(R.string.suggestions_search_online)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.suggestions_search_online_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddItemSheet(
    suggestions: List<ProductSuggestion>,
    isSearchingSuggestions: Boolean,
    isSearchingOnlineSuggestions: Boolean = false,
    onQueryChanged: (String) -> Unit,
    onSearchOnlineSuggestions: (String) -> Unit = {},
    onClearSuggestions: () -> Unit,
    onDismiss: () -> Unit,
    onAdd: (
        name: String,
        category: ItemCategory,
        quantity: Double,
        unit: String,
        prefilledOffers: Map<StoreKey, MarketFiyatiOffer>
    ) -> Unit
) {
    val units = listOf("adet", "kg", "L", "paket", "g", "kutu")
    val focusManager = LocalFocusManager.current
    var name by remember { mutableStateOf(TextFieldValue("")) }
    var qtyText by remember { mutableStateOf("1") }
    var selectedUnit by remember { mutableStateOf("adet") }
    var selectedCategory by remember { mutableStateOf(ItemCategory.GENEL) }
    var showSuggestions by remember { mutableStateOf(false) }
    var prefilledOffers by remember { mutableStateOf<Map<StoreKey, MarketFiyatiOffer>>(emptyMap()) }

    ModalBottomSheet(
        onDismissRequest = {
            onClearSuggestions()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Ürün Ekle", style = MaterialTheme.typography.headlineMedium)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { next ->
                        if (next.text.length <= 100) {
                            val textChanged = next.text != name.text
                            name = next
                            if (textChanged) {
                                prefilledOffers = emptyMap()
                                showSuggestions = next.text.isNotBlank()
                                onQueryChanged(next.text)
                            }
                        }
                    },
                    label = { Text("Ürün adı") },
                    placeholder = { Text("Örn: Tam Yağlı Süt, Zeytinyağı") },
                    singleLine = true,
                    keyboardOptions = turkishTextKeyboardOptions,
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_item_name_input")
                )
                TurkishKeyboardBar(
                    onInsertChar = { ch ->
                        val updated = insertTurkishChar(name, ch, maxLength = 100)
                        if (updated.text != name.text) {
                            name = updated
                            prefilledOffers = emptyMap()
                            showSuggestions = updated.text.isNotBlank()
                            onQueryChanged(updated.text)
                        }
                    }
                )
                if (showSuggestions) {
                    ProductSuggestionsDropdown(
                        suggestions = suggestions,
                        isSearching = isSearchingSuggestions,
                        query = name.text,
                        isSearchingOnline = isSearchingOnlineSuggestions,
                        onSearchOnline = { onSearchOnlineSuggestions(name.text) },
                        onSelect = { chosen ->
                            name = TextFieldValue(chosen.title, selection = TextRange(chosen.title.length))
                            selectedUnit = if (chosen.unit in units) chosen.unit else selectedUnit
                            if (chosen.category != ItemCategory.GENEL) {
                                selectedCategory = chosen.category
                            }
                            prefilledOffers = chosen.matchedStores
                            showSuggestions = false
                            onClearSuggestions()
                        }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it.replace(',', '.') },
                    label = { Text("Miktar") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .width(120.dp)
                        .testTag("add_item_qty_input")
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Birim",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        units.forEach { unit ->
                            FilterChip(
                                selected = selectedUnit == unit,
                                onClick = { selectedUnit = unit },
                                label = { Text(unit) }
                            )
                        }
                    }
                }
            }

            Column {
                Text(
                    text = "Kategori",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ItemCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.label) }
                        )
                    }
                }
            }

            val parsedQty = qtyText.toDoubleOrNull() ?: 0.0
            Button(
                onClick = {
                    onClearSuggestions()
                    onAdd(name.text.trim(), selectedCategory, parsedQty, selectedUnit, prefilledOffers)
                },
                enabled = name.text.isNotBlank() && parsedQty > 0.0,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("add_item_submit_button")
            ) {
                Text(stringResource(R.string.action_add_item))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditItemPricesSheet(
    item: ShoppingItem,
    suggestions: List<ProductSuggestion>,
    isSearchingSuggestions: Boolean,
    isSearchingOnlineSuggestions: Boolean = false,
    onQueryChanged: (String) -> Unit,
    onSearchOnlineSuggestions: (String) -> Unit = {},
    onClearSuggestions: () -> Unit,
    isFetchingMarketFiyati: Boolean,
    marketFiyatiResult: MarketFiyatiResult?,
    onFetchMarketFiyati: (name: String, unit: String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (name: String, qty: Double, unit: String, prices: Map<StoreKey, Pair<Double, PriceSource>>) -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var name by remember(item.id) {
        mutableStateOf(TextFieldValue(item.name, selection = TextRange(item.name.length)))
    }
    var qtyText by remember(item.id) { mutableStateOf(formatQty(item.quantity).replace(',', '.')) }
    var unit by remember(item.id) {
        mutableStateOf(TextFieldValue(item.unit, selection = TextRange(item.unit.length)))
    }
    var activeTurkishTarget by remember(item.id) { mutableStateOf(0) } // 0 = name, 1 = unit
    var showSuggestions by remember(item.id) { mutableStateOf(false) }

    val priceInputs = remember(item.id) {
        mutableStateMapOf<StoreKey, String>().apply {
            StoreKey.entries.forEach { store ->
                val p = item.priceFor(store)
                put(store, if (p != null) String.format(Locale.US, "%.2f", p) else "")
            }
        }
    }
    val initialStrings = remember(item.id) {
        mutableStateMapOf<StoreKey, String>().apply {
            StoreKey.entries.forEach { store ->
                val p = item.priceFor(store)
                put(store, if (p != null) String.format(Locale.US, "%.2f", p) else "")
            }
        }
    }

    // Reflect live marketfiyati.org.tr price updates when fetched while this sheet is open
    androidx.compose.runtime.LaunchedEffect(
        item.pehlivanogluPrice,
        item.gurmarPrice,
        item.migrosPrice,
        item.macroPrice,
        item.carrefourPrice
    ) {
        StoreKey.entries.forEach { store ->
            if (item.sourceFor(store) == PriceSource.MARKET_FIYATI) {
                val p = item.priceFor(store)
                if (p != null) {
                    val formatted = String.format(Locale.US, "%.2f", p)
                    priceInputs[store] = formatted
                    initialStrings[store] = formatted
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            onClearSuggestions()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Ürün & Market Fiyatları", style = MaterialTheme.typography.titleLarge)
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_item_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Ürünü sil",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }

            OutlinedTextField(
                value = name,
                onValueChange = { next ->
                    if (next.text.length <= 100) {
                        val changed = next.text != name.text
                        name = next
                        if (changed) {
                            showSuggestions = next.text.isNotBlank()
                            onQueryChanged(next.text)
                        }
                    }
                },
                label = { Text("Ürün adı") },
                singleLine = true,
                keyboardOptions = turkishTextKeyboardOptions,
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { if (it.isFocused) activeTurkishTarget = 0 }
                    .testTag("edit_item_name_input")
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it.replace(',', '.') },
                    label = { Text("Miktar") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = unit,
                    onValueChange = { if (it.text.length <= 20) unit = it },
                    label = { Text("Birim") },
                    singleLine = true,
                    keyboardOptions = turkishTextKeyboardOptions,
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .weight(1f)
                        .onFocusChanged { if (it.isFocused) activeTurkishTarget = 1 }
                        .testTag("edit_item_unit_input")
                )
            }

            TurkishKeyboardBar(
                onInsertChar = { ch ->
                    if (activeTurkishTarget == 1) {
                        unit = insertTurkishChar(unit, ch, maxLength = 20)
                    } else {
                        val updated = insertTurkishChar(name, ch, maxLength = 100)
                        if (updated.text != name.text) {
                            name = updated
                            showSuggestions = updated.text.isNotBlank()
                            onQueryChanged(updated.text)
                        }
                    }
                }
            )

            if (showSuggestions) {
                ProductSuggestionsDropdown(
                    suggestions = suggestions,
                    isSearching = isSearchingSuggestions,
                    query = name.text,
                    isSearchingOnline = isSearchingOnlineSuggestions,
                    onSearchOnline = { onSearchOnlineSuggestions(name.text) },
                    onSelect = { chosen ->
                        name = TextFieldValue(chosen.title, selection = TextRange(chosen.title.length))
                        unit = TextFieldValue(chosen.unit, selection = TextRange(chosen.unit.length))
                        showSuggestions = false
                        onClearSuggestions()
                    }
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = { onFetchMarketFiyati(name.text.ifBlank { item.name }, unit.text.ifBlank { item.unit }) },
                    enabled = !isFetchingMarketFiyati && name.text.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("fetch_marketfiyati_button")
                ) {
                    if (isFetchingMarketFiyati) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Aranıyor...")
                    } else {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("marketfiyati.org.tr'den Çek")
                    }
                }
                OutlinedButton(
                    onClick = { MarketFiyatiClient.openWebSearch(context, name.text.ifBlank { item.name }) },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("open_marketfiyati_web_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "marketfiyati.org.tr'de aç",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (marketFiyatiResult != null && marketFiyatiResult.otherChainOffers.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "marketfiyati.org.tr — Diğer Zincirler",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            marketFiyatiResult.otherChainOffers.forEach { offer ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = "${offer.marketName}: ${formatTry(offer.price)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Birim Fiyatlar (1 ${unit.text} için ₺)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Değiştirdiğiniz fiyatlar 'Manuel' olarak işaretlenir. 'Manuel' ve 'marketfiyati.org.tr' fiyatları AI yenilemesinde korunur.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            StoreKey.entries.forEach { store ->
                val branch = MarketCatalog.branchFor(store)
                val existingSource = item.sourceFor(store)
                val accent = storeAccentColor(store)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(accent)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = store.displayName,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = branch.formatLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (existingSource != null) {
                                Spacer(modifier = Modifier.height(3.dp))
                                SourceBadge(source = existingSource)
                            }
                        }
                        IconButton(
                            onClick = {
                                OnlineMarketLinks.openProductSearch(
                                    context = context,
                                    store = store,
                                    productName = name.text.ifBlank { item.name }
                                )
                            },
                            modifier = Modifier.testTag("open_online_${store.key}")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = OnlineMarketLinks.labelFor(store),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        OutlinedTextField(
                            value = priceInputs[store].orEmpty(),
                            onValueChange = { priceInputs[store] = it.replace(',', '.') },
                            label = { Text("₺") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .width(102.dp)
                                .testTag("price_input_${store.key}")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                val parsedQty = qtyText.toDoubleOrNull() ?: 0.0
                Button(
                    onClick = {
                        val updatedPrices = mutableMapOf<StoreKey, Pair<Double, PriceSource>>()
                        StoreKey.entries.forEach { store ->
                            val raw = priceInputs[store].orEmpty().trim()
                            val parsed = raw.toDoubleOrNull() ?: return@forEach
                            if (parsed < 0.0) return@forEach
                            val unchanged = raw == initialStrings[store]
                            val source = if (unchanged && item.sourceFor(store) != null) {
                                item.sourceFor(store)!!
                            } else {
                                PriceSource.MANUAL
                            }
                            updatedPrices[store] = parsed to source
                        }
                        onSave(name.text.trim(), parsedQty, unit.text.trim(), updatedPrices)
                    },
                    enabled = name.text.isNotBlank() && parsedQty > 0.0,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("save_item_prices_button")
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareListSheet(
    list: ShoppingList,
    currentUid: String,
    currentEmail: String,
    collaborators: List<CollaboratorStatus>,
    isLoadingCollaborators: Boolean,
    isSharing: Boolean,
    onInviteEmail: (String, (Boolean) -> Unit) -> Unit,
    onRemoveCollaborator: (String) -> Unit,
    onLeaveList: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val isOwner = list.isOwnedBy(currentUid)
    val canInvite = !list.isShared || isOwner
    var emailInput by remember(list.id) { mutableStateOf("") }
    val trimmedEmail = emailInput.trim()
    val emailLooksValid = trimmedEmail.contains("@") && trimmedEmail.contains(".") && !trimmedEmail.contains(" ")

    var installLinkInput by remember(list.id) { mutableStateOf(AppInviteLinkStore.loadLink(context)) }
    val inviteChooserTitle = stringResource(R.string.share_app_invite_chooser)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Group,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.share_sheet_title),
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = list.name,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(
                        if (list.isShared) R.string.share_shared_notice else R.string.share_private_notice
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }

            if (canInvite) {
                OutlinedTextField(
                    value = emailInput,
                    onValueChange = { if (it.length <= 120) emailInput = it },
                    label = { Text(stringResource(R.string.share_email_label)) },
                    placeholder = { Text(stringResource(R.string.share_email_placeholder)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Email, contentDescription = null)
                    },
                    singleLine = true,
                    enabled = !isSharing,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (emailLooksValid && !isSharing) {
                                focusManager.clearFocus()
                                onInviteEmail(trimmedEmail) { ok -> if (ok) emailInput = "" }
                            }
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("share_email_input")
                )

                Button(
                    onClick = {
                        focusManager.clearFocus()
                        onInviteEmail(trimmedEmail) { ok -> if (ok) emailInput = "" }
                    },
                    enabled = emailLooksValid && !isSharing,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("share_invite_button")
                ) {
                    if (isSharing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Paylaşılıyor...")
                    } else {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.share_invite_button))
                    }
                }
            }

            // Collaborators section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.share_collaborators_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (isLoadingCollaborators) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    }
                }

                val ownerEmailDisplay = if (list.isShared) {
                    list.ownerEmail.ifBlank { currentEmail }
                } else {
                    currentEmail
                }
                if (ownerEmailDisplay.isNotBlank()) {
                    CollaboratorRow(
                        email = ownerEmailDisplay,
                        displayName = null,
                        statusLabel = stringResource(R.string.share_status_owner),
                        isHighlighted = true,
                        onRemove = null,
                        removeTestTag = null
                    )
                }

                if (list.isShared) {
                    val displayedCollaborators = if (collaborators.isNotEmpty()) {
                        collaborators
                    } else {
                        list.sharedEmails.distinct().map { email ->
                            CollaboratorStatus(email = email, isActive = false, displayName = null)
                        }
                    }

                    displayedCollaborators.forEachIndexed { index, member ->
                        CollaboratorRow(
                            email = member.email,
                            displayName = member.displayName,
                            statusLabel = stringResource(
                                if (member.isActive) R.string.share_status_active else R.string.share_status_pending
                            ),
                            isHighlighted = member.isActive,
                            onRemove = if (isOwner && !isSharing) {
                                { onRemoveCollaborator(member.email) }
                            } else null,
                            removeTestTag = "remove_collaborator_button_$index"
                        )
                    }
                }
            }

            // Optional install link (Google Play / Google Drive APK link)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = installLinkInput,
                    onValueChange = { installLinkInput = it },
                    label = { Text(stringResource(R.string.share_install_link_label)) },
                    placeholder = { Text(stringResource(R.string.share_install_link_placeholder)) },
                    leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("share_install_link_input")
                )
                Text(
                    text = stringResource(R.string.share_install_link_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Share app invite link via WhatsApp / SMS / Mail
            OutlinedButton(
                onClick = {
                    val cleaned = installLinkInput.trim()
                    val validToSave = cleaned.isEmpty() || AppInviteLinkStore.isValidHttpsUrl(cleaned)
                    if (validToSave) {
                        AppInviteLinkStore.saveLink(context, cleaned)
                    }
                    val message = AppInviteLinkStore.buildInviteMessage(
                        context = context,
                        listName = list.name,
                        overrideLink = if (validToSave) cleaned else null
                    )
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, message)
                    }
                    try {
                        context.startActivity(Intent.createChooser(sendIntent, inviteChooserTitle))
                    } catch (_: Exception) {
                    }
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("share_app_invite_button")
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.share_app_invite_button))
            }

            if (list.isShared && !isOwner) {
                OutlinedButton(
                    onClick = onLeaveList,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("leave_shared_list_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ExitToApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.share_leave_button),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun CollaboratorRow(
    email: String,
    displayName: String?,
    statusLabel: String,
    isHighlighted: Boolean,
    onRemove: (() -> Unit)?,
    removeTestTag: String?
) {
    val removeCd = stringResource(R.string.share_remove_collaborator_cd, email)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = if (onRemove != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName?.takeIf { it.isNotBlank() } ?: email,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!displayName.isNullOrBlank()) {
                    Text(
                        text = email,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (isHighlighted) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isHighlighted) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
            if (onRemove != null) {
                IconButton(
                    onClick = onRemove,
                    modifier = if (removeTestTag != null) Modifier.testTag(removeTestTag) else Modifier
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = removeCd,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun GuestSharePromptDialog(
    listName: String,
    onSignInClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val inviteText = AppInviteLinkStore.buildInviteMessage(context, listName)
    val chooserTitle = stringResource(R.string.share_app_invite_chooser)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Group,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.guest_share_dialog_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.guest_share_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, inviteText)
                        }
                        try {
                            context.startActivity(Intent.createChooser(sendIntent, chooserTitle))
                        } catch (_: Exception) {
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("guest_share_app_invite_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.share_app_invite_button))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSignInClick,
                modifier = Modifier.testTag("guest_prompt_sign_in_button")
            ) {
                Text(stringResource(R.string.auth_sign_in_google))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}


