package com.cadflow.nativecad.domain.engine

import com.cadflow.nativecad.domain.model.*
import java.util.UUID
import kotlin.math.*

object CadEditingEngine {

    fun newId(): String = UUID.randomUUID().toString()

    fun applyOrtho(anchor: Vec2, target: Vec2): Vec2 {
        val dx = target.x - anchor.x
        val dy = target.y - anchor.y
        return if (abs(dx) >= abs(dy)) Vec2(target.x, anchor.y) else Vec2(anchor.x, target.y)
    }

    fun applyPolar(anchor: Vec2, target: Vec2, stepDeg: Float = 15f): Vec2 {
        val dx = target.x - anchor.x
        val dy = target.y - anchor.y
        val dist = hypot(dx, dy)
        if (dist < 1e-4f) return target
        val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val snappedDeg = (round(deg / stepDeg) * stepDeg)
        val rad = Math.toRadians(snappedDeg.toDouble())
        return Vec2(anchor.x + (cos(rad) * dist).toFloat(), anchor.y + (sin(rad) * dist).toFloat())
    }

    fun compute3PtArc(p1: Vec2, p2: Vec2, p3: Vec2): Triple<Vec2, Float, Pair<Float, Float>>? {
        val d = 2f * (p1.x * (p2.y - p3.y) + p2.x * (p3.y - p1.y) + p3.x * (p1.y - p2.y))
        if (abs(d) < 1e-5f) return null
        val p1Sq = p1.x * p1.x + p1.y * p1.y
        val p2Sq = p2.x * p2.x + p2.y * p2.y
        val p3Sq = p3.x * p3.x + p3.y * p3.y
        val ux = (p1Sq * (p2.y - p3.y) + p2Sq * (p3.y - p1.y) + p3Sq * (p1.y - p2.y)) / d
        val uy = (p1Sq * (p3.x - p2.x) + p2Sq * (p1.x - p3.x) + p3Sq * (p2.x - p1.x)) / d
        val center = Vec2(ux, uy)
        val r = center.distanceTo(p1)
        val a1 = Math.toDegrees(atan2((p1.y - uy).toDouble(), (p1.x - ux).toDouble())).toFloat()
        val a2 = Math.toDegrees(atan2((p2.y - uy).toDouble(), (p2.x - ux).toDouble())).toFloat()
        val a3 = Math.toDegrees(atan2((p3.y - uy).toDouble(), (p3.x - ux).toDouble())).toFloat()
        var sweep = ((a3 - a1) % 360f + 360f) % 360f
        val midRel = ((a2 - a1) % 360f + 360f) % 360f
        if (midRel > sweep) sweep -= 360f
        return Triple(center, r, a1 to sweep)
    }

    fun createPolygonPoints(center: Vec2, radiusPoint: Vec2, sides: Int = 6): List<Vec2> {
        val r = max(0.05f, center.distanceTo(radiusPoint))
        val baseAngle = atan2((radiusPoint.y - center.y).toDouble(), (radiusPoint.x - center.x).toDouble())
        return List(sides.coerceIn(3, 24)) { i ->
            val a = baseAngle + (2.0 * Math.PI * i / sides)
            Vec2(center.x + (cos(a) * r).toFloat(), center.y + (sin(a) * r).toFloat())
        }
    }

    fun translateEntity(e: CadEntity, dx: Float, dy: Float, newIdentity: Boolean = false): CadEntity {
        val id = if (newIdentity) newId() else e.id
        return when (e) {
            is CadEntity.Line -> e.copy(id = id, start = Vec2(e.start.x + dx, e.start.y + dy), end = Vec2(e.end.x + dx, e.end.y + dy))
            is CadEntity.Polyline -> e.copy(id = id, points = e.points.map { Vec2(it.x + dx, it.y + dy) })
            is CadEntity.Circle -> e.copy(id = id, center = Vec2(e.center.x + dx, e.center.y + dy))
            is CadEntity.Arc -> e.copy(id = id, center = Vec2(e.center.x + dx, e.center.y + dy))
            is CadEntity.TextAnnotation -> e.copy(id = id, position = Vec2(e.position.x + dx, e.position.y + dy))
            is CadEntity.BlockInsert -> e.copy(id = id, insertionPoint = Vec2(e.insertionPoint.x + dx, e.insertionPoint.y + dy))
        }
    }

    private fun rotatePt(p: Vec2, pivot: Vec2, rad: Double): Vec2 {
        val c = cos(rad)
        val s = sin(rad)
        val dx = p.x - pivot.x
        val dy = p.y - pivot.y
        return Vec2(pivot.x + (dx * c - dy * s).toFloat(), pivot.y + (dx * s + dy * c).toFloat())
    }

