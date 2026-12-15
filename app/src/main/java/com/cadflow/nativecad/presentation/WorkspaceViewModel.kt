package com.cadflow.nativecad.presentation

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cadflow.nativecad.data.vault.LocalVaultRepository
import com.cadflow.nativecad.domain.engine.*
import com.cadflow.nativecad.domain.model.*
import com.cadflow.nativecad.rendering.Camera2DState
import com.cadflow.nativecad.rendering.Orbit3DState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.*

enum class SideSheetType { NONE, LAYERS_BLOCKS, INSPECTOR, SEARCH, VAULT, EXPORT, BOQ, QSELECT, SETTINGS }

data class WorkspaceUiState(
    val document: CadDocument,
    val camera2D: Camera2DState = Camera2DState(),
    val orbit3D: Orbit3DState = Orbit3DState(),
    val is3DMode: Boolean = false,
    val viewMode3D: ViewMode3D = ViewMode3D.SHADED,
    val projection3D: CameraProjection = CameraProjection.PERSPECTIVE,
    val sunlightMode: Boolean = false,
    val showGrid: Boolean = true,
    val paperSpaceMode: Boolean = false,
    val orthoMode: Boolean = false,
    val polarMode: Boolean = true,
    val loupeEnabled: Boolean = true,
    val showHudStrip: Boolean = true,
    val showCliBar: Boolean = false,
    val language: AppLanguage = AppLanguage.EN,
    val fontStyle: AppFontStyle = AppFontStyle.GEOMETRIC,
    val activeCategory: ToolCategory = ToolCategory.VIEW,
    val activeTool: ActiveTool = ActiveTool.SELECT,
    val activeLayerName: String = "0",
    val activeColorArgb: Long? = null, // null => ByLayer
    val activeLinetype: Linetype = Linetype.CONTINUOUS,
    val activeLineWeight: Float = 1.6f,
    val activeSnapModes: Set<SnapMode> = setOf(SnapMode.ENDPOINT, SnapMode.MIDPOINT, SnapMode.CENTER, SnapMode.INTERSECTION),
    val measureUnit: MeasureUnit = MeasureUnit.M,
    val selectedEntityIds: Set<String> = emptySet(),
    val draftPoints: List<Vec2> = emptyList(),
    val lastReadout: String? = null,
    val markups: List<MarkupItem> = emptyList(),
    val diffResult: CadDiffResult? = null,
    val activeSheet: SideSheetType = SideSheetType.NONE,
    val searchQuery: String = "",
    val vaultProjects: List<VaultProject> = emptyList(),
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isLoading: Boolean = false,
    val statusMessage: String? = null
) {
    val selectedEntityId: String? get() = selectedEntityIds.firstOrNull()
}

class WorkspaceViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("cadflow_native_prefs", Context.MODE_PRIVATE)
    private val vaultRepo = LocalVaultRepository(application)
    private var viewportSize = IntSize(1080, 1920)
    private var cachedMesh3D: Mesh3DData? = null
    private var meshRevision = 0

    private val undoStack = ArrayDeque<CadDocument>()
    private val redoStack = ArrayDeque<CadDocument>()

    private val _uiState = MutableStateFlow(
        WorkspaceUiState(
            document = buildSampleEngineeringDoc(),
            vaultProjects = vaultRepo.loadProjects(),
            sunlightMode = prefs.getBoolean("sunlight", false),
            showGrid = prefs.getBoolean("grid", true),
            orthoMode = prefs.getBoolean("ortho", false),
            loupeEnabled = prefs.getBoolean("loupe", true),
            language = if (prefs.getString("lang", "en") == "ar") AppLanguage.AR else AppLanguage.EN,
            fontStyle = AppFontStyle.entries.getOrElse(prefs.getInt("font", 0)) { AppFontStyle.GEOMETRIC },
            measureUnit = MeasureUnit.entries.getOrElse(prefs.getInt("unit", 2)) { MeasureUnit.M }
        )
    )
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    private fun pushUndoSnapshot() {
        undoStack.addLast(_uiState.value.document)
        if (undoStack.size > 40) undoStack.removeFirst()
        redoStack.clear()
        cachedMesh3D = null
        meshRevision++
    }

    private fun commitDocument(newDoc: CadDocument, status: String? = null) {
        pushUndoSnapshot()
        _uiState.update {
            it.copy(
                document = newDoc,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusMessage = status ?: it.statusMessage
            )
        }
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_uiState.value.document)
        cachedMesh3D = null
        _uiState.update {
            it.copy(
                document = prev,
                selectedEntityIds = emptySet(),
                draftPoints = emptyList(),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusMessage = "Undo"
            )
        }
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_uiState.value.document)
        cachedMesh3D = null
        _uiState.update {
            it.copy(
                document = next,
                selectedEntityIds = emptySet(),
                draftPoints = emptyList(),
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                statusMessage = "Redo"
            )
        }
    }

    fun onViewportResized(size: IntSize) {
        val first = viewportSize.width == 1080 && viewportSize.height == 1920
        viewportSize = size
        if (first && size.width > 100) zoomToExtents()
    }

    fun updateCamera2D(cam: Camera2DState) = _uiState.update { it.copy(camera2D = cam) }
    fun updateOrbit3D(orbit: Orbit3DState) = _uiState.update { it.copy(orbit3D = orbit) }
    fun toggle3DMode() = _uiState.update { it.copy(is3DMode = !it.is3DMode) }
    fun setViewMode3D(mode: ViewMode3D) = _uiState.update { it.copy(viewMode3D = mode) }
    fun toggleProjection3D() = _uiState.update {
        it.copy(projection3D = if (it.projection3D == CameraProjection.PERSPECTIVE) CameraProjection.ORTHOGRAPHIC else CameraProjection.PERSPECTIVE)
    }

    fun setViewCubePreset(preset: ViewCubePreset) {
        _uiState.update {
            it.copy(
                is3DMode = true,
                orbit3D = it.orbit3D.copy(yawDeg = preset.yawDeg, pitchDeg = preset.pitchDeg),
                statusMessage = "View: ${preset.label}"
            )
        }
    }

    fun toggleSunlightMode() {
        val next = !_uiState.value.sunlightMode
        prefs.edit().putBoolean("sunlight", next).apply()
        _uiState.update { it.copy(sunlightMode = next) }
    }

    fun toggleGrid() {
        val next = !_uiState.value.showGrid
        prefs.edit().putBoolean("grid", next).apply()
        _uiState.update { it.copy(showGrid = next) }
    }

    fun toggleOrtho() {
        val next = !_uiState.value.orthoMode
        prefs.edit().putBoolean("ortho", next).apply()
        _uiState.update { it.copy(orthoMode = next) }
    }

    fun togglePolar() = _uiState.update { it.copy(polarMode = !it.polarMode) }

    fun toggleLoupe() {
        val next = !_uiState.value.loupeEnabled
        prefs.edit().putBoolean("loupe", next).apply()
        _uiState.update { it.copy(loupeEnabled = next) }
    }

    fun togglePaperSpace() = _uiState.update { it.copy(paperSpaceMode = !it.paperSpaceMode) }
    fun toggleHudStrip() = _uiState.update { it.copy(showHudStrip = !it.showHudStrip) }
    fun toggleCliBar() = _uiState.update { it.copy(showCliBar = !it.showCliBar) }

    fun setLanguage(lang: AppLanguage) {
        prefs.edit().putString("lang", lang.code).apply()
        _uiState.update { it.copy(language = lang) }
    }

    fun setFontStyle(style: AppFontStyle) {
        prefs.edit().putInt("font", style.ordinal).apply()
        _uiState.update { it.copy(fontStyle = style) }
    }

    fun setMeasureUnit(unit: MeasureUnit) {
        prefs.edit().putInt("unit", unit.ordinal).apply()
        _uiState.update { it.copy(measureUnit = unit) }
    }

    fun setActiveCategory(cat: ToolCategory) = _uiState.update { it.copy(activeCategory = cat) }

    fun setActiveTool(tool: ActiveTool) = _uiState.update {
        it.copy(activeTool = tool, draftPoints = emptyList(), lastReadout = null)
    }

    fun setActiveLayer(name: String) = _uiState.update { it.copy(activeLayerName = name) }
    fun setActiveColor(colorArgb: Long?) = _uiState.update { it.copy(activeColorArgb = colorArgb) }
    fun setActiveLinetype(lt: Linetype) = _uiState.update { it.copy(activeLinetype = lt) }
    fun setActiveLineWeight(lw: Float) = _uiState.update { it.copy(activeLineWeight = lw) }

    fun openSheet(sheet: SideSheetType) = _uiState.update {
        it.copy(activeSheet = if (it.activeSheet == sheet) SideSheetType.NONE else sheet)
    }

    fun updateSearchQuery(q: String) = _uiState.update { it.copy(searchQuery = q) }
    fun clearStatus() = _uiState.update { it.copy(statusMessage = null) }
    fun clearDiff() = _uiState.update { it.copy(diffResult = null) }
    fun clearSelection() = _uiState.update { it.copy(selectedEntityIds = emptySet()) }

    fun toggleSnapMode(mode: SnapMode) = _uiState.update { s ->
        val next = if (mode in s.activeSnapModes) s.activeSnapModes - mode else s.activeSnapModes + mode
        s.copy(activeSnapModes = next)
    }

    fun getOrBuild3DMesh(): Mesh3DData {
        val doc = _uiState.value.document
        cachedMesh3D?.let { if (it.name == "${doc.fileName}#$meshRevision") return it }
        val built = Mesh3DParser.extrudeCadDocument(doc)
        val tagged = built.copy(name = "${doc.fileName}#$meshRevision")
        cachedMesh3D = tagged
        return tagged
    }

    fun zoomToExtents() {
        val doc = _uiState.value.document
        val bb = CadGeometryEngine.computeSafeBounds(doc)
        val z = min((viewportSize.width * 0.78f) / bb.width, (viewportSize.height * 0.65f) / bb.height)
            .coerceIn(1e-6f, 1e6f)
        _uiState.update { it.copy(camera2D = Camera2DState(bb.center.x, bb.center.y, z)) }
    }

    fun zoomBy(factor: Float) {
        _uiState.update { s ->
            s.copy(camera2D = s.camera2D.copy(zoom = (s.camera2D.zoom * factor).coerceIn(1e-6f, 1e6f)))
        }
    }

    fun jumpToEntity(entity: CadEntity) {
        val bb = entity.bounds()
        val z = min((viewportSize.width * 0.45f) / bb.width, (viewportSize.height * 0.45f) / bb.height)
            .coerceIn(1e-4f, 1e4f)
        _uiState.update {
            it.copy(
                is3DMode = false,
                selectedEntityIds = setOf(entity.id),
                camera2D = Camera2DState(bb.center.x, bb.center.y, z),
                activeSheet = SideSheetType.NONE
            )
        }
    }

    fun openFileUri(uri: Uri, asRevisionCompare: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, statusMessage = null) }
            val result = CadFileLoader.loadFromUri(getApplication(), uri)
            result.onSuccess { loadedDoc ->
                if (asRevisionCompare) {
                    val diff = CadDiffEngine.compare(_uiState.value.document, loadedDoc)
                    _uiState.update {
                        it.copy(
                            diffResult = diff,
                            isLoading = false,
                            activeSheet = SideSheetType.NONE,
                            statusMessage = "Diff: +${diff.added.size} added, -${diff.removed.size} removed"
                        )
                    }
                } else {
                    cachedMesh3D = null
                    undoStack.clear()
                    redoStack.clear()
                    val proj = VaultProject(
                        id = UUID.randomUUID().toString(),
                        name = loadedDoc.fileName,
                        folder = "Local Vault",
                        uriString = uri.toString(),
                        format = loadedDoc.format,
                        pinned = false,
                        lastOpenedMillis = System.currentTimeMillis(),
                        entityCount = loadedDoc.entities.size
                    )
                    vaultRepo.upsertProject(proj)
                    _uiState.update {
                        it.copy(
                            document = loadedDoc,
                            activeLayerName = loadedDoc.layers.firstOrNull()?.name ?: "0",
                            is3DMode = loadedDoc.mesh3D != null && loadedDoc.entities.isEmpty(),
                            diffResult = null,
                            selectedEntityIds = emptySet(),
                            draftPoints = emptyList(),
                            canUndo = false,
                            canRedo = false,
                            vaultProjects = vaultRepo.loadProjects(),
                            isLoading = false,
                            activeSheet = SideSheetType.NONE,
                            statusMessage = "Opened ${loadedDoc.fileName} (${loadedDoc.entities.size} entities)"
                        )
                    }
                    zoomToExtents()
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, statusMessage = err.message ?: "Failed to open CAD file")
                }
            }
        }
    }

    fun createNewBlankDrawing() {
        cachedMesh3D = null
        undoStack.clear()
        redoStack.clear()
        val blank = CadDocument(
            id = UUID.randomUUID().toString(),
            fileName = "Untitled_${System.currentTimeMillis() % 1000}.dxf",
            format = "DXF",
            layers = listOf(
                CadLayer("0", 0xFFF8FAFC, true, false, 1.6f),
                CadLayer("A-WALL", 0xFF38BDF8, true, false, 2.4f),
                CadLayer("A-DIM", 0xFF34D399, true, false, 1.2f)
            ),
            entities = emptyList()
        )
        _uiState.update {
            it.copy(
                document = blank,
                activeLayerName = "A-WALL",
                selectedEntityIds = emptySet(),
                draftPoints = emptyList(),
                markups = emptyList(),
                diffResult = null,
                is3DMode = false,
                canUndo = false,
                canRedo = false,
                camera2D = Camera2DState(0f, 0f, 55f),
                activeSheet = SideSheetType.NONE,
                statusMessage = "New blank drawing ready"
            )
        }
    }

    fun onWorldTap(pt: Vec2, snap: SnapResult?) {
        val s = _uiState.value
        val doc = s.document
        val layer = s.activeLayerName.ifBlank { doc.layers.firstOrNull()?.name ?: "0" }

        when (s.activeTool) {
            ActiveTool.SELECT -> {
                val vis = doc.layers.filter { it.visible && !it.locked }.map { it.name }.toSet()
                val tol = 28f / s.camera2D.zoom
                val hit = CadGeometryEngine.hitTestEntity(pt, doc.entities, vis, tol)
                _uiState.update {
                    it.copy(
                        selectedEntityIds = if (hit != null) setOf(hit.id) else emptySet(),
                        lastReadout = hit?.let { e -> "${e.typeLabel()} • Layer: ${e.layer}" }
                    )
                }
            }

            // === 2D CAD DRAFTING ===
            ActiveTool.DRAW_LINE -> {
                val pts = s.draftPoints + pt
                if (pts.size >= 2) {
                    val line = CadEntity.Line(CadEditingEngine.newId(), layer, s.activeColorArgb, s.activeLineWeight, 0f, 2.8f, pts[0], pts[1], s.activeLinetype)
                    commitDocument(doc.copy(entities = doc.entities + line))
                    _uiState.update {
                        it.copy(
                            draftPoints = listOf(pts[1]),
                            lastReadout = "LINE: ${s.measureUnit.formatLength(line.length())}"
                        )
                    }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap end point or enter Length/Angle") }
                }
            }

            ActiveTool.DRAW_POLYLINE, ActiveTool.DRAW_HATCH -> {
                val pts = s.draftPoints + pt
                _uiState.update {
                    it.copy(
                        draftPoints = pts,
                        lastReadout = if (s.activeTool == ActiveTool.DRAW_HATCH) "Hatch pts: ${pts.size} (Tap Finish)" else "Polyline pts: ${pts.size} (Tap Finish)"
                    )
                }
            }

            ActiveTool.DRAW_RECT -> {
                val pts = s.draftPoints + pt
                if (pts.size >= 2) {
                    val a = pts[0]; val b = pts[1]
                    val rect = CadEntity.Polyline(
                        CadEditingEngine.newId(), layer, s.activeColorArgb, s.activeLineWeight, 0f, 2.8f,
                        listOf(Vec2(a.x, a.y), Vec2(b.x, a.y), Vec2(b.x, b.y), Vec2(a.x, b.y)),
                        closed = true, linetype = s.activeLinetype
                    )
                    commitDocument(doc.copy(entities = doc.entities + rect))
                    _uiState.update { it.copy(draftPoints = emptyList(), lastReadout = "RECT: ${s.measureUnit.formatArea(rect.area())}") }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap opposite corner") }
                }
            }

            ActiveTool.DRAW_CIRCLE -> {
                val pts = s.draftPoints + pt
                if (pts.size >= 2) {
                    val r = max(0.05f, pts[0].distanceTo(pts[1]))
                    val c = CadEntity.Circle(CadEditingEngine.newId(), layer, s.activeColorArgb, s.activeLineWeight, 0f, 2.8f, pts[0], r, s.activeLinetype)
                    commitDocument(doc.copy(entities = doc.entities + c))
                    _uiState.update { it.copy(draftPoints = emptyList(), lastReadout = "CIRCLE R=${s.measureUnit.formatLength(r)}") }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap radius point") }
                }
            }

            ActiveTool.DRAW_ARC -> {
                val pts = s.draftPoints + pt
                if (pts.size >= 3) {
                    val arcData = CadEditingEngine.compute3PtArc(pts[0], pts[1], pts[2])
                    if (arcData != null) {
                        val (center, r, angles) = arcData
                        val arc = CadEntity.Arc(CadEditingEngine.newId(), layer, s.activeColorArgb, s.activeLineWeight, 0f, 0f, center, r, angles.first, angles.second, s.activeLinetype)
                        commitDocument(doc.copy(entities = doc.entities + arc))
                        _uiState.update { it.copy(draftPoints = emptyList(), lastReadout = "ARC R=${s.measureUnit.formatLength(r)}") }
                    } else {
                        _uiState.update { it.copy(draftPoints = emptyList(), statusMessage = "Points are collinear") }
                    }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Arc point ${pts.size}/3") }
                }
            }

            ActiveTool.DRAW_POLYGON -> {
                val pts = s.draftPoints + pt
                if (pts.size >= 2) {
                    val polyPts = CadEditingEngine.createPolygonPoints(pts[0], pts[1], 6)
                    val poly = CadEntity.Polyline(CadEditingEngine.newId(), layer, s.activeColorArgb, s.activeLineWeight, 0f, 2.8f, polyPts, closed = true, linetype = s.activeLinetype)
                    commitDocument(doc.copy(entities = doc.entities + poly))
                    _uiState.update { it.copy(draftPoints = emptyList(), lastReadout = "POLYGON (6 sides)") }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap outer radius") }
                }
            }

            ActiveTool.DRAW_TEXT -> {
                val txt = CadEntity.TextAnnotation(CadEditingEngine.newId(), layer, s.activeColorArgb, 1.4f, 0f, 0f, pt, "NOTE ${doc.entities.size + 1}", 0.45f)
                commitDocument(doc.copy(entities = doc.entities + txt))
                _uiState.update { it.copy(selectedEntityIds = setOf(txt.id), lastReadout = "Placed text annotation") }
            }

            // === 2D CAD MODIFY ===
            ActiveTool.MODIFY_MOVE, ActiveTool.MODIFY_COPY -> {
                if (s.selectedEntityIds.isEmpty()) {
                    _uiState.update { it.copy(statusMessage = "Select an entity first") }
                    return
                }
                val pts = s.draftPoints + pt
                if (pts.size >= 2) {
                    val dx = pts[1].x - pts[0].x
                    val dy = pts[1].y - pts[0].y
                    val isCopy = s.activeTool == ActiveTool.MODIFY_COPY
                    val nextEntities = if (isCopy) {
                        doc.entities + doc.entities.filter { it.id in s.selectedEntityIds }.map { CadEditingEngine.translateEntity(it, dx, dy, newIdentity = true) }
                    } else {
                        doc.entities.map { if (it.id in s.selectedEntityIds) CadEditingEngine.translateEntity(it, dx, dy) else it }
                    }
                    commitDocument(doc.copy(entities = nextEntities), if (isCopy) "Copied selection" else "Moved selection")
                    _uiState.update { it.copy(draftPoints = emptyList(), activeTool = ActiveTool.SELECT) }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap destination point") }
                }
            }

            ActiveTool.MODIFY_ROTATE -> {
                if (s.selectedEntityIds.isEmpty()) {
                    _uiState.update { it.copy(statusMessage = "Select an entity first") }
                    return
                }
                val next = doc.entities.map { if (it.id in s.selectedEntityIds) CadEditingEngine.rotateEntity(it, pt, 45f) else it }
                commitDocument(doc.copy(entities = next), "Rotated +45° around tap")
            }

            ActiveTool.MODIFY_SCALE -> {
                if (s.selectedEntityIds.isEmpty()) {
                    _uiState.update { it.copy(statusMessage = "Select an entity first") }
                    return
                }
                val next = doc.entities.map { if (it.id in s.selectedEntityIds) CadEditingEngine.scaleEntity(it, pt, 1.25f) else it }
                commitDocument(doc.copy(entities = next), "Scaled 1.25× from tap")
            }

            ActiveTool.MODIFY_MIRROR -> {
                if (s.selectedEntityIds.isEmpty()) {
                    _uiState.update { it.copy(statusMessage = "Select an entity first") }
                    return
                }
                val pts = s.draftPoints + pt
                if (pts.size >= 2) {
                    val mirrored = doc.entities.filter { it.id in s.selectedEntityIds }.map { CadEditingEngine.mirrorEntity(it, pts[0], pts[1]) }
                    commitDocument(doc.copy(entities = doc.entities + mirrored), "Mirrored selection")
                    _uiState.update { it.copy(draftPoints = emptyList(), activeTool = ActiveTool.SELECT) }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap second mirror axis point") }
                }
            }

            ActiveTool.MODIFY_OFFSET -> {
                val vis = doc.layers.filter { it.visible && !it.locked }.map { it.name }.toSet()
                val hit = CadGeometryEngine.hitTestEntity(pt, doc.entities, vis, 30f / s.camera2D.zoom)
                if (hit != null) {
                    val off = CadEditingEngine.offsetEntity(hit, 0.5f)
                    commitDocument(doc.copy(entities = doc.entities + off), "Offset +0.50m created")
                }
            }

            ActiveTool.MODIFY_TRIM -> {
                val vis = doc.layers.filter { it.visible && !it.locked }.map { it.name }.toSet()
                val hit = CadGeometryEngine.hitTestEntity(pt, doc.entities, vis, 30f / s.camera2D.zoom)
                if (hit != null) {
                    commitDocument(doc.copy(entities = doc.entities.filterNot { it.id == hit.id }), "Trimmed/Removed ${hit.typeLabel()}")
                }
            }

            // === PRECISION MEASURE ===
            ActiveTool.MEASURE_DISTANCE -> {
                val pts = s.draftPoints + pt
                if (pts.size >= 2) {
                    val d = pts[0].distanceTo(pts[1])
                    val dx = abs(pts[1].x - pts[0].x)
                    val dy = abs(pts[1].y - pts[0].y)
                    val snapTag = snap?.mode?.label?.let { " [$it]" } ?: ""
                    _uiState.update {
                        it.copy(
                            draftPoints = emptyList(),
                            lastReadout = "Dist: ${s.measureUnit.formatLength(d)}  (ΔX ${s.measureUnit.formatLength(dx)}, ΔY ${s.measureUnit.formatLength(dy)})$snapTag"
                        )
                    }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap 2nd point for distance") }
                }
            }

            ActiveTool.MEASURE_AREA -> {
                val pts = s.draftPoints + pt
                val area = CadGeometryEngine.polygonArea(pts)
                val readout = if (pts.size >= 3) "Area: ${s.measureUnit.formatArea(area)} (${pts.size} pts)" else "Tap ${3 - pts.size} more points"
                _uiState.update { it.copy(draftPoints = pts, lastReadout = readout) }
            }

            ActiveTool.MEASURE_ANGLE -> {
                val pts = s.draftPoints + pt
                if (pts.size >= 3) {
                    val deg = CadGeometryEngine.angleDegrees(pts[0], pts[1], pts[2])
                    _uiState.update { it.copy(draftPoints = emptyList(), lastReadout = "Angle: %.2f°".format(deg)) }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap point ${pts.size + 1}/3") }
                }
            }

            ActiveTool.MEASURE_RADIUS -> {
                val vis = doc.layers.filter { it.visible }.map { it.name }.toSet()
                val hit = CadGeometryEngine.hitTestEntity(pt, doc.entities, vis, 34f / s.camera2D.zoom)
                val msg = when (hit) {
                    is CadEntity.Circle -> "Radius: ${s.measureUnit.formatLength(hit.radius)}  •  Dia: ${s.measureUnit.formatLength(hit.radius * 2f)}"
                    is CadEntity.Arc -> "Arc Radius: ${s.measureUnit.formatLength(hit.radius)}  •  Len: ${s.measureUnit.formatLength(hit.arcLength())}"
                    else -> "Tap a Circle or Arc to inspect radius"
                }
                _uiState.update { it.copy(lastReadout = msg) }
            }

            // === NON-DESTRUCTIVE MARKUP ===
            ActiveTool.MARKUP_CALLOUT -> {
                val pts = s.draftPoints + pt
                if (pts.size >= 2) {
                    val item = MarkupItem.Callout(UUID.randomUUID().toString(), 0xFFFB7185, pts[0], pts[1], "VERIFY #${s.markups.size + 1}")
                    _uiState.update { it.copy(draftPoints = emptyList(), markups = it.markups + item, lastReadout = "Callout added") }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap label position") }
                }
            }

            ActiveTool.MARKUP_REVCLOUD -> {
                val pts = s.draftPoints + pt
                if (pts.size >= 2) {
                    val item = MarkupItem.RevCloud(UUID.randomUUID().toString(), 0xFFFBBF24, pts[0], pts[1])
                    _uiState.update { it.copy(draftPoints = emptyList(), markups = it.markups + item, lastReadout = "Revision cloud added") }
                } else {
                    _uiState.update { it.copy(draftPoints = pts, lastReadout = "Tap opposite cloud corner") }
                }
            }

            ActiveTool.MARKUP_PIN -> {
                val item = MarkupItem.PinNote(UUID.randomUUID().toString(), 0xFF34D399, pt, "Field Pin #${s.markups.size + 1}")
                _uiState.update { it.copy(markups = it.markups + item, lastReadout = "Field pin placed") }
            }
        }
    }

    fun finishCurrentDraft(closeLoop: Boolean = false) {
        val s = _uiState.value
        val pts = s.draftPoints
        if (pts.size >= 2 && (s.activeTool == ActiveTool.DRAW_POLYLINE || s.activeTool == ActiveTool.DRAW_HATCH)) {
            val isHatch = s.activeTool == ActiveTool.DRAW_HATCH
            val poly = CadEntity.Polyline(
                CadEditingEngine.newId(), s.activeLayerName, s.activeColorArgb, s.activeLineWeight, 0f, 2.8f,
                pts, closed = closeLoop || isHatch, linetype = s.activeLinetype, filled = isHatch
            )
            commitDocument(s.document.copy(entities = s.document.entities + poly), if (isHatch) "Hatch created" else "Polyline finished")
        }
        _uiState.update { it.copy(draftPoints = emptyList()) }
    }

    fun applyDynamicInput(lengthStr: String, angleStr: String) {
        val len = lengthStr.toFloatOrNull() ?: return
        val ang = angleStr.toFloatOrNull() ?: 0f
        val s = _uiState.value
        val anchor = s.draftPoints.lastOrNull() ?: Vec2(s.camera2D.centerX, s.camera2D.centerY)
        val meters = len / s.measureUnit.fromMeters
        val rad = Math.toRadians(ang.toDouble())
        val nextPt = Vec2(anchor.x + (cos(rad) * meters).toFloat(), anchor.y + (sin(rad) * meters).toFloat())
        if (s.draftPoints.isEmpty()) {
            _uiState.update { it.copy(draftPoints = listOf(anchor)) }
        }
        onWorldTap(nextPt, null)
    }

    // === SELECTION QUICK ACTIONS ===
    fun deleteSelected() {
        val ids = _uiState.value.selectedEntityIds
        if (ids.isEmpty()) return
        val next = _uiState.value.document.entities.filterNot { it.id in ids }
        commitDocument(_uiState.value.document.copy(entities = next), "Deleted ${ids.size} entity(s)")
        _uiState.update { it.copy(selectedEntityIds = emptySet()) }
    }

    fun quickRotateSelected(deg: Float = 90f) {
        val ids = _uiState.value.selectedEntityIds
        if (ids.isEmpty()) return
        val next = _uiState.value.document.entities.map {
            if (it.id in ids) CadEditingEngine.rotateEntity(it, it.bounds().center, deg) else it
        }
        commitDocument(_uiState.value.document.copy(entities = next), "Rotated ${deg.toInt()}°")
    }

    fun quickOffsetSelected(dist: Float = 0.5f) {
        val ids = _uiState.value.selectedEntityIds
        if (ids.isEmpty()) return
        val added = _uiState.value.document.entities.filter { it.id in ids }.map { CadEditingEngine.offsetEntity(it, dist) }
        commitDocument(_uiState.value.document.copy(entities = _uiState.value.document.entities + added), "Offset +${dist}m")
    }

    fun explodeSelected() {
        val ids = _uiState.value.selectedEntityIds
        if (ids.isEmpty()) return
        val next = _uiState.value.document.entities.flatMap {
            if (it.id in ids) CadEditingEngine.explodeEntity(it) else listOf(it)
        }
        commitDocument(_uiState.value.document.copy(entities = next), "Exploded selection")
        _uiState.update { it.copy(selectedEntityIds = emptySet()) }
    }

    fun updateSelectedStyle(
        colorArgb: Long? = null,
        changeColor: Boolean = false,
        linetype: Linetype? = null,
        lineWeight: Float? = null,
        extrusionHeight: Float? = null
    ) {
        val ids = _uiState.value.selectedEntityIds
        if (ids.isEmpty()) {
            if (changeColor) setActiveColor(colorArgb)
            if (linetype != null) setActiveLinetype(linetype)
            if (lineWeight != null) setActiveLineWeight(lineWeight)
            return
        }
        val next = _uiState.value.document.entities.map {
            if (it.id in ids) CadEditingEngine.updateStyle(it, colorArgb, changeColor, linetype, lineWeight, extrusionHeight) else it
        }
        commitDocument(_uiState.value.document.copy(entities = next), "Updated properties")
    }

    fun insertStandardBlock(type: StandardBlockType) {
        val s = _uiState.value
        val center = Vec2(s.camera2D.centerX, s.camera2D.centerY)
        val ents = CadEditingEngine.createStandardBlockEntities(type, center, s.activeLayerName, s.activeColorArgb)
        commitDocument(s.document.copy(entities = s.document.entities + ents), "Inserted ${type.labelEn}")
        _uiState.update { it.copy(activeSheet = SideSheetType.NONE) }
    }

    fun add3DPrimitive(isCylinder: Boolean) {
        val s = _uiState.value
        val c = Vec2(s.camera2D.centerX, s.camera2D.centerY)
        val ent: CadEntity = if (isCylinder) {
            CadEntity.Circle(CadEditingEngine.newId(), s.activeLayerName, 0xFF34D399, 2f, 0f, 3.2f, c, 0.9f)
        } else {
            CadEntity.Polyline(
                CadEditingEngine.newId(), s.activeLayerName, 0xFF38BDF8, 2f, 0f, 3.0f,
                listOf(Vec2(c.x - 1f, c.y - 1f), Vec2(c.x + 1f, c.y - 1f), Vec2(c.x + 1f, c.y + 1f), Vec2(c.x - 1f, c.y + 1f)),
                closed = true
            )
        }
        commitDocument(s.document.copy(entities = s.document.entities + ent), if (isCylinder) "Added 3D Cylinder" else "Added 3D Box")
    }

    // === LAYERS ===
    fun addNewLayer(name: String, colorArgb: Long = 0xFF38BDF8) {
        val clean = name.trim().ifBlank { "LAYER-${_uiState.value.document.layers.size + 1}" }
        val doc = _uiState.value.document
        if (doc.layers.any { it.name.equals(clean, ignoreCase = true) }) return
        commitDocument(doc.copy(layers = doc.layers + CadLayer(clean, colorArgb, true, false, 1.6f)), "Added layer $clean")
        setActiveLayer(clean)
    }

    fun toggleLayerVisibility(layerName: String) {
        cachedMesh3D = null
        _uiState.update { s ->
            val updated = s.document.layers.map { if (it.name == layerName) it.copy(visible = !it.visible) else it }
            s.copy(document = s.document.copy(layers = updated))
        }
    }

    fun toggleLayerLock(layerName: String) {
        _uiState.update { s ->
            val updated = s.document.layers.map { if (it.name == layerName) it.copy(locked = !it.locked) else it }
            s.copy(document = s.document.copy(layers = updated))
        }
    }

    fun isolateLayer(layerName: String) {
        cachedMesh3D = null
        _uiState.update { s ->
            val updated = s.document.layers.map { it.copy(visible = it.name == layerName) }
            s.copy(document = s.document.copy(layers = updated), activeLayerName = layerName)
        }
    }

    fun showAllLayers() {
        cachedMesh3D = null
        _uiState.update { s ->
            val updated = s.document.layers.map { it.copy(visible = true) }
            s.copy(document = s.document.copy(layers = updated))
        }
    }

    // === QSELECT ===
    fun runQSelect(typeFilter: String?, layerFilter: String?) {
        val matched = _uiState.value.document.entities.filter { e ->
            val okType = typeFilter == null || e.typeLabel().startsWith(typeFilter, ignoreCase = true)
            val okLayer = layerFilter == null || e.layer == layerFilter
            okType && okLayer
        }.map { it.id }.toSet()
        _uiState.update {
            it.copy(
                selectedEntityIds = matched,
                activeSheet = SideSheetType.NONE,
                statusMessage = "QSelect: ${matched.size} entities selected"
            )
        }
    }

    // === CLI COMMAND INTERPRETER ===
    fun executeCliCommand(raw: String) {
        val cmd = raw.trim().uppercase()
        if (cmd.isEmpty()) return
        when (cmd) {
            "L", "LINE" -> setActiveTool(ActiveTool.DRAW_LINE)
            "PL", "PLINE", "POLYLINE" -> setActiveTool(ActiveTool.DRAW_POLYLINE)
            "REC", "RECT", "RECTANGLE" -> setActiveTool(ActiveTool.DRAW_RECT)
            "C", "CIRCLE" -> setActiveTool(ActiveTool.DRAW_CIRCLE)
            "A", "ARC" -> setActiveTool(ActiveTool.DRAW_ARC)
            "POL", "POLYGON" -> setActiveTool(ActiveTool.DRAW_POLYGON)
            "T", "TEXT", "MTEXT" -> setActiveTool(ActiveTool.DRAW_TEXT)
            "H", "HATCH" -> setActiveTool(ActiveTool.DRAW_HATCH)
            "M", "MOVE" -> setActiveTool(ActiveTool.MODIFY_MOVE)
            "CO", "CP", "COPY" -> setActiveTool(ActiveTool.MODIFY_COPY)
            "RO", "ROTATE" -> quickRotateSelected(45f)
            "SC", "SCALE" -> setActiveTool(ActiveTool.MODIFY_SCALE)
            "MI", "MIRROR" -> setActiveTool(ActiveTool.MODIFY_MIRROR)
            "O", "OFFSET" -> setActiveTool(ActiveTool.MODIFY_OFFSET)
            "TR", "TRIM" -> setActiveTool(ActiveTool.MODIFY_TRIM)
            "X", "EXPLODE" -> explodeSelected()
            "E", "DEL", "ERASE" -> deleteSelected()
            "DI", "DIST" -> setActiveTool(ActiveTool.MEASURE_DISTANCE)
            "AA", "AREA" -> setActiveTool(ActiveTool.MEASURE_AREA)
            "Z", "ZE", "FIT" -> zoomToExtents()
            "U", "UNDO" -> undo()
            "REDO" -> redo()
            "3D" -> toggle3DMode()
            "TOP" -> setViewCubePreset(ViewCubePreset.TOP)
            "ISO" -> setViewCubePreset(ViewCubePreset.ISO)
            "ORTHO", "F8" -> toggleOrtho()
            "GRID", "F7" -> toggleGrid()
            "LOUPE" -> toggleLoupe()
            "PAPER" -> _uiState.update { it.copy(paperSpaceMode = true) }
            "MODEL" -> _uiState.update { it.copy(paperSpaceMode = false) }
            "BOQ" -> openSheet(SideSheetType.BOQ)
            "LA", "LAYERS" -> openSheet(SideSheetType.LAYERS_BLOCKS)
            "QS", "QSELECT" -> openSheet(SideSheetType.QSELECT)
            "SUN" -> toggleSunlightMode()
            "AR" -> setLanguage(AppLanguage.AR)
            "EN" -> setLanguage(AppLanguage.EN)
            "ESC", "CANCEL" -> setActiveTool(ActiveTool.SELECT)
            else -> _uiState.update { it.copy(statusMessage = "Unknown CLI command: $cmd") }
        }
    }

    fun togglePinProject(id: String) {
        vaultRepo.togglePin(id)
        _uiState.update { it.copy(vaultProjects = vaultRepo.loadProjects()) }
    }

    fun exportToUri(uri: Uri, format: String) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val s = _uiState.value
                val bytes = when (format) {
                    "PNG" -> CadExporter.exportPngBytes(s.document, s.markups, s.sunlightMode)
                    "PDF" -> CadExporter.exportPdfBytes(s.document, s.markups)
                    "SVG" -> CadEditingEngine.exportSvgString(s.document).toByteArray(Charsets.UTF_8)
                    "OBJ" -> CadEditingEngine.exportObjString(getOrBuild3DMesh()).toByteArray(Charsets.UTF_8)
                    "CSV" -> CadEditingEngine.exportBoqCsv(CadEditingEngine.computeBoq(s.document), s.measureUnit).toByteArray(Charsets.UTF_8)
                    else -> CadExporter.exportDxfString(s.document).toByteArray(Charsets.UTF_8)
                }
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: error("Cannot write to selected file")
            }.onSuccess {
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(activeSheet = SideSheetType.NONE, statusMessage = "Exported $format successfully") }
                }
            }.onFailure { err ->
                withContext(Dispatchers.Main) {
                    _uiState.update { it.copy(statusMessage = "Export failed: ${err.message}") }
                }
            }
        }
    }
}

