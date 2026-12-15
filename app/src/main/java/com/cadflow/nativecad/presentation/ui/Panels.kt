package com.cadflow.nativecad.presentation.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cadflow.nativecad.domain.engine.CadEditingEngine
import com.cadflow.nativecad.domain.model.*
import com.cadflow.nativecad.presentation.SideSheetType
import com.cadflow.nativecad.presentation.WorkspaceUiState
import com.cadflow.nativecad.presentation.WorkspaceViewModel
import com.cadflow.nativecad.presentation.i18n.CadStrings

@Composable
fun CadSideSheetContent(
    state: WorkspaceUiState,
    vm: WorkspaceViewModel,
    onRequestOpenFile: (Boolean) -> Unit,
    onRequestExportFile: (String, String, String) -> Unit
) {
    val lang = state.language
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val title = when (state.activeSheet) {
                SideSheetType.LAYERS_BLOCKS -> "${CadStrings.t("layers", lang)} & ${CadStrings.t("blocks", lang)}"
                SideSheetType.INSPECTOR -> CadStrings.t("inspector", lang)
                SideSheetType.SEARCH -> CadStrings.t("search", lang)
                SideSheetType.VAULT -> CadStrings.t("vault", lang)
                SideSheetType.EXPORT -> CadStrings.t("export", lang)
                SideSheetType.BOQ -> CadStrings.t("boq", lang)
                SideSheetType.QSELECT -> CadStrings.t("qselect", lang)
                SideSheetType.SETTINGS -> CadStrings.t("settings", lang)
                SideSheetType.NONE -> ""
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            IconButton(onClick = { vm.openSheet(SideSheetType.NONE) }) {
                Icon(Icons.Rounded.Close, contentDescription = "Close")
            }
        }
        Spacer(Modifier.height(8.dp))

        when (state.activeSheet) {
            SideSheetType.LAYERS_BLOCKS -> LayersAndBlocksPanel(state, vm)
            SideSheetType.INSPECTOR -> InspectorAndStylePanel(state, vm)
            SideSheetType.SEARCH -> SearchPanel(state, vm)
            SideSheetType.VAULT -> VaultPanel(state, vm, onRequestOpenFile)
            SideSheetType.EXPORT -> ExportPanel(state, onRequestExportFile)
            SideSheetType.BOQ -> BoqPanel(state, onRequestExportFile)
            SideSheetType.QSELECT -> QSelectPanel(state, vm)
            SideSheetType.SETTINGS -> SettingsPanel(state, vm)
            SideSheetType.NONE -> Unit
        }
    }
}

