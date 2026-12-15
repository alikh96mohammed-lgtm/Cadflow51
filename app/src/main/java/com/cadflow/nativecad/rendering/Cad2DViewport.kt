package com.cadflow.nativecad.rendering

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import com.cadflow.nativecad.domain.engine.CadEditingEngine
import com.cadflow.nativecad.domain.engine.CadGeometryEngine
import com.cadflow.nativecad.domain.model.*
import kotlin.math.*

data class Camera2DState(
    val centerX: Float = 0f,
    val centerY: Float = 0f,
    val zoom: Float = 60f
)

@Composable
fun Cad2DViewport(
    document: CadDocument,
    camera: Camera2DState,
    sunlightMode: Boolean,
    showGrid: Boolean,
    paperSpaceMode: Boolean,
    orthoMode: Boolean,
    polarMode: Boolean,
    loupeEnabled: Boolean,
    activeTool: ActiveTool,
    activeSnapModes: Set<SnapMode>,
    selectedEntityIds: Set<String>,
    draftPoints: List<Vec2>,
    markups: List<MarkupItem>,
    diffResult: CadDiffResult?,
    measureUnit: MeasureUnit,
    onCameraChange: (Camera2DState) -> Unit,
    onViewportSize: (IntSize) -> Unit,
    onWorldTap: (Vec2, SnapResult?) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    var lastSnap by remember { mutableStateOf<SnapResult?>(null) }
    var lastPointerWorld by remember { mutableStateOf<Vec2?>(null) }

    val latestCamera by rememberUpdatedState(camera)
    val latestDoc by rememberUpdatedState(document)
    val latestSnapModes by rememberUpdatedState(activeSnapModes)
    val latestOrtho by rememberUpdatedState(orthoMode)
    val latestPolar by rememberUpdatedState(polarMode)
    val latestDraft by rememberUpdatedState(draftPoints)
    val latestTap by rememberUpdatedState(onWorldTap)

    val visibleLayers = remember(document.layers) {
        document.layers.filter { it.visible }.map { it.name }.toSet()
    }
    val layerColors = remember(document.layers) {
        document.layers.associate { it.name to it.colorArgb }
    }

    val textPaint = remember(sunlightMode) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = 26f
        }
    }

    fun screenToWorld(pos: Offset, cam: Camera2DState, size: IntSize): Vec2 {
        val wx = (pos.x - size.width * 0.5f) / cam.zoom + cam.centerX
        val wy = (size.height * 0.5f - pos.y) / cam.zoom + cam.centerY
        return Vec2(wx, wy)
    }

    fun worldToScreen(pt: Vec2, cam: Camera2DState, size: IntSize): Offset {
        val sx = (pt.x - cam.centerX) * cam.zoom + size.width * 0.5f
        val sy = size.height * 0.5f - (pt.y - cam.centerY) * cam.zoom
        return Offset(sx, sy)
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged {
                canvasSize = it
                onViewportSize(it)
            }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoomFactor, _ ->
                    val cam = latestCamera
                    val oldZoom = cam.zoom
                    val newZoom = (oldZoom * zoomFactor).coerceIn(1e-6f, 1e6f)
                    val cx = canvasSize.width * 0.5f
                    val cy = canvasSize.height * 0.5f
                    val worldBeforeX = (centroid.x - cx) / oldZoom + cam.centerX
                    val worldBeforeY = (cy - centroid.y) / oldZoom + cam.centerY
                    val nextCenterX = worldBeforeX - (centroid.x + pan.x - cx) / newZoom
                    val nextCenterY = worldBeforeY + (centroid.y + pan.y - cy) / newZoom
                    onCameraChange(Camera2DState(nextCenterX, nextCenterY, newZoom))
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { tapOffset ->
                    val cam = latestCamera
                    var worldPt = screenToWorld(tapOffset, cam, canvasSize)
                    val aperture = 36f / cam.zoom
                    val vis = latestDoc.layers.filter { it.visible }.map { it.name }.toSet()
                    val snap = CadGeometryEngine.findBestSnap(
                        pointerWorld = worldPt,
                        entities = latestDoc.entities,
                        visibleLayers = vis,
                        activeModes = latestSnapModes,
                        apertureWorld = aperture
                    )
                    if (snap != null) {
                        worldPt = snap.point
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } else if (latestDraft.isNotEmpty()) {
                        val anchor = latestDraft.last()
                        if (latestOrtho) worldPt = CadEditingEngine.applyOrtho(anchor, worldPt)
                        else if (latestPolar) worldPt = CadEditingEngine.applyPolar(anchor, worldPt)
                    }
                    lastSnap = snap
                    lastPointerWorld = worldPt
                    latestTap(worldPt, snap)
                }
            }
    ) {
        val bg = if (paperSpaceMode) Color(0xFFF8FAFC)
        else if (sunlightMode) Color(0xFFF8FAFC)
        else Color(0xFF05080F)
        drawRect(bg)

        val halfW = size.width * 0.5f / camera.zoom
        val halfH = size.height * 0.5f / camera.zoom
        val viewBox = BoundingBox2D(
            camera.centerX - halfW, camera.centerY - halfH,
            camera.centerX + halfW, camera.centerY + halfH
        )

        // 1. Futuristic Adaptive Engineering Grid
        if (showGrid && !paperSpaceMode) {
            drawAdaptiveGrid(camera, viewBox, sunlightMode, canvasSize)
        }

        // 2. Paper Space A4 Layout Border & Title Block
        if (paperSpaceMode) {
            val m = 24f
            drawRect(
                color = Color(0xFF0F172A),
                topLeft = Offset(m, m),
                size = Size(size.width - m * 2, size.height - m * 2),
                style = Stroke(width = 3f)
            )
            drawRect(
                color = Color(0xFF334155),
                topLeft = Offset(m + 8f, m + 8f),
                size = Size(size.width - (m + 8f) * 2, size.height - (m + 8f) * 2),
                style = Stroke(width = 1.2f)
            )
            // Bottom-right Title Block
            val tbW = min(320f, size.width * 0.48f)
            val tbH = 74f
            val tbX = size.width - m - 8f - tbW
            val tbY = size.height - m - 8f - tbH
            drawRect(Color(0xFFFFFFFF), Offset(tbX, tbY), Size(tbW, tbH))
            drawRect(Color(0xFF0F172A), Offset(tbX, tbY), Size(tbW, tbH), style = Stroke(2f))
            drawContext.canvas.nativeCanvas.apply {
                textPaint.color = 0xFF0F172A.toInt()
                textPaint.textSize = 24f
                drawText(document.fileName.take(26), tbX + 12f, tbY + 30f, textPaint)
                textPaint.textSize = 18f
                textPaint.color = 0xFF475569.toInt()
                drawText("CADFLOW NATIVE  •  A4 PAPER SPACE  •  ${measureUnit.symbol.uppercase()}", tbX + 12f, tbY + 56f, textPaint)
            }
        }

        // 3. Draw CAD Entities (with O(1) Frustum Culling + Linetypes + Selection Halo)
        fun renderEntity(e: CadEntity, colorOverride: Color? = null, alpha: Float = 1f) {
            if (!e.bounds().intersects(viewBox)) return
            val isSelected = e.id in selectedEntityIds
            val rawArgb = e.colorArgb ?: layerColors[e.layer] ?: 0xFFF1F5F9
            val baseColor = colorOverride ?: adaptColorForTheme(Color(rawArgb), sunlightMode || paperSpaceMode)
            val drawColor = if (isSelected) Color(0xFF38BDF8) else baseColor.copy(alpha = alpha)
            val strokeW = (e.lineWeight * if (isSelected) 2.2f else 1.2f).coerceIn(1.2f, 8f)
            val dashEffect = e.linetype.intervals?.let { PathEffect.dashPathEffect(it, 0f) }

            when (e) {
                is CadEntity.Line -> {
                    val p1 = worldToScreen(e.start, camera, canvasSize)
                    val p2 = worldToScreen(e.end, camera, canvasSize)
                    if (isSelected) drawLine(Color(0x5538BDF8), p1, p2, strokeWidth = strokeW + 8f, cap = StrokeCap.Round)
                    drawLine(drawColor, p1, p2, strokeWidth = strokeW, cap = StrokeCap.Round, pathEffect = dashEffect)
                    if (isSelected) {
                        drawGrip(p1)
                        drawGrip(p2)
                    }
                }
                is CadEntity.Polyline -> if (e.points.size >= 2) {
                    val path = Path()
                    val first = worldToScreen(e.points.first(), camera, canvasSize)
                    path.moveTo(first.x, first.y)
                    for (i in 1 until e.points.size) {
                        val pt = worldToScreen(e.points[i], camera, canvasSize)
                        path.lineTo(pt.x, pt.y)
                    }
                    if (e.closed) path.close()
                    if (e.filled && e.closed) {
                        drawPath(path, drawColor.copy(alpha = 0.22f), style = Fill)
                    }
                    if (isSelected) {
                        drawPath(path, Color(0x4438BDF8), style = Stroke(width = strokeW + 8f, join = StrokeJoin.Round))
                    }
                    drawPath(path, drawColor, style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dashEffect))
                    if (isSelected) e.points.forEach { drawGrip(worldToScreen(it, camera, canvasSize)) }
                }
                is CadEntity.Circle -> {
                    val c = worldToScreen(e.center, camera, canvasSize)
                    val rPx = e.radius * camera.zoom
                    if (rPx >= 0.6f) {
                        if (e.filled) drawCircle(drawColor.copy(alpha = 0.22f), rPx, c)
                        if (isSelected) drawCircle(Color(0x4438BDF8), rPx, c, style = Stroke(width = strokeW + 8f))
                        drawCircle(drawColor, rPx, c, style = Stroke(width = strokeW, pathEffect = dashEffect))
                        if (isSelected) drawGrip(c)
                    }
                }
                is CadEntity.Arc -> {
                    val c = worldToScreen(e.center, camera, canvasSize)
                    val rPx = e.radius * camera.zoom
                    if (rPx >= 0.8f) {
                        drawArc(
                            color = drawColor,
                            startAngle = -e.startAngleDeg,
                            sweepAngle = -e.sweepAngleDeg,
                            useCenter = false,
                            topLeft = Offset(c.x - rPx, c.y - rPx),
                            size = Size(rPx * 2f, rPx * 2f),
                            style = Stroke(width = strokeW, cap = StrokeCap.Round, pathEffect = dashEffect)
                        )
                        if (isSelected) drawGrip(c)
                    }
                }
                is CadEntity.TextAnnotation -> {
                    val p = worldToScreen(e.position, camera, canvasSize)
                    val pxSize = (e.height * camera.zoom).coerceIn(11f, 52f)
                    if (pxSize >= 10f) {
                        textPaint.color = android.graphics.Color.argb(
                            (drawColor.alpha * 255).toInt(),
                            (drawColor.red * 255).toInt(),
                            (drawColor.green * 255).toInt(),
                            (drawColor.blue * 255).toInt()
                        )
                        textPaint.textSize = pxSize
                        drawContext.canvas.nativeCanvas.drawText(e.text, p.x, p.y, textPaint)
                    }
                }
                is CadEntity.BlockInsert -> {
                    val p = worldToScreen(e.insertionPoint, camera, canvasSize)
                    drawCircle(drawColor, 8f, p, style = Stroke(2f))
                    drawLine(drawColor, Offset(p.x - 11f, p.y), Offset(p.x + 11f, p.y), 1.6f)
                    drawLine(drawColor, Offset(p.x, p.y - 11f), Offset(p.x, p.y + 11f), 1.6f)
                }
            }
        }

        if (diffResult != null) {
            diffResult.unchanged.forEach { renderEntity(it, Color(0xFF64748B), 0.42f) }
            diffResult.removed.forEach { renderEntity(it, Color(0xFFFB7185), 0.95f) }
            diffResult.added.forEach { renderEntity(it, Color(0xFF34D399), 1.0f) }
        } else {
            document.entities.forEach { e ->
                if (e.layer in visibleLayers) renderEntity(e)
            }
        }

        // 4. Non-Destructive Engineering Markup Layer
        markups.forEach { m ->
            when (m) {
                is MarkupItem.Callout -> {
                    val a = worldToScreen(m.anchor, camera, canvasSize)
                    val b = worldToScreen(m.labelPos, camera, canvasSize)
                    drawLine(Color(m.colorArgb), a, b, strokeWidth = 3f)
                    drawCircle(Color(m.colorArgb), 6f, a)
                    drawRoundRect(
                        color = Color(m.colorArgb),
                        topLeft = Offset(b.x, b.y - 26f),
                        size = Size((m.note.length * 14f + 26f).coerceAtLeast(110f), 34f),
                        cornerRadius = CornerRadius(10f, 10f)
                    )
                    textPaint.color = android.graphics.Color.WHITE
                    textPaint.textSize = 21f
                    drawContext.canvas.nativeCanvas.drawText(m.note, b.x + 12f, b.y - 3f, textPaint)
                }
                is MarkupItem.RevCloud -> {
                    val p1 = worldToScreen(m.min, camera, canvasSize)
                    val p2 = worldToScreen(m.max, camera, canvasSize)
                    val left = min(p1.x, p2.x)
                    val top = min(p1.y, p2.y)
                    val right = max(p1.x, p2.x)
                    val bottom = max(p1.y, p2.y)
                    drawRoundRect(
                        color = Color(m.colorArgb),
                        topLeft = Offset(left, top),
                        size = Size(right - left, bottom - top),
                        cornerRadius = CornerRadius(24f, 24f),
                        style = Stroke(width = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 10f)))
                    )
                }
                is MarkupItem.PinNote -> {
                    val p = worldToScreen(m.position, camera, canvasSize)
                    drawCircle(Color(m.colorArgb), 14f, p)
                    drawCircle(Color.White, 5f, p)
                    textPaint.color = if (sunlightMode) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                    textPaint.textSize = 22f
                    drawContext.canvas.nativeCanvas.drawText(m.title, p.x + 18f, p.y + 7f, textPaint)
                }
            }
        }

        // 5. Active Drafting / Measurement Preview + Ortho Guide Rays
        if (draftPoints.isNotEmpty()) {
            val pts = draftPoints.map { worldToScreen(it, camera, canvasSize) }
            val last = pts.last()
            if (orthoMode || polarMode) {
                val guideCol = Color(0x4434D399)
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                drawLine(guideCol, Offset(0f, last.y), Offset(size.width, last.y), 1.5f, pathEffect = dash)
                drawLine(guideCol, Offset(last.x, 0f), Offset(last.x, size.height), 1.5f, pathEffect = dash)
            }
            for (i in 0 until pts.lastIndex) {
                drawLine(Color(0xFF38BDF8), pts[i], pts[i + 1], strokeWidth = 3.5f)
            }
            pts.forEach { pt ->
                drawCircle(Color(0xFF38BDF8), 9f, pt)
                drawCircle(Color(0xFF05080F), 4f, pt)
            }
        }

        // 6. OSNAP Luminous Reticle
        lastSnap?.let { snap ->
            val sp = worldToScreen(snap.point, camera, canvasSize)
            val snapColor = Color(0xFF34D399)
            drawRect(snapColor, Offset(sp.x - 13f, sp.y - 13f), Size(26f, 26f), style = Stroke(3f))
            drawCircle(snapColor, 3.5f, sp)
        }

        // 7. Precision Circular Magnifier Loupe (top-right during drafting/snapping)
        if (loupeEnabled && lastPointerWorld != null && activeTool != ActiveTool.SELECT) {
            val lp = lastPointerWorld!!
            val loupeR = 68f
            val lx = size.width - loupeR - 24f
            val ly = 156f + loupeR
            drawCircle(if (sunlightMode) Color(0xF0FFFFFF) else Color(0xF00C121E), loupeR, Offset(lx, ly))
            drawCircle(Color(0xFF38BDF8), loupeR, Offset(lx, ly), style = Stroke(2.5f))
            // Crosshair inside loupe
            drawLine(Color(0x9938BDF8), Offset(lx - loupeR + 12f, ly), Offset(lx + loupeR - 12f, ly), 1.4f)
            drawLine(Color(0x9938BDF8), Offset(lx, ly - loupeR + 12f), Offset(lx, ly + loupeR - 12f), 1.4f)
            drawCircle(Color(0xFF34D399), 4f, Offset(lx, ly))
            textPaint.color = if (sunlightMode) 0xFF0F172A.toInt() else 0xFFBAE6FD.toInt()
            textPaint.textSize = 18f
            drawContext.canvas.nativeCanvas.drawText(
                "${"%.2f".format(lp.x)}, ${"%.2f".format(lp.y)}",
                lx - 46f, ly + loupeR - 16f, textPaint
            )
        }
    }
}

