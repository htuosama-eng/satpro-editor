package com.satpro.editor.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.satpro.editor.model.ChannelService
import com.satpro.editor.model.ReceiverDatabase
import com.satpro.editor.model.ServiceType
import com.satpro.editor.viewmodel.ChannelFilter
import com.satpro.editor.viewmodel.SatProViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorDashboardScreen(
    db: ReceiverDatabase,
    viewModel: SatProViewModel,
    onExportBin: () -> Unit
) {
    var activeTab by remember { mutableIntStateOf(0) }
    var editingChannel by remember { mutableStateOf<ChannelService?>(null) }
    var editNameText by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = db.fileName,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${db.services.size} قناة · ${db.satellites.size} قمر · ${db.transponders.size} تردد",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.closeWorkspace() }) {
                        Icon(Icons.Rounded.Close, contentDescription = "إغلاق الملف")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.undo() }, enabled = viewModel.canUndo) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "تراجع")
                    }
                    IconButton(onClick = { viewModel.redo() }, enabled = viewModel.canRedo) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "إعادة")
                    }
                    IconButton(onClick = onExportBin) {
                        Icon(Icons.Rounded.Download, contentDescription = "تصدير BIN")
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    icon = { Icon(Icons.Rounded.Tv, contentDescription = null) },
                    label = { Text("القنوات") }
                )
                NavigationBarItem(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    icon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                    label = { Text("الأقمار") }
                )
                NavigationBarItem(
                    selected = activeTab == 2,
                    onClick = { activeTab = 2 },
                    icon = { Icon(Icons.Rounded.Sensors, contentDescription = null) },
                    label = { Text("الترددات") }
                )
                NavigationBarItem(
                    selected = activeTab == 3,
                    onClick = { activeTab = 3 },
                    icon = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = null) },
                    label = { Text("الأدوات") }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (activeTab) {
                0 -> ChannelsTab(
                    viewModel = viewModel,
                    db = db,
                    onEditClick = { ch ->
                        editingChannel = ch
                        editNameText = ch.name
                    }
                )
                1 -> SatellitesTab(db = db, viewModel = viewModel)
                2 -> TranspondersTab(db = db)
                3 -> ToolsTab(viewModel = viewModel, onExportBin = onExportBin)
            }
        }
    }

    editingChannel?.let { target ->
        AlertDialog(
            onDismissRequest = { editingChannel = null },
            title = { Text("تعديل اسم القناة #${target.lcn}") },
            text = {
                OutlinedTextField(
                    value = editNameText,
                    onValueChange = { editNameText = it.take(39) },
                    singleLine = true,
                    label = { Text("اسم القناة (حد أقصى 39 حرف)") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameChannel(target.index, editNameText)
                    editingChannel = null
                }) {
                    Text("حفظ")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingChannel = null }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun ChannelsTab(
    viewModel: SatProViewModel,
    db: ReceiverDatabase,
    onEditClick: (ChannelService) -> Unit
) {
    val channels = viewModel.filteredChannels()
    Column(modifier = Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = viewModel.searchQuery,
            onValueChange = { viewModel.searchQuery = it },
            placeholder = { Text("ابحث باسم القناة أو رقمها...") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val filters = listOf(
                ChannelFilter.ALL to "الكل",
                ChannelFilter.TV to "تلفزيون",
                ChannelFilter.RADIO to "راديو",
                ChannelFilter.FAVORITES to "المفضلة",
                ChannelFilter.HD to "HD"
            )
            items(filters) { (filter, label) ->
                FilterChip(
                    selected = viewModel.activeFilter == filter,
                    onClick = { viewModel.activeFilter = filter },
                    label = { Text(label) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(channels, key = { it.index }) { ch ->
                val satName = db.satellites.find { it.index == ch.satelliteIndex }?.name ?: "غير محدد"
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ch.lcn.toString().padStart(3, '0'),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ch.name,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val kind = if (ch.serviceType == ServiceType.RADIO) "راديو" else "تلفزيون"
                            Text(
                                text = "$satName · $kind" + if (ch.isHd) " · HD" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { viewModel.toggleFavorite(ch.index) }) {
                            Icon(
                                imageVector = if (ch.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = "مفضلة",
                                tint = if (ch.isFavorite) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { viewModel.toggleLock(ch.index) }) {
                            Icon(
                                imageVector = if (ch.isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = "قفل"
                            )
                        }
                        IconButton(onClick = { onEditClick(ch) }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "تعديل")
                        }
                        IconButton(onClick = { viewModel.deleteChannel(ch.index) }) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "حذف",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SatellitesTab(db: ReceiverDatabase, viewModel: SatProViewModel) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(db.satellites, key = { it.index }) { sat ->
            val count = db.services.count { it.satelliteIndex == sat.index }
            Surface(
                onClick = {
                    viewModel.selectedSatelliteIndex =
                        if (viewModel.selectedSatelliteIndex == sat.index) null else sat.index
                },
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(sat.name, fontWeight = FontWeight.Bold)
                        Text(
                            text = "الموقع المداري: ${sat.angle} · LNB ${sat.lnbFreq}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "$count قناة",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun TranspondersTab(db: ReceiverDatabase) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(db.transponders, key = { it.index }) { tp ->
            val satName = db.satellites.find { it.index == tp.satelliteIndex }?.name ?: ""
            val count = db.services.count { it.transponderIndex == tp.index }
            Surface(
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "${tp.frequency} ${tp.polarity.name} ${tp.symbolRate}",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = satName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text("$count قناة", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ToolsTab(viewModel: SatProViewModel, onExportBin: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = { viewModel.sortChannelsBySatellite() },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Rounded.Sort, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("ترتيب القنوات تلقائياً حسب الأقمار")
        }

        OutlinedButton(
            onClick = { viewModel.cleanupEmptyTransponders() },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Rounded.CleaningServices, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("تنظيف الترددات الفارغة")
        }

        OutlinedButton(
            onClick = { viewModel.removeDuplicateChannels() },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Rounded.FilterNone, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("حذف القنوات المكررة")
        }

        OutlinedButton(
            onClick = { viewModel.beautifyChannelNames() },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp)
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("تنظيف وتجميل أسماء القنوات")
        }

        Button(
            onClick = onExportBin,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
        ) {
            Icon(Icons.Rounded.SaveAlt, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("حفظ وتصدير ملف BIN النهائي")
        }
    }
}