@Composable
private fun LayersAndBlocksPanel(state: WorkspaceUiState, vm: WorkspaceViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    var newLayerName by remember { mutableStateOf("") }
    val lang = state.language

    TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
        Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("${CadStrings.t("layers", lang)} (${state.document.layers.size})") })
        Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(CadStrings.t("blocks", lang)) })
    }
    Spacer(Modifier.height(10.dp))

    if (tab == 0) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = newLayerName,
                onValueChange = { newLayerName = it },
                placeholder = { Text(CadStrings.t("new_layer", lang)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            FilledTonalIconButton(onClick = { vm.addNewLayer(newLayerName); newLayerName = "" }) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Layer")
            }
            TextButton(onClick = vm::showAllLayers) { Text("All") }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.document.layers) { layer ->
                val isActive = state.activeLayerName == layer.name
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (isActive) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth().clickable { vm.setActiveLayer(layer.name) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(layer.colorArgb)))
                        Spacer(Modifier.width(10.dp))
                        Text(layer.name, modifier = Modifier.weight(1f), fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium)
                        IconButton(onClick = { vm.toggleLayerVisibility(layer.name) }, modifier = Modifier.size(34.dp)) {
                            Icon(if (layer.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { vm.toggleLayerLock(layer.name) }, modifier = Modifier.size(34.dp)) {
                            Icon(if (layer.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        TextButton(onClick = { vm.isolateLayer(layer.name) }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text("ISO", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    } else {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StandardBlockType.entries.forEach { blk ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth().clickable { vm.insertStandardBlock(blk) }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(if (lang == AppLanguage.AR) blk.labelAr else blk.labelEn, fontWeight = FontWeight.SemiBold)
                        Icon(Icons.Rounded.Add, contentDescription = "Insert", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun InspectorAndStylePanel(state: WorkspaceUiState, vm: WorkspaceViewModel) {
    val lang = state.language
    val selected = state.document.entities.firstOrNull { it.id == state.selectedEntityId }

    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (selected != null) {
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(selected.typeLabel(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text("Layer: ${selected.layer}  •  3D Height: ${"%.2f".format(selected.extrusionHeight)}m", style = MaterialTheme.typography.bodySmall)
                    when (selected) {
                        is CadEntity.Line -> Text("Length: ${state.measureUnit.formatLength(selected.length())}", style = MaterialTheme.typography.bodySmall)
                        is CadEntity.Polyline -> Text("Perimeter: ${state.measureUnit.formatLength(selected.perimeter())}  •  Area: ${state.measureUnit.formatArea(selected.area())}", style = MaterialTheme.typography.bodySmall)
                        is CadEntity.Circle -> Text("Radius: ${state.measureUnit.formatLength(selected.radius)}  •  Area: ${state.measureUnit.formatArea(selected.area())}", style = MaterialTheme.typography.bodySmall)
                        is CadEntity.TextAnnotation -> Text("Text: \"${selected.text}\"", style = MaterialTheme.typography.bodySmall)
                        else -> Unit
                    }
                }
            }
        }

        // ACI Color Picker
        Text(CadStrings.t("color", lang), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AssistChip(
                onClick = { vm.updateSelectedStyle(colorArgb = null, changeColor = true) },
                label = { Text(CadStrings.t("bylayer", lang), style = MaterialTheme.typography.labelSmall) }
            )
            CadAciPalette.colors.forEach { argb ->
                val isCur = (selected?.colorArgb ?: state.activeColorArgb) == argb
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(argb))
                        .border(if (isCur) 2.5.dp else 1.dp, if (isCur) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.3f), CircleShape)
                        .clickable { vm.updateSelectedStyle(colorArgb = argb, changeColor = true) }
                )
            }
        }

        // Linetype Picker
        Text(CadStrings.t("linetype", lang), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val curLt = selected?.linetype ?: state.activeLinetype
            Linetype.entries.forEach { lt ->
                FilterChip(
                    selected = curLt == lt,
                    onClick = { vm.updateSelectedStyle(linetype = lt) },
                    label = { Text(lt.label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        // Lineweight Slider
        val curLw = selected?.lineWeight ?: state.activeLineWeight
        Text("${CadStrings.t("lineweight", lang)}: ${"%.1f".format(curLw)} px", style = MaterialTheme.typography.labelLarge)
        Slider(
            value = curLw,
            onValueChange = { vm.updateSelectedStyle(lineWeight = it) },
            valueRange = 0.8f..5.0f
        )

        // 3D Extrusion Height Slider (when entity selected)
        if (selected != null) {
            Text("${CadStrings.t("extrude", lang)}: ${"%.1f".format(selected.extrusionHeight)} m", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = selected.extrusionHeight.coerceIn(0f, 12f),
                onValueChange = { vm.updateSelectedStyle(extrusionHeight = it) },
                valueRange = 0f..12f
            )
        }
    }
}

@Composable
private fun BoqPanel(state: WorkspaceUiState, onRequestExportFile: (String, String, String) -> Unit) {
    val summary = remember(state.document) { CadEditingEngine.computeBoq(state.document) }
    val lang = state.language
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BoqStatCard(CadStrings.t("total_length", lang), state.measureUnit.formatLength(summary.totalLengthMeters), Modifier.weight(1f))
            BoqStatCard(CadStrings.t("total_area", lang), state.measureUnit.formatArea(summary.totalAreaSqMeters), Modifier.weight(1f))
        }
        LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(summary.rows) { row ->
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)) {
                    Row(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).clip(CircleShape).background(Color(row.colorArgb)))
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.layerName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                            Text("${row.entityCount} ${CadStrings.t("entities", lang)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(state.measureUnit.formatLength(row.totalLengthMeters), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                            if (row.totalAreaSqMeters > 0.001f) {
                                Text(state.measureUnit.formatArea(row.totalAreaSqMeters), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                            }
                        }
                    }
                }
            }
        }
        Button(
            onClick = { onRequestExportFile("CSV", "text/csv", "${state.document.fileName.substringBeforeLast('.')}_BOQ.csv") },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Export BOQ CSV")
        }
    }
}

@Composable
private fun BoqStatCard(label: String, value: String, modifier: Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun QSelectPanel(state: WorkspaceUiState, vm: WorkspaceViewModel) {
    var selectedType by remember { mutableStateOf<String?>(null) }
    var selectedLayer by remember { mutableStateOf<String?>(null) }
    val types = listOf(null, "LINE", "LWPOLYLINE", "CIRCLE", "ARC", "MTEXT", "INSERT")

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Entity Type", style = MaterialTheme.typography.labelLarge)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            types.forEach { t ->
                FilterChip(selected = selectedType == t, onClick = { selectedType = t }, label = { Text(t ?: "All") })
            }
        }
        Text("Layer", style = MaterialTheme.typography.labelLarge)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = selectedLayer == null, onClick = { selectedLayer = null }, label = { Text("All") })
            state.document.layers.forEach { l ->
                FilterChip(selected = selectedLayer == l.name, onClick = { selectedLayer = l.name }, label = { Text(l.name) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.runQSelect(selectedType, selectedLayer) }, modifier = Modifier.weight(1f)) {
                Text(CadStrings.t("select_all", state.language))
            }
            OutlinedButton(onClick = vm::clearSelection) {
                Text(CadStrings.t("clear_sel", state.language))
            }
        }
    }
}