private fun buildSampleEngineeringDoc(): CadDocument {
    val layers = listOf(
        CadLayer("A-WALL", 0xFFF8FAFC, true, false, 2.6f),
        CadLayer("A-DOOR", 0xFF38BDF8, true, false, 1.8f),
        CadLayer("S-COLS", 0xFFFBBF24, true, false, 2.2f),
        CadLayer("M-HVAC", 0xFF34D399, true, false, 1.6f, Linetype.DASHED),
        CadLayer("A-ANNO", 0xFFA78BFA, true, false, 1.3f)
    )
    val entities = listOf(
        CadEntity.Polyline("w1", "A-WALL", null, 2.6f, 0f, 3.2f, listOf(Vec2(0f, 0f), Vec2(12f, 0f), Vec2(12f, 8f), Vec2(0f, 8f)), closed = true),
        CadEntity.Line("w2", "A-WALL", null, 2.2f, 0f, 3.2f, Vec2(6.5f, 0f), Vec2(6.5f, 8f)),
        CadEntity.Line("w3", "A-WALL", null, 2.2f, 0f, 3.2f, Vec2(6.5f, 4.2f), Vec2(12f, 4.2f)),
        CadEntity.Arc("d1", "A-DOOR", null, 1.8f, 0f, 0f, Vec2(2.0f, 0f), 1.1f, 0f, 90f, Linetype.DASHED),
        CadEntity.Line("d1l", "A-DOOR", null, 2.0f, 0f, 2.2f, Vec2(2.0f, 0f), Vec2(2.0f, 1.1f)),
        CadEntity.Circle("c1", "S-COLS", null, 2.2f, 0f, 3.4f, Vec2(0.4f, 0.4f), 0.25f, filled = true),
        CadEntity.Circle("c2", "S-COLS", null, 2.2f, 0f, 3.4f, Vec2(11.6f, 0.4f), 0.25f, filled = true),
        CadEntity.Circle("c3", "S-COLS", null, 2.2f, 0f, 3.4f, Vec2(11.6f, 7.6f), 0.25f, filled = true),
        CadEntity.Circle("c4", "S-COLS", null, 2.2f, 0f, 3.4f, Vec2(0.4f, 7.6f), 0.25f, filled = true),
        CadEntity.Polyline("h1", "M-HVAC", null, 1.6f, 2.7f, 0.35f, listOf(Vec2(1.2f, 6.4f), Vec2(10.8f, 6.4f), Vec2(10.8f, 2.1f)), closed = false, linetype = Linetype.DASHED),
        CadEntity.TextAnnotation("t1", "A-ANNO", null, 1.3f, 0f, 0f, Vec2(1.6f, 4.1f), "MAIN ENGINEERING HALL", 0.42f),
        CadEntity.TextAnnotation("t2", "A-ANNO", null, 1.3f, 0f, 0f, Vec2(7.6f, 6.0f), "CONTROL LAB", 0.38f),
        CadEntity.BlockInsert("b1", "S-COLS", null, 1.5f, 0f, 0f, "STRUCT_GRID_A1", Vec2(6.5f, 4.2f), attributes = mapOf("GRID" to "B-2", "ELEV" to "+3.20m"))
    )
    return CadDocument(
        id = "starter-flagship",
        fileName = "Engineering_Hall_Rev04.dwg",
        format = "DWG (Native)",
        layers = layers,
        entities = entities,
        metadata = mapOf("Engine" to "CadFlow Native 120Hz", "DWG Decoder" to "Offline AC1015-AC1032")
    )
}
