package com.example.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ActiveLocationState
import com.example.data.AppInviteLinkStore
import com.example.data.FuelType
import com.example.data.MarketCatalog
import com.example.data.PriceHistoryEntry
import com.example.data.PriceSource
import com.example.data.StoreKey
import com.example.data.TrafficEngine
import com.example.data.UiState
import com.example.data.VehicleSettings
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun SettingsScreen(
    isGuestMode: Boolean = false,
    userDisplayName: String?,
    userEmail: String?,
    settings: VehicleSettings,
    locationState: ActiveLocationState = ActiveLocationState(),
    historyState: UiState<List<PriceHistoryEntry>>,
    isMutating: Boolean,
    onSaveVehicleSettings: (FuelType, Double, Double) -> Unit,
    onDeleteHistoryEntry: (PriceHistoryEntry) -> Unit,
    onSignInRequest: () -> Unit = {},
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var fuelType by remember(settings.fuelType) {
        mutableStateOf(FuelType.fromKey(settings.fuelType))
    }
    var consumptionText by remember(settings.consumptionPer100Km) {
        mutableStateOf(String.format(Locale.US, "%.1f", settings.consumptionPer100Km))
    }
    var priceText by remember(settings.fuelPricePerUnit) {
        mutableStateOf(String.format(Locale.US, "%.2f", settings.fuelPricePerUnit))
    }

    val history = (historyState as? UiState.Success)?.data.orEmpty()
    val dateFmt = remember { SimpleDateFormat("d MMM HH:mm", Locale("tr", "TR")) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "Ayarlar & Fiyat Geçmişi",
                style = MaterialTheme.typography.headlineLarge
            )
        }

        // Account Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AccountCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isGuestMode) {
                                stringResource(R.string.guest_mode_title)
                            } else {
                                userDisplayName?.takeIf { it.isNotBlank() } ?: "Google Hesabı"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (isGuestMode) {
                                stringResource(R.string.guest_mode_subtitle)
                            } else {
                                userEmail.orEmpty()
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (isGuestMode) {
                        Button(
                            onClick = onSignInRequest,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("settings_sign_in_button")
                        ) {
                            Text("Giriş Yap")
                        }
                    } else {
                        OutlinedButton(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Logout,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.action_sign_out))
                        }
                    }
                }
            }
        }

        // Invite spouse / Share app card
        item {
            val chooserTitle = stringResource(R.string.share_app_invite_chooser)
            val savedMsg = stringResource(R.string.share_install_link_saved)
            val errorMsg = stringResource(R.string.share_install_link_error)
            var installLinkInput by remember(context) { mutableStateOf(AppInviteLinkStore.loadLink(context)) }
            var linkFeedback by remember { mutableStateOf<String?>(null) }
            var linkIsError by remember { mutableStateOf(false) }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.settings_invite_card_title),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Text(
                        text = stringResource(R.string.settings_invite_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = installLinkInput,
                        onValueChange = {
                            installLinkInput = it
                            linkFeedback = null
                        },
                        label = { Text(stringResource(R.string.share_install_link_label)) },
                        placeholder = { Text(stringResource(R.string.share_install_link_placeholder)) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Link, contentDescription = null)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        isError = linkIsError && linkFeedback != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_install_link_input")
                    )
                    Text(
                        text = linkFeedback ?: stringResource(R.string.share_install_link_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (linkIsError && linkFeedback != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                AppInviteLinkStore.saveLink(context, installLinkInput).fold(
                                    onSuccess = {
                                        linkIsError = false
                                        linkFeedback = savedMsg
                                    },
                                    onFailure = {
                                        linkIsError = true
                                        linkFeedback = errorMsg
                                    }
                                )
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("settings_save_install_link_button")
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                        Button(
                            onClick = {
                                val cleaned = installLinkInput.trim()
                                val validToSave = cleaned.isEmpty() || AppInviteLinkStore.isValidHttpsUrl(cleaned)
                                if (validToSave) {
                                    AppInviteLinkStore.saveLink(context, cleaned)
                                }
                                val message = AppInviteLinkStore.buildInviteMessage(
                                    context = context,
                                    listName = "Haftalık Market",
                                    overrideLink = if (validToSave) cleaned else null
                                )
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, message)
                                }
                                try {
                                    context.startActivity(Intent.createChooser(sendIntent, chooserTitle))
                                } catch (_: Exception) {
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("settings_share_app_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.share_app_invite_button))
                        }
                    }
                }
            }
        }

        // Vehicle & Fuel Card
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocalGasStation,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Araç & Yakıt Profili", style = MaterialTheme.typography.titleMedium)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FuelType.entries.forEach { ft ->
                            FilterChip(
                                selected = fuelType == ft,
                                onClick = {
                                    fuelType = ft
                                    consumptionText = String.format(Locale.US, "%.1f", ft.defaultConsumption)
                                    priceText = String.format(Locale.US, "%.2f", ft.defaultUnitPrice)
                                },
                                label = { Text(ft.label) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = consumptionText,
                            onValueChange = { consumptionText = it.replace(',', '.') },
                            label = { Text("${fuelType.unitLabel} / 100 km") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("fuel_consumption_input")
                        )
                        OutlinedTextField(
                            value = priceText,
                            onValueChange = { priceText = it.replace(',', '.') },
                            label = { Text("₺ / ${fuelType.unitLabel}") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("fuel_price_input")
                        )
                    }

                    val cVal = consumptionText.toDoubleOrNull() ?: 0.0
                    val pVal = priceText.toDoubleOrNull() ?: 0.0
                    val sample5Km = (5.0 / 100.0) * cVal * pVal
                    Text(
                        text = "Örnek: 5 km gidiş-dönüş (yaklaşık MaviBahçe) ≈ ${formatTry(sample5Km)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = { onSaveVehicleSettings(fuelType, cVal, pVal) },
                        enabled = !isMutating && cVal in 0.1..50.0 && pVal in 0.0..500.0,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_vehicle_settings_button")
                    ) {
                        Text("Yakıt Profilini Kaydet")
                    }
                }
            }
        }

        // Reference Location & Active Nearest Stores (<= 3 km)
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Storefront,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Aktif Mağazalar (${locationState.branches.size} şube • ≤ 3 km)",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${if (locationState.isUsingGps) "Anlık Konum" else "Ev"}: ${locationState.originLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (locationState.unavailableStores.isNotEmpty()) {
                        val missing = locationState.unavailableStores.joinToString(", ") { it.shortName }
                        Text(
                            text = stringResource(R.string.location_unavailable_chains, missing),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    locationState.branches.forEach { branch ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(storeAccentColor(branch.storeKey))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${branch.branchName} (${branch.oneWayDistanceKm} km)",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "${branch.formatLabel} • ${branch.address}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = {
                                    TrafficEngine.openDrivingDirections(
                                        context = context,
                                        branch = branch,
                                        originLat = locationState.originLat,
                                        originLng = locationState.originLng
                                    )
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Navigation,
                                    contentDescription = "${branch.branchName} yol tarifi",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Price History Section
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Fiyat Geçmişi (${history.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        if (history.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Henüz kayıtlı fiyat değişikliği yok. AI tahmini çalıştırdığınızda veya fiyatları elle güncellediğinizde geçmiş burada görünür.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(history.take(30), key = { it.id }) { entry ->
                val store = StoreKey.fromKey(entry.storeKey)
                val source = PriceSource.fromKey(entry.source)
                val timestampText = entry.createdAt?.toDate()?.let { dateFmt.format(it) }.orEmpty()

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.itemName,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "${store?.shortName ?: entry.storeKey} • $timestampText",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                SourceBadge(source = source)
                            }
                        }
                        Text(
                            text = "${formatTry(entry.price)}/${entry.unit}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        IconButton(onClick = { onDeleteHistoryEntry(entry) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Geçmiş kaydını sil",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }
}