@Composable
private fun SettingsPanel(state: WorkspaceUiState, vm: WorkspaceViewModel) {
    val lang = state.language
    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Language Toggle (EN LTR / AR RTL)
        Text(CadStrings.t("language", lang), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppLanguage.entries.forEach { l ->
                FilterChip(
                    selected = state.language == l,
                    onClick = { vm.setLanguage(l) },
                    label = { Text(l.label) },
                    leadingIcon = { Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
        }

        // Typography / Font Style
        Text(CadStrings.t("font", lang), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppFontStyle.entries.forEach { f ->
                FilterChip(
                    selected = state.fontStyle == f,
                    onClick = { vm.setFontStyle(f) },
                    label = { Text(if (lang == AppLanguage.AR) f.labelAr else f.labelEn) }
                )
            }
        }

        // Units
        Text(CadStrings.t("units", lang), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MeasureUnit.entries.forEach { u ->
                FilterChip(selected = state.measureUnit == u, onClick = { vm.setMeasureUnit(u) }, label = { Text(u.symbol.uppercase()) })
            }
        }

        // Switches
        SettingSwitchRow(CadStrings.t("sunlight", lang), state.sunlightMode) { vm.toggleSunlightMode() }
        SettingSwitchRow(CadStrings.t("loupe", lang), state.loupeEnabled) { vm.toggleLoupe() }
        SettingSwitchRow(CadStrings.t("grid", lang), state.showGrid) { vm.toggleGrid() }
        SettingSwitchRow(CadStrings.t("ortho", lang), state.orthoMode) { vm.toggleOrtho() }
        SettingSwitchRow("HUD Bar", state.showHudStrip) { vm.toggleHudStrip() }
    }
}

@Composable
private fun SettingSwitchRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}

@Composable
private fun SearchPanel(state: WorkspaceUiState, vm: WorkspaceViewModel) {
    OutlinedTextField(
        value = state.searchQuery,
        onValueChange = vm::updateSearchQuery,
        placeholder = { Text("Search text, layers, blocks…") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(10.dp))
    val q = state.searchQuery.trim()
    val matches = remember(state.document, q) {
        if (q.isEmpty()) state.document.entities.take(30)
        else state.document.entities.filter { e ->
            e.layer.contains(q, true) || e.typeLabel().contains(q, true) ||
                (e is CadEntity.TextAnnotation && e.text.contains(q, true)) ||
                (e is CadEntity.BlockInsert && e.blockName.contains(q, true))
        }.take(60)
    }
    LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(matches) { e ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth().clickable { vm.jumpToEntity(e) }
            ) {
                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (e is CadEntity.TextAnnotation) e.text else e.typeLabel(), fontWeight = FontWeight.SemiBold)
                        Text("Layer: ${e.layer}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Rounded.CenterFocusStrong, contentDescription = "Jump", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun VaultPanel(state: WorkspaceUiState, vm: WorkspaceViewModel, onRequestOpenFile: (Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(onClick = { onRequestOpenFile(false) }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Open DWG/DXF")
        }
        FilledTonalButton(onClick = vm::createNewBlankDrawing) {
            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("New")
        }
    }
    Spacer(Modifier.height(10.dp))
    LazyColumn(modifier = Modifier.heightIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(state.vaultProjects) { proj ->
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)) {
                Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(proj.name, fontWeight = FontWeight.SemiBold)
                        Text("${proj.format} • ${proj.entityCount} entities", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.togglePinProject(proj.id) }) {
                        Icon(Icons.Rounded.PushPin, contentDescription = "Pin", tint = if (proj.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportPanel(state: WorkspaceUiState, onRequestExportFile: (String, String, String) -> Unit) {
    val stem = state.document.fileName.substringBeforeLast('.')
    val options = listOf(
        Triple("PNG", "image/png", "$stem.png") to "High-Resolution Snapshot (PNG)",
        Triple("PDF", "application/pdf", "$stem.pdf") to "A4 Engineering Sheet (PDF)",
        Triple("DXF", "application/dxf", "$stem.dxf") to "Editable AutoCAD Drawing (DXF)",
        Triple("SVG", "image/svg+xml", "$stem.svg") to "Scalable Vector Graphic (SVG)",
        Triple("OBJ", "text/plain", "$stem.obj") to "3D Extruded Mesh (OBJ)"
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (cfg, label) ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth().clickable { onRequestExportFile(cfg.first, cfg.second, cfg.third) }
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, fontWeight = FontWeight.Medium)
                    Icon(Icons.Rounded.SaveAlt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