private fun DrawScope.drawGrip(center: Offset) {
    drawRect(Color(0xFF38BDF8), Offset(center.x - 7f, center.y - 7f), Size(14f, 14f))
    drawRect(Color.White, Offset(center.x - 7f, center.y - 7f), Size(14f, 14f), style = Stroke(1.8f))
}

private fun DrawScope.drawAdaptiveGrid(
    camera: Camera2DState,
    viewBox: BoundingBox2D,
    sunlightMode: Boolean,
    canvasSize: IntSize
) {
    val targetPx = 88f
    val rawStep = targetPx / camera.zoom
    val pow10 = 10.0.pow(floor(log10(rawStep.toDouble().coerceAtLeast(1e-6)))).toFloat()
    val norm = rawStep / pow10
    val step = when {
        norm < 2f -> pow10
        norm < 5f -> pow10 * 2f
        else -> pow10 * 5f
    }
    val minorColor = if (sunlightMode) Color(0xFFE2E8F0) else Color(0xFF101929)
    val axisColor = if (sunlightMode) Color(0xFF94A3B8) else Color(0xFF1F324D)

    val startX = floor(viewBox.minX / step) * step
    val startY = floor(viewBox.minY / step) * step
    var x = startX
    var guard = 0
    while (x <= viewBox.maxX && guard++ < 80) {
        val sx = (x - camera.centerX) * camera.zoom + canvasSize.width * 0.5f
        val isAxis = abs(x) < step * 0.01f
        drawLine(if (isAxis) axisColor else minorColor, Offset(sx, 0f), Offset(sx, size.height), if (isAxis) 2f else 1f)
        x += step
    }
    var y = startY
    guard = 0
    while (y <= viewBox.maxY && guard++ < 80) {
        val sy = canvasSize.height * 0.5f - (y - camera.centerY) * camera.zoom
        val isAxis = abs(y) < step * 0.01f
        drawLine(if (isAxis) axisColor else minorColor, Offset(0f, sy), Offset(size.width, sy), if (isAxis) 2f else 1f)
        y += step
    }
}

private fun adaptColorForTheme(color: Color, lightBg: Boolean): Color {
    val lum = 0.299f * color.red + 0.587f * color.green + 0.114f * color.blue
    return when {
        lightBg && lum > 0.72f -> Color(0xFF0F172A)
        !lightBg && lum < 0.22f -> Color(0xFFF1F5F9)
        else -> color
    }
}