    fun rotateEntity(e: CadEntity, pivot: Vec2, angleDeg: Float): CadEntity {
        val rad = Math.toRadians(angleDeg.toDouble())
        return when (e) {
            is CadEntity.Line -> e.copy(start = rotatePt(e.start, pivot, rad), end = rotatePt(e.end, pivot, rad))
            is CadEntity.Polyline -> e.copy(points = e.points.map { rotatePt(it, pivot, rad) })
            is CadEntity.Circle -> e.copy(center = rotatePt(e.center, pivot, rad))
            is CadEntity.Arc -> e.copy(center = rotatePt(e.center, pivot, rad), startAngleDeg = e.startAngleDeg + angleDeg)
            is CadEntity.TextAnnotation -> e.copy(position = rotatePt(e.position, pivot, rad))
            is CadEntity.BlockInsert -> e.copy(insertionPoint = rotatePt(e.insertionPoint, pivot, rad), rotationDeg = e.rotationDeg + angleDeg)
        }
    }

    private fun scalePt(p: Vec2, pivot: Vec2, factor: Float): Vec2 =
        Vec2(pivot.x + (p.x - pivot.x) * factor, pivot.y + (p.y - pivot.y) * factor)

    fun scaleEntity(e: CadEntity, pivot: Vec2, factor: Float): CadEntity {
        val f = factor.coerceIn(0.05f, 100f)
        return when (e) {
            is CadEntity.Line -> e.copy(start = scalePt(e.start, pivot, f), end = scalePt(e.end, pivot, f))
            is CadEntity.Polyline -> e.copy(points = e.points.map { scalePt(it, pivot, f) })
            is CadEntity.Circle -> e.copy(center = scalePt(e.center, pivot, f), radius = max(0.02f, e.radius * f))
            is CadEntity.Arc -> e.copy(center = scalePt(e.center, pivot, f), radius = max(0.02f, e.radius * f))
            is CadEntity.TextAnnotation -> e.copy(position = scalePt(e.position, pivot, f), height = max(0.05f, e.height * f))
            is CadEntity.BlockInsert -> e.copy(insertionPoint = scalePt(e.insertionPoint, pivot, f), scaleX = e.scaleX * f, scaleY = e.scaleY * f)
        }
    }

