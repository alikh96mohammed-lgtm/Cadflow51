package com.cadflow.nativecad.presentation.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cadflow.nativecad.domain.model.*
import com.cadflow.nativecad.presentation.SideSheetType
import com.cadflow.nativecad.presentation.WorkspaceViewModel
import com.cadflow.nativecad.presentation.i18n.CadStrings
import com.cadflow.nativecad.rendering.Cad2DViewport
import com.cadflow.nativecad.rendering.Cad3DGlSurface

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CadWorkspaceScreen(
    vm: WorkspaceViewModel,
    onRequestOpenFile: (asCompare: Boolean) -> Unit,
    onRequestExportFile: (format: String, mime: String, suggestedName: String) -> Unit
) {
    val state by vm.uiState.collectAsState()
    val isExpandedScreen = LocalConfiguration.current.screenWidthDp >= 720
    val lang = state.language
    val glassSurface = MaterialTheme.colorScheme.surface.copy(alpha = if (state.sunlightMode) 0.94f else 0.84f)
    val glassBorder = MaterialTheme.colorScheme.outline.copy(alpha = if (state.sunlightMode) 0.7f else 0.55f)

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // === 1. FULL-BLEED 120Hz 2D / 3D VIEWPORT ===
        if (state.is3DMode) {
            val mesh = remember(state.document, state.document.entities.size) { vm.getOrBuild3DMesh() }
            Cad3DGlSurface(
                mesh = mesh,
                orbit = state.orbit3D,
                viewMode = state.viewMode3D,
                projection = state.projection3D,
                sunlightMode = state.sunlightMode,
                onOrbitChange = vm::updateOrbit3D,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Cad2DViewport(
                document = state.document,
                camera = state.camera2D,
                sunlightMode = state.sunlightMode,
                showGrid = state.showGrid,
                paperSpaceMode = state.paperSpaceMode,
                orthoMode = state.orthoMode,
                polarMode = state.polarMode,
                loupeEnabled = state.loupeEnabled,
                activeTool = state.activeTool,
                activeSnapModes = state.activeSnapModes,
                selectedEntityIds = state.selectedEntityIds,
                draftPoints = state.draftPoints,
                markups = state.markups,
                diffResult = state.diffResult,
                measureUnit = state.measureUnit,
                onCameraChange = vm::updateCamera2D,
                onViewportSize = vm::onViewportResized,
                onWorldTap = vm::onWorldTap,
                modifier = Modifier.fillMaxSize()
            )
        }

        // === 2. MINIMAL FUTURISTIC TOP FLOATING BAR ===
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = glassSurface,
                border = BorderStroke(1.dp, glassBorder),
                shadowElevation = 6.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(onClick = { onRequestOpenFile(false) }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = CadStrings.t("open", lang), tint = MaterialTheme.colorScheme.primary)
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { vm.openSheet(SideSheetType.VAULT) }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            state.document.fileName,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${state.document.format} • ${state.document.entities.size} ${CadStrings.t("entities", lang)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    IconButton(onClick = vm::undo, enabled = state.canUndo, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Undo, contentDescription = CadStrings.t("undo", lang), modifier = Modifier.size(19.dp))
                    }
                    IconButton(onClick = vm::redo, enabled = state.canRedo, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Redo, contentDescription = CadStrings.t("redo", lang), modifier = Modifier.size(19.dp))
                    }
                    // Fluid 2D / 3D Pill Switch
                    Surface(
                        shape = CircleShape,
                        color = if (state.is3DMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clip(CircleShape).clickable { vm.toggle3DMode() }
                    ) {
                        Text(
                            if (state.is3DMode) "3D" else "2D",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (state.is3DMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    IconButton(onClick = { vm.openSheet(SideSheetType.SEARCH) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Search, contentDescription = CadStrings.t("search", lang), modifier = Modifier.size(20.dp))
                    }
                    IconButton(onClick = { vm.openSheet(SideSheetType.SETTINGS) }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Tune, contentDescription = CadStrings.t("settings", lang), modifier = Modifier.size(20.dp))
                    }
                }
            }

            // Collapsible Precision HUD Capsule Row
            androidx.compose.animation.AnimatedVisibility(
                visible = state.showHudStrip && !state.is3DMode,
                enter = fadeIn() + expandVertically(spring(stiffness = Spring.StiffnessMediumLow)),
                exit = fadeOut() + shrinkVertically()
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val activeLayerColor = state.document.layers.firstOrNull { it.name == state.activeLayerName }?.colorArgb ?: 0xFF38BDF8
                    HudPill(
                        label = state.activeLayerName,
                        active = true,
                        dotColor = Color(activeLayerColor),
                        onClick = { vm.openSheet(SideSheetType.LAYERS_BLOCKS) }
                    )
                    HudPill(CadStrings.t("osnap", lang), state.activeSnapModes.isNotEmpty()) {
                        if (state.activeSnapModes.isEmpty()) vm.toggleSnapMode(SnapMode.ENDPOINT)
                        else SnapMode.entries.forEach { if (it in state.activeSnapModes) vm.toggleSnapMode(it) }
                    }
                    HudPill(CadStrings.t("ortho", lang), state.orthoMode) { vm.toggleOrtho() }
                    HudPill(CadStrings.t("polar", lang), state.polarMode) { vm.togglePolar() }
                    HudPill(CadStrings.t("grid", lang), state.showGrid) { vm.toggleGrid() }
                    HudPill(CadStrings.t("loupe", lang), state.loupeEnabled) { vm.toggleLoupe() }
                    HudPill(state.measureUnit.symbol.uppercase(), true) {
                        val next = MeasureUnit.entries[(state.measureUnit.ordinal + 1) % MeasureUnit.entries.size]
                        vm.setMeasureUnit(next)
                    }
                    HudPill(if (state.paperSpaceMode) CadStrings.t("paper", lang) else CadStrings.t("model", lang), state.paperSpaceMode) {
                        vm.togglePaperSpace()
                    }
                    HudPill(CadStrings.t("cli", lang), state.showCliBar) { vm.toggleCliBar() }
                    HudPill(if (state.sunlightMode) CadStrings.t("sunlight", lang) else CadStrings.t("dark_mode", lang), state.sunlightMode) {
                        vm.toggleSunlightMode()
                    }
                }
            }

            // Revision Diff Banner
            androidx.compose.animation.AnimatedVisibility(visible = state.diffResult != null) {
                state.diffResult?.let { diff ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = glassSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("+${diff.added.size}", color = Color(0xFF34D399), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            Text("-${diff.removed.size}", color = Color(0xFFFB7185), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            Text("=${diff.unchanged.size}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = vm::clearDiff, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text(CadStrings.t("cancel", lang))
                            }
                        }
                    }
                }
            }

            // Live Measurement / Tool Readout Pill
            androidx.compose.animation.AnimatedVisibility(visible = state.lastReadout != null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Text(
                        state.lastReadout.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // === 3. FLOATING 3D VIEWCUBE & CONTROLS ===
        androidx.compose.animation.AnimatedVisibility(
            visible = state.is3DMode,
            enter = fadeIn() + slideInHorizontally { it },
            exit = fadeOut() + slideOutHorizontally { it },
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = glassSurface,
                border = BorderStroke(1.dp, glassBorder)
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ViewCubePreset.entries.take(4).forEach { preset ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.clickable { vm.setViewCubePreset(preset) }
                        ) {
                            Text(
                                preset.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        // === 4. BOTTOM STACK: CLI + DYNAMIC INPUT + SELECTION PILL + EXPRESSIVE M3 DOCK ===
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Live Status Toast
            androidx.compose.animation.AnimatedVisibility(visible = state.statusMessage != null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                    modifier = Modifier.clickable { vm.clearStatus() }
                ) {
                    Text(
                        state.statusMessage.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            // Dynamic Numeric Length / Angle Input Bar (during drafting)
            val isDrafting = state.activeTool in setOf(
                ActiveTool.DRAW_LINE, ActiveTool.DRAW_POLYLINE, ActiveTool.DRAW_RECT,
                ActiveTool.DRAW_CIRCLE, ActiveTool.DRAW_HATCH
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = isDrafting && !state.is3DMode,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 }
            ) {
                DynamicCadInputBar(
                    lang = lang,
                    canFinish = state.draftPoints.size >= 2 && (state.activeTool == ActiveTool.DRAW_POLYLINE || state.activeTool == ActiveTool.DRAW_HATCH),
                    onApply = vm::applyDynamicInput,
                    onFinish = { vm.finishCurrentDraft(false) },
                    onCancel = { vm.setActiveTool(ActiveTool.SELECT) },
                    glassSurface = glassSurface,
                    glassBorder = glassBorder
                )
            }

            // Floating CAD Command Line (CLI)
            androidx.compose.animation.AnimatedVisibility(
                visible = state.showCliBar,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                CliInputBar(
                    hint = CadStrings.t("cli_hint", lang),
                    onExecute = vm::executeCliCommand,
                    glassSurface = glassSurface,
                    glassBorder = glassBorder
                )
            }

            // Contextual Selection Action Pill
            androidx.compose.animation.AnimatedVisibility(
                visible = state.selectedEntityIds.isNotEmpty() && !state.is3DMode,
                enter = fadeIn() + scaleIn(spring(dampingRatio = Spring.DampingRatioLowBouncy)),
                exit = fadeOut() + scaleOut()
            ) {
                Surface(
                    shape = CircleShape,
                    color = glassSurface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PillMiniAction(Icons.Rounded.Palette, CadStrings.t("inspector", lang)) { vm.openSheet(SideSheetType.INSPECTOR) }
                        PillMiniAction(Icons.Rounded.OpenWith, CadStrings.t("move", lang)) { vm.setActiveTool(ActiveTool.MODIFY_MOVE) }
                        PillMiniAction(Icons.Rounded.ContentCopy, CadStrings.t("copy", lang)) { vm.setActiveTool(ActiveTool.MODIFY_COPY) }
                        PillMiniAction(Icons.Rounded.RotateRight, "90°") { vm.quickRotateSelected(90f) }
                        PillMiniAction(Icons.Rounded.ZoomOutMap, CadStrings.t("offset", lang)) { vm.quickOffsetSelected(0.5f) }
                        PillMiniAction(Icons.Rounded.AutoFixHigh, CadStrings.t("explode", lang)) { vm.explodeSelected() }
                        PillMiniAction(Icons.Rounded.Delete, CadStrings.t("delete", lang), tint = MaterialTheme.colorScheme.error) { vm.deleteSelected() }
                    }
                }
            }

            // 3D Controls Bar OR 2D Sub-tool Rail
            if (state.is3DMode) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = glassSurface,
                    border = BorderStroke(1.dp, glassBorder)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ViewMode3D.entries.forEach { mode ->
                                FilterChip(
                                    selected = state.viewMode3D == mode,
                                    onClick = { vm.setViewMode3D(mode) },
                                    label = { Text(mode.label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                            AssistChip(onClick = vm::toggleProjection3D, label = { Text(state.projection3D.label, style = MaterialTheme.typography.labelSmall) })
                            AssistChip(onClick = { vm.add3DPrimitive(false) }, label = { Text(CadStrings.t("add_box", lang), style = MaterialTheme.typography.labelSmall) })
                            AssistChip(onClick = { vm.add3DPrimitive(true) }, label = { Text(CadStrings.t("add_cyl", lang), style = MaterialTheme.typography.labelSmall) })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(CadStrings.t("section", lang), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Slider(
                                value = state.orbit3D.sectionCutRatio,
                                onValueChange = { vm.updateOrbit3D(state.orbit3D.copy(sectionCutRatio = it)) },
                                valueRange = 0.08f..1.0f,
                                modifier = Modifier.weight(1f).padding(start = 8.dp)
                            )
                        }
                    }
                }
            } else {
                // Sub-tool Floating Rail for Selected Category
                Surface(
                    shape = CircleShape,
                    color = glassSurface,
                    border = BorderStroke(1.dp, glassBorder)
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when (state.activeCategory) {
                            ToolCategory.VIEW -> {
                                SubToolChip(Icons.Rounded.NearMe, "Select", state.activeTool == ActiveTool.SELECT) { vm.setActiveTool(ActiveTool.SELECT) }
                                SubToolChip(Icons.Rounded.FitScreen, CadStrings.t("fit", lang), false) { vm.zoomToExtents() }
                                SubToolChip(Icons.Rounded.ZoomIn, "+", false) { vm.zoomBy(1.35f) }
                                SubToolChip(Icons.Rounded.Layers, CadStrings.t("layers", lang), state.activeSheet == SideSheetType.LAYERS_BLOCKS) { vm.openSheet(SideSheetType.LAYERS_BLOCKS) }
                                SubToolChip(Icons.Rounded.Palette, CadStrings.t("inspector", lang), state.activeSheet == SideSheetType.INSPECTOR) { vm.openSheet(SideSheetType.INSPECTOR) }
                            }
                            ToolCategory.DRAW -> {
                                SubToolChip(Icons.Rounded.Timeline, "Line", state.activeTool == ActiveTool.DRAW_LINE) { vm.setActiveTool(ActiveTool.DRAW_LINE) }
                                SubToolChip(Icons.Rounded.Draw, "Pline", state.activeTool == ActiveTool.DRAW_POLYLINE) { vm.setActiveTool(ActiveTool.DRAW_POLYLINE) }
                                SubToolChip(Icons.Rounded.CropSquare, "Rect", state.activeTool == ActiveTool.DRAW_RECT) { vm.setActiveTool(ActiveTool.DRAW_RECT) }
                                SubToolChip(Icons.Rounded.Circle, "Circle", state.activeTool == ActiveTool.DRAW_CIRCLE) { vm.setActiveTool(ActiveTool.DRAW_CIRCLE) }
                                SubToolChip(Icons.Rounded.Architecture, "Arc", state.activeTool == ActiveTool.DRAW_ARC) { vm.setActiveTool(ActiveTool.DRAW_ARC) }
                                SubToolChip(Icons.Rounded.Hexagon, "Poly", state.activeTool == ActiveTool.DRAW_POLYGON) { vm.setActiveTool(ActiveTool.DRAW_POLYGON) }
                                SubToolChip(Icons.Rounded.TextFields, "Text", state.activeTool == ActiveTool.DRAW_TEXT) { vm.setActiveTool(ActiveTool.DRAW_TEXT) }
                                SubToolChip(Icons.Rounded.GridOn, "Hatch", state.activeTool == ActiveTool.DRAW_HATCH) { vm.setActiveTool(ActiveTool.DRAW_HATCH) }
                            }
                            ToolCategory.MODIFY -> {
                                SubToolChip(Icons.Rounded.OpenWith, CadStrings.t("move", lang), state.activeTool == ActiveTool.MODIFY_MOVE) { vm.setActiveTool(ActiveTool.MODIFY_MOVE) }
                                SubToolChip(Icons.Rounded.ContentCopy, CadStrings.t("copy", lang), state.activeTool == ActiveTool.MODIFY_COPY) { vm.setActiveTool(ActiveTool.MODIFY_COPY) }
                                SubToolChip(Icons.Rounded.RotateRight, CadStrings.t("rotate", lang), state.activeTool == ActiveTool.MODIFY_ROTATE) { vm.setActiveTool(ActiveTool.MODIFY_ROTATE) }
                                SubToolChip(Icons.Rounded.ZoomOutMap, CadStrings.t("scale", lang), state.activeTool == ActiveTool.MODIFY_SCALE) { vm.setActiveTool(ActiveTool.MODIFY_SCALE) }
                                SubToolChip(Icons.Rounded.Flip, CadStrings.t("mirror", lang), state.activeTool == ActiveTool.MODIFY_MIRROR) { vm.setActiveTool(ActiveTool.MODIFY_MIRROR) }
                                SubToolChip(Icons.Rounded.FilterList, CadStrings.t("offset", lang), state.activeTool == ActiveTool.MODIFY_OFFSET) { vm.setActiveTool(ActiveTool.MODIFY_OFFSET) }
                                SubToolChip(Icons.Rounded.Edit, "Trim", state.activeTool == ActiveTool.MODIFY_TRIM) { vm.setActiveTool(ActiveTool.MODIFY_TRIM) }
                            }
                            ToolCategory.MEASURE -> {
                                SubToolChip(Icons.Rounded.Straighten, "Dist", state.activeTool == ActiveTool.MEASURE_DISTANCE) { vm.setActiveTool(ActiveTool.MEASURE_DISTANCE) }
                                SubToolChip(Icons.Rounded.SquareFoot, "Area", state.activeTool == ActiveTool.MEASURE_AREA) { vm.setActiveTool(ActiveTool.MEASURE_AREA) }
                                SubToolChip(Icons.Rounded.Architecture, "Angle", state.activeTool == ActiveTool.MEASURE_ANGLE) { vm.setActiveTool(ActiveTool.MEASURE_ANGLE) }
                                SubToolChip(Icons.Rounded.Circle, "Radius", state.activeTool == ActiveTool.MEASURE_RADIUS) { vm.setActiveTool(ActiveTool.MEASURE_RADIUS) }
                            }
                            ToolCategory.MARKUP -> {
                                SubToolChip(Icons.Rounded.PushPin, "Pin", state.activeTool == ActiveTool.MARKUP_PIN) { vm.setActiveTool(ActiveTool.MARKUP_PIN) }
                                SubToolChip(Icons.Rounded.TextFields, "Callout", state.activeTool == ActiveTool.MARKUP_CALLOUT) { vm.setActiveTool(ActiveTool.MARKUP_CALLOUT) }
                                SubToolChip(Icons.Rounded.Draw, "Cloud", state.activeTool == ActiveTool.MARKUP_REVCLOUD) { vm.setActiveTool(ActiveTool.MARKUP_REVCLOUD) }
                            }
                            ToolCategory.TOOLS -> {
                                SubToolChip(Icons.Rounded.Assessment, CadStrings.t("boq", lang), state.activeSheet == SideSheetType.BOQ) { vm.openSheet(SideSheetType.BOQ) }
                                SubToolChip(Icons.Rounded.FilterList, CadStrings.t("qselect", lang), state.activeSheet == SideSheetType.QSELECT) { vm.openSheet(SideSheetType.QSELECT) }
                                SubToolChip(Icons.Rounded.CompareArrows, CadStrings.t("compare", lang), state.diffResult != null) { onRequestOpenFile(true) }
                                SubToolChip(Icons.Rounded.Terminal, CadStrings.t("cli", lang), state.showCliBar) { vm.toggleCliBar() }
                                SubToolChip(Icons.Rounded.SaveAlt, CadStrings.t("export", lang), state.activeSheet == SideSheetType.EXPORT) { vm.openSheet(SideSheetType.EXPORT) }
                            }
                        }
                    }
                }

                // Main Minimal Expressive M3 Floating Dock
                Surface(
                    shape = CircleShape,
                    color = glassSurface,
                    border = BorderStroke(1.dp, glassBorder),
                    shadowElevation = 10.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ToolCategory.entries.forEach { cat ->
                            val selected = state.activeCategory == cat
                            val icon = when (cat) {
                                ToolCategory.VIEW -> Icons.Rounded.CenterFocusStrong
                                ToolCategory.DRAW -> Icons.Rounded.Draw
                                ToolCategory.MODIFY -> Icons.Rounded.Build
                                ToolCategory.MEASURE -> Icons.Rounded.Straighten
                                ToolCategory.MARKUP -> Icons.Rounded.PushPin
                                ToolCategory.TOOLS -> Icons.Rounded.Category
                            }
                            val label = if (lang == AppLanguage.AR) cat.labelAr else cat.labelEn
                            Surface(
                                shape = CircleShape,
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                modifier = Modifier.clip(CircleShape).clickable { vm.setActiveCategory(cat) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = if (selected) 13.dp else 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        icon,
                                        contentDescription = label,
                                        modifier = Modifier.size(18.dp),
                                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    androidx.compose.animation.AnimatedVisibility(visible = selected) {
                                        Text(
                                            label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // === 5. ADAPTIVE INSPECTOR / TOOL SHEETS ===
        if (state.activeSheet != SideSheetType.NONE) {
            if (isExpandedScreen) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(380.dp)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(12.dp),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, glassBorder),
                    shadowElevation = 14.dp
                ) {
                    CadSideSheetContent(state, vm, onRequestOpenFile, onRequestExportFile)
                }
            } else {
                ModalBottomSheet(
                    onDismissRequest = { vm.openSheet(SideSheetType.NONE) },
                    containerColor = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                ) {
                    CadSideSheetContent(state, vm, onRequestOpenFile, onRequestExportFile)
                }
            }
        }

        // === 6. NON-BLOCKING LOADING INDICATOR ===
        if (state.isLoading) {
            Surface(
                modifier = Modifier.align(Alignment.Center),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                shadowElevation = 12.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.6.dp)
                    Text("Decoding CAD geometry…", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun HudPill(
    label: String,
    active: Boolean,
    dotColor: Color? = null,
    onClick: () -> Unit
) {
    Surface(
        shape = CircleShape,
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f)
        else MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = Modifier.clip(CircleShape).clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (dotColor != null) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SubToolChip(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier.clip(CircleShape).clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                icon,
                contentDescription = label,
                modifier = Modifier.size(16.dp),
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun PillMiniAction(icon: ImageVector, label: String, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(16.dp), tint = tint)
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}

@Composable
private fun CliInputBar(
    hint: String,
    onExecute: (String) -> Unit,
    glassSurface: Color,
    glassBorder: Color
) {
    var text by remember { mutableStateOf("") }
    Surface(
        shape = CircleShape,
        color = glassSurface,
        border = BorderStroke(1.dp, glassBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onExecute(text); text = "" }),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (text.isEmpty()) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    inner()
                }
            )
            IconButton(onClick = { onExecute(text); text = "" }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.Check, contentDescription = "Run", tint = MaterialTheme.colorScheme.secondary)
            }
        }
    }
}

@Composable
private fun DynamicCadInputBar(
    lang: AppLanguage,
    canFinish: Boolean,
    onApply: (String, String) -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    glassSurface: Color,
    glassBorder: Color
) {
    var len by remember { mutableStateOf("") }
    var ang by remember { mutableStateOf("0") }
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = glassSurface,
        border = BorderStroke(1.dp, glassBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = len,
                onValueChange = { len = it },
                label = { Text(CadStrings.t("len_label", lang), fontSize = 10.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.width(86.dp),
                textStyle = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Monospace)
            )
            OutlinedTextField(
                value = ang,
                onValueChange = { ang = it },
                label = { Text(CadStrings.t("ang_label", lang), fontSize = 10.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.width(74.dp),
                textStyle = TextStyle(fontSize = 13.sp, fontFamily = FontFamily.Monospace)
            )
            FilledTonalButton(onClick = { onApply(len, ang); len = "" }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                Text(CadStrings.t("apply", lang), style = MaterialTheme.typography.labelSmall)
            }
            if (canFinish) {
                Button(onClick = onFinish, contentPadding = PaddingValues(horizontal = 10.dp)) {
                    Text(CadStrings.t("finish", lang), style = MaterialTheme.typography.labelSmall)
                }
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = CadStrings.t("cancel", lang), modifier = Modifier.size(18.dp))
            }
        }
    }
}