    private fun mirrorPt(p: Vec2, a: Vec2, b: Vec2): Vec2 {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-6f) return p
        val t = ((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq
        val projX = a.x + t * dx
        val projY = a.y + t * dy
        return Vec2(2f * projX - p.x, 2f * projY - p.y)
    }

    fun mirrorEntity(e: CadEntity, a: Vec2, b: Vec2): CadEntity = when (e) {
        is CadEntity.Line -> e.copy(id = newId(), start = mirrorPt(e.start, a, b), end = mirrorPt(e.end, a, b))
        is CadEntity.Polyline -> e.copy(id = newId(), points = e.points.map { mirrorPt(it, a, b) })
        is CadEntity.Circle -> e.copy(id = newId(), center = mirrorPt(e.center, a, b))
        is CadEntity.Arc -> e.copy(id = newId(), center = mirrorPt(e.center, a, b), sweepAngleDeg = -e.sweepAngleDeg)
        is CadEntity.TextAnnotation -> e.copy(id = newId(), position = mirrorPt(e.position, a, b))
        is CadEntity.BlockInsert -> e.copy(id = newId(), insertionPoint = mirrorPt(e.insertionPoint, a, b))
    }

    fun offsetEntity(e: CadEntity, dist: Float): CadEntity = when (e) {
        is CadEntity.Line -> {
            val dx = e.end.x - e.start.x
            val dy = e.end.y - e.start.y
            val len = max(1e-4f, hypot(dx, dy))
            val nx = -dy / len * dist
            val ny = dx / len * dist
            e.copy(id = newId(), start = Vec2(e.start.x + nx, e.start.y + ny), end = Vec2(e.end.x + nx, e.end.y + ny))
        }
        is CadEntity.Circle -> e.copy(id = newId(), radius = max(0.05f, e.radius + dist))
        is CadEntity.Arc -> e.copy(id = newId(), radius = max(0.05f, e.radius + dist))
        is CadEntity.Polyline -> translateEntity(e, dist, dist, newIdentity = true)
        else -> translateEntity(e, dist, dist, newIdentity = true)
    }

    fun explodeEntity(e: CadEntity): List<CadEntity> = when (e) {
        is CadEntity.Polyline -> {
            if (e.points.size < 2) listOf(e) else buildList {
                for (i in 0 until e.points.lastIndex) {
                    add(CadEntity.Line(newId(), e.layer, e.colorArgb, e.lineWeight, e.elevationZ, e.extrusionHeight, e.points[i], e.points[i + 1], e.linetype))
                }
                if (e.closed) {
                    add(CadEntity.Line(newId(), e.layer, e.colorArgb, e.lineWeight, e.elevationZ, e.extrusionHeight, e.points.last(), e.points.first(), e.linetype))
                }
            }
        }
        else -> listOf(e)
    }

    fun updateStyle(
        e: CadEntity,
        colorArgb: Long?,
        changeColor: Boolean = false,
        linetype: Linetype? = null,
        lineWeight: Float? = null,
        extrusionHeight: Float? = null,
        layer: String? = null
    ): CadEntity {
        val c = if (changeColor) colorArgb else e.colorArgb
        val lt = linetype ?: e.linetype
        val lw = lineWeight ?: e.lineWeight
        val h = extrusionHeight ?: e.extrusionHeight
        val l = layer ?: e.layer
        return when (e) {
            is CadEntity.Line -> e.copy(layer = l, colorArgb = c, linetype = lt, lineWeight = lw, extrusionHeight = h)
            is CadEntity.Polyline -> e.copy(layer = l, colorArgb = c, linetype = lt, lineWeight = lw, extrusionHeight = h)
            is CadEntity.Circle -> e.copy(layer = l, colorArgb = c, linetype = lt, lineWeight = lw, extrusionHeight = h)
            is CadEntity.Arc -> e.copy(layer = l, colorArgb = c, linetype = lt, lineWeight = lw, extrusionHeight = h)
            is CadEntity.TextAnnotation -> e.copy(layer = l, colorArgb = c, linetype = lt, lineWeight = lw, extrusionHeight = h)
            is CadEntity.BlockInsert -> e.copy(layer = l, colorArgb = c, linetype = lt, lineWeight = lw, extrusionHeight = h)
        }
    }

    fun createStandardBlockEntities(type: StandardBlockType, pos: Vec2, layer: String, colorArgb: Long?): List<CadEntity> {
        val x = pos.x
        val y = pos.y
        return when (type) {
            StandardBlockType.DOOR_90 -> listOf(
                CadEntity.Line(newId(), layer, colorArgb, 1.8f, 0f, 2.2f, Vec2(x, y), Vec2(x, y + 0.9f)),
                CadEntity.Arc(newId(), layer, colorArgb, 1.2f, 0f, 0f, Vec2(x, y), 0.9f, 0f, 90f, Linetype.DASHED)
            )
            StandardBlockType.WINDOW_120 -> listOf(
                CadEntity.Polyline(newId(), layer, colorArgb, 1.8f, 0.9f, 1.2f, listOf(Vec2(x, y - 0.1f), Vec2(x + 1.2f, y - 0.1f), Vec2(x + 1.2f, y + 0.1f), Vec2(x, y + 0.1f)), true),
                CadEntity.Line(newId(), layer, colorArgb, 1.2f, 0.9f, 0f, Vec2(x, y), Vec2(x + 1.2f, y))
            )
            StandardBlockType.COLUMN_40 -> listOf(
                CadEntity.Polyline(newId(), layer, colorArgb, 2.2f, 0f, 3.2f, listOf(Vec2(x - 0.2f, y - 0.2f), Vec2(x + 0.2f, y - 0.2f), Vec2(x + 0.2f, y + 0.2f), Vec2(x - 0.2f, y + 0.2f)), true, filled = true)
            )
            StandardBlockType.NORTH_ARROW -> listOf(
                CadEntity.Circle(newId(), layer, colorArgb, 1.6f, 0f, 0f, Vec2(x, y), 0.55f),
                CadEntity.Line(newId(), layer, colorArgb, 2.0f, 0f, 0f, Vec2(x, y - 0.55f), Vec2(x, y + 0.75f)),
                CadEntity.TextAnnotation(newId(), layer, colorArgb, 1.4f, 0f, 0f, Vec2(x - 0.16f, y + 0.85f), "N", 0.35f)
            )
            StandardBlockType.WC_FIXTURE -> listOf(
                CadEntity.Polyline(newId(), layer, colorArgb, 1.4f, 0f, 0.7f, listOf(Vec2(x - 0.22f, y), Vec2(x + 0.22f, y), Vec2(x + 0.22f, y + 0.18f), Vec2(x - 0.22f, y + 0.18f)), true),
                CadEntity.Circle(newId(), layer, colorArgb, 1.4f, 0f, 0.45f, Vec2(x, y + 0.42f), 0.22f)
            )
            StandardBlockType.TREE -> listOf(
                CadEntity.Circle(newId(), layer, colorArgb ?: 0xFF34D399, 1.6f, 0f, 2.5f, Vec2(x, y), 0.9f),
                CadEntity.Circle(newId(), layer, colorArgb ?: 0xFF34D399, 1.0f, 0f, 0f, Vec2(x, y), 0.25f, Linetype.DASHED)
            )
        }
    }

    fun computeBoq(doc: CadDocument): BoqSummary {
        val layerColors = doc.layers.associate { it.name to it.colorArgb }
        val grouped = doc.entities.groupBy { it.layer }
        val rows = grouped.map { (layer, ents) ->
            var len = 0f
            var area = 0f
            for (e in ents) {
                when (e) {
                    is CadEntity.Line -> len += e.length()
                    is CadEntity.Polyline -> {
                        len += e.perimeter()
                        area += e.area()
                    }
                    is CadEntity.Circle -> {
                        len += e.circumference()
                        area += e.area()
                    }
                    is CadEntity.Arc -> len += e.arcLength()
                    else -> Unit
                }
            }
            BoqRow(
                layerName = layer,
                colorArgb = layerColors[layer] ?: 0xFF38BDF8,
                entityCount = ents.size,
                totalLengthMeters = len,
                totalAreaSqMeters = area
            )
        }.sortedByDescending { it.entityCount }

        return BoqSummary(
            rows = rows,
            totalEntities = doc.entities.size,
            totalLengthMeters = rows.sumOf { it.totalLengthMeters.toDouble() }.toFloat(),
            totalAreaSqMeters = rows.sumOf { it.totalAreaSqMeters.toDouble() }.toFloat(),
            blockCount = doc.entities.count { it is CadEntity.BlockInsert } + doc.blocks.size
        )
    }

    fun exportBoqCsv(summary: BoqSummary, unit: MeasureUnit): String = buildString {
        appendLine("Layer,Entities,TotalLength(${unit.symbol}),TotalArea(${unit.symbol}2)")
        summary.rows.forEach { r ->
            appendLine("\"${r.layerName}\",${r.entityCount},${"%.3f".format(r.totalLengthMeters * unit.fromMeters)},${"%.3f".format(r.totalAreaSqMeters * unit.fromMeters * unit.fromMeters)}")
        }
        appendLine("TOTAL,${summary.totalEntities},${"%.3f".format(summary.totalLengthMeters * unit.fromMeters)},${"%.3f".format(summary.totalAreaSqMeters * unit.fromMeters * unit.fromMeters)}")
    }

    fun exportSvgString(doc: CadDocument): String {
        val bb = CadGeometryEngine.computeSafeBounds(doc)
        val pad = max(bb.width, bb.height) * 0.08f
        val vx = bb.minX - pad
        val vy = -(bb.maxY + pad)
        val vw = bb.width + pad * 2
        val vh = bb.height + pad * 2
        val layerMap = doc.layers.associateBy { it.name }
        return buildString {
            appendLine("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="$vx $vy $vw $vh" style="background:#05080F">""")
            for (e in doc.entities) {
                val layer = layerMap[e.layer]
                if (layer != null && !layer.visible) continue
                val col = String.format("#%06X", (e.colorArgb ?: layer?.colorArgb ?: 0xFFF8FAFC) and 0xFFFFFF)
                val sw = max(vw, vh) * 0.0022f
                when (e) {
                    is CadEntity.Line -> appendLine("""  <line x1="${e.start.x}" y1="${-e.start.y}" x2="${e.end.x}" y2="${-e.end.y}" stroke="$col" stroke-width="$sw" />""")
                    is CadEntity.Polyline -> if (e.points.size >= 2) {
                        val pts = e.points.joinToString(" ") { "${it.x},${-it.y}" }
                        val tag = if (e.closed) "polygon" else "polyline"
                        val fill = if (e.filled) col else "none"
                        val op = if (e.filled) "0.22" else "1"
                        appendLine("""  <$tag points="$pts" stroke="$col" fill="$fill" fill-opacity="$op" stroke-width="$sw" />""")
                    }
                    is CadEntity.Circle -> appendLine("""  <circle cx="${e.center.x}" cy="${-e.center.y}" r="${e.radius}" stroke="$col" fill="none" stroke-width="$sw" />""")
                    is CadEntity.TextAnnotation -> appendLine("""  <text x="${e.position.x}" y="${-e.position.y}" fill="$col" font-size="${e.height}">${e.text}</text>""")
                    else -> Unit
                }
            }
            appendLine("</svg>")
        }
    }

    fun exportObjString(mesh: Mesh3DData): String = buildString {
        appendLine("# CadFlow Native 3D OBJ Export — ${mesh.name}")
        val vCount = mesh.vertices.size / 3
        for (i in 0 until vCount) {
            appendLine("v ${mesh.vertices[i * 3]} ${mesh.vertices[i * 3 + 1]} ${mesh.vertices[i * 3 + 2]}")
        }
        for (i in 1..vCount step 3) {
            if (i + 2 <= vCount) appendLine("f $i ${i + 1} ${i + 2}")
        }
    }
}
