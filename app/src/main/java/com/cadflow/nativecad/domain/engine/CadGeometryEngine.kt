package com.cadflow.nativecad.domain.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.cadflow.nativecad.domain.model.*
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

object CadGeometryEngine {

    /** Outlier-proof drawing bounds so stray (0,0) points never shrink real mm/survey drawings. */
    fun computeSafeBounds(doc: CadDocument): BoundingBox2D {
        val visibleLayers = doc.layers.filter { it.visible }.map { it.name }.toSet()
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        for (e in doc.entities) {
            if (e.layer !in visibleLayers) continue
            val b = e.bounds()
            if (!b.minX.isFinite() || !b.minY.isFinite()) continue
            minX = min(minX, b.minX); minY = min(minY, b.minY)
            maxX = max(maxX, b.maxX); maxY = max(maxY, b.maxY)
            if (xs.size < 4000) {
                xs.add(b.center.x); ys.add(b.center.y)
            }
        }
        if (!minX.isFinite()) return BoundingBox2D(-2f, -2f, 16f, 12f)
        if (xs.size >= 16) {
            xs.sort(); ys.sort()
            val lo = (xs.size * 0.03f).toInt()
            val hi = min(xs.lastIndex, (xs.size * 0.97f).toInt())
            val fullSpan = max(maxX - minX, maxY - minY)
            val clusterSpan = max(1e-4f, max(xs[hi] - xs[lo], ys[hi] - ys[lo]))
            if (fullSpan > clusterSpan * 8f) {
                val pad = clusterSpan * 0.12f
                return BoundingBox2D(xs[lo] - pad, ys[lo] - pad, xs[hi] + pad, ys[hi] + pad)
            }
        }
        return BoundingBox2D(minX, minY, maxX, maxY)
    }

    /** Precision Object Snap across Endpoint, Midpoint, Center, Intersection, Node, Nearest. */
    fun findBestSnap(
        pointerWorld: Vec2,
        entities: List<CadEntity>,
        visibleLayers: Set<String>,
        activeModes: Set<SnapMode>,
        apertureWorld: Float
    ): SnapResult? {
        if (activeModes.isEmpty()) return null
        var best: SnapResult? = null
        var bestDist = apertureWorld

        fun consider(pt: Vec2, mode: SnapMode) {
            if (mode !in activeModes) return
            val d = pointerWorld.distanceTo(pt)
            if (d < bestDist) {
                bestDist = d
                best = SnapResult(pt, mode)
            }
        }

        val nearbySegments = ArrayList<Pair<Vec2, Vec2>>(16)

        for (e in entities) {
            if (e.layer !in visibleLayers) continue
            if (!e.bounds().contains(pointerWorld, apertureWorld * 1.5f)) continue
            when (e) {
                is CadEntity.Line -> {
                    consider(e.start, SnapMode.ENDPOINT)
                    consider(e.end, SnapMode.ENDPOINT)
                    consider(e.start.midpoint(e.end), SnapMode.MIDPOINT)
                    consider(closestPointOnSegment(pointerWorld, e.start, e.end), SnapMode.NEAREST)
                    if (SnapMode.INTERSECTION in activeModes && nearbySegments.size < 24) {
                        nearbySegments.add(e.start to e.end)
                    }
                }
                is CadEntity.Polyline -> {
                    for (p in e.points) consider(p, SnapMode.ENDPOINT)
                    for (i in 0 until e.points.lastIndex) {
                        val a = e.points[i]; val b = e.points[i + 1]
                        consider(a.midpoint(b), SnapMode.MIDPOINT)
                        consider(closestPointOnSegment(pointerWorld, a, b), SnapMode.NEAREST)
                        if (SnapMode.INTERSECTION in activeModes && nearbySegments.size < 24) {
                            nearbySegments.add(a to b)
                        }
                    }
                }
                is CadEntity.Circle -> {
                    consider(e.center, SnapMode.CENTER)
                    val dx = pointerWorld.x - e.center.x
                    val dy = pointerWorld.y - e.center.y
                    val len = hypot(dx, dy)
                    if (len > 1e-4f) {
                        consider(Vec2(e.center.x + dx / len * e.radius, e.center.y + dy / len * e.radius), SnapMode.NEAREST)
                    }
                }
                is CadEntity.Arc -> consider(e.center, SnapMode.CENTER)
                is CadEntity.TextAnnotation -> consider(e.position, SnapMode.NODE)
                is CadEntity.BlockInsert -> consider(e.insertionPoint, SnapMode.NODE)
            }
        }

        if (SnapMode.INTERSECTION in activeModes && nearbySegments.size >= 2) {
            for (i in 0 until nearbySegments.lastIndex) {
                for (j in i + 1 until nearbySegments.size) {
                    val (a1, a2) = nearbySegments[i]
                    val (b1, b2) = nearbySegments[j]
                    segmentIntersection(a1, a2, b1, b2)?.let { consider(it, SnapMode.INTERSECTION) }
                }
            }
        }
        return best
    }

    fun hitTestEntity(pointerWorld: Vec2, entities: List<CadEntity>, visibleLayers: Set<String>, tol: Float): CadEntity? {
        for (e in entities.asReversed()) {
            if (e.layer !in visibleLayers) continue
            if (!e.bounds().contains(pointerWorld, tol * 1.5f)) continue
            val hit = when (e) {
                is CadEntity.Line -> closestPointOnSegment(pointerWorld, e.start, e.end).distanceTo(pointerWorld) <= tol
                is CadEntity.Polyline -> {
                    var ok = false
                    for (i in 0 until e.points.lastIndex) {
                        if (closestPointOnSegment(pointerWorld, e.points[i], e.points[i + 1]).distanceTo(pointerWorld) <= tol) {
                            ok = true; break
                        }
                    }
                    if (!ok && e.closed && e.points.size >= 3) {
                        ok = closestPointOnSegment(pointerWorld, e.points.last(), e.points.first()).distanceTo(pointerWorld) <= tol
                    }
                    ok
                }
                is CadEntity.Circle -> abs(pointerWorld.distanceTo(e.center) - e.radius) <= tol
                is CadEntity.Arc -> abs(pointerWorld.distanceTo(e.center) - e.radius) <= tol
                is CadEntity.TextAnnotation, is CadEntity.BlockInsert -> e.bounds().contains(pointerWorld, tol)
            }
            if (hit) return e
        }
        return null
    }

    fun angleDegrees(a: Vec2, vertex: Vec2, c: Vec2): Float {
        val v1x = a.x - vertex.x; val v1y = a.y - vertex.y
        val v2x = c.x - vertex.x; val v2y = c.y - vertex.y
        val d1 = hypot(v1x, v1y); val d2 = hypot(v2x, v2y)
        if (d1 < 1e-5f || d2 < 1e-5f) return 0f
        val cosA = ((v1x * v2x + v1y * v2y) / (d1 * d2)).coerceIn(-1f, 1f)
        return (acos(cosA) * 180.0 / PI).toFloat()
    }

    fun polygonArea(points: List<Vec2>): Float {
        if (points.size < 3) return 0f
        var sum = 0f
        for (i in points.indices) {
            val p1 = points[i]; val p2 = points[(i + 1) % points.size]
            sum += (p1.x * p2.y - p2.x * p1.y)
        }
        return abs(sum) * 0.5f
    }

    fun closestPointOnSegment(p: Vec2, a: Vec2, b: Vec2): Vec2 {
        val dx = b.x - a.x; val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-8f) return a
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
        return Vec2(a.x + t * dx, a.y + t * dy)
    }

    fun segmentIntersection(a1: Vec2, a2: Vec2, b1: Vec2, b2: Vec2): Vec2? {
        val d = (a1.x - a2.x) * (b1.y - b2.y) - (a1.y - a2.y) * (b1.x - b2.x)
        if (abs(d) < 1e-6f) return null
        val t = ((a1.x - b1.x) * (b1.y - b2.y) - (a1.y - b1.y) * (b1.x - b2.x)) / d
        val u = -((a1.x - a2.x) * (a1.y - b1.y) - (a1.y - a2.y) * (a1.x - b1.x)) / d
        return if (t in 0f..1f && u in 0f..1f) Vec2(a1.x + t * (a2.x - a1.x), a1.y + t * (a2.y - a1.y)) else null
    }
}

/** Spatial-hash Revision Compare Engine (Added = Green, Removed = Red, Unchanged = Gray). */
object CadDiffEngine {
    private fun fingerprint(e: CadEntity): String {
        val b = e.bounds()
        return "${e.typeLabel()}|${(b.minX * 20).toInt()}|${(b.minY * 20).toInt()}|${(b.maxX * 20).toInt()}|${(b.maxY * 20).toInt()}"
    }

    fun compare(base: CadDocument, revised: CadDocument): CadDiffResult {
        val baseMap = base.entities.associateBy { fingerprint(it) }
        val revMap = revised.entities.associateBy { fingerprint(it) }
        val added = revised.entities.filter { fingerprint(it) !in baseMap }
        val removed = base.entities.filter { fingerprint(it) !in revMap }
        val unchanged = revised.entities.filter { fingerprint(it) in baseMap }
        return CadDiffResult(base.fileName, revised.fileName, added, removed, unchanged)
    }
}

/** Non-destructive high-resolution PNG, PDF (with Title Block), and DXF exporter. */
object CadExporter {

    fun exportPngBytes(doc: CadDocument, markups: List<MarkupItem>, sunlightMode: Boolean): ByteArray {
        val w = 2400; val h = 1600
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        renderToAndroidCanvas(canvas, w.toFloat(), h.toFloat(), doc, markups, sunlightMode)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    fun exportPdfBytes(doc: CadDocument, markups: List<MarkupItem>): ByteArray {
        val pdf = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(842, 595, 1).create() // A4 Landscape 72dpi
        val page = pdf.startPage(pageInfo)
        renderToAndroidCanvas(page.canvas, 842f, 595f, doc, markups, sunlightMode = true, drawTitleBlock = true)
        pdf.finishPage(page)
        val out = ByteArrayOutputStream()
        pdf.writeTo(out)
        pdf.close()
        return out.toByteArray()
    }

    fun exportDxfString(doc: CadDocument, markups: List<MarkupItem>): String {
        val sb = StringBuilder()
        sb.appendLine("0
SECTION
2
TABLES
0
TABLE
2
LAYER")
        doc.layers.forEach { sb.appendLine("0
LAYER
2
${it.name}
70
0
62
7
6
CONTINUOUS") }
        sb.appendLine("0
LAYER
2
MARKUP_NOTES
70
0
62
1
6
CONTINUOUS")
        sb.appendLine("0
ENDTAB
0
ENDSEC
0
SECTION
2
ENTITIES")
        for (e in doc.entities) {
            when (e) {
                is CadEntity.Line -> sb.appendLine("0
LINE
8
${e.layer}
10
${e.start.x}
20
${e.start.y}
11
${e.end.x}
21
${e.end.y}")
                is CadEntity.Circle -> sb.appendLine("0
CIRCLE
8
${e.layer}
10
${e.center.x}
20
${e.center.y}
40
${e.radius}")
                is CadEntity.Polyline -> {
                    sb.appendLine("0
LWPOLYLINE
8
${e.layer}
90
${e.points.size}
70
${if (e.closed) 1 else 0}")
                    e.points.forEach { sb.appendLine("10
${it.x}
20
${it.y}") }
                }
                is CadEntity.TextAnnotation -> sb.appendLine("0
TEXT
8
${e.layer}
10
${e.position.x}
20
${e.position.y}
40
${e.height}
1
${e.text}")
                else -> Unit
            }
        }
        for (m in markups) {
            if (m is MarkupItem.Callout) {
                sb.appendLine("0
TEXT
8
MARKUP_NOTES
10
${m.labelPos.x}
20
${m.labelPos.y}
40
0.4
1
${m.note}")
            }
        }
        sb.appendLine("0
ENDSEC
0
EOF")
        return sb.toString()
    }

    private fun renderToAndroidCanvas(
        canvas: Canvas,
        w: Float,
        h: Float,
        doc: CadDocument,
        markups: List<MarkupItem>,
        sunlightMode: Boolean,
        drawTitleBlock: Boolean = false
    ) {
        canvas.drawColor(if (sunlightMode) Color.WHITE else Color.parseColor("#0B0E14"))
        val bb = CadGeometryEngine.computeSafeBounds(doc)
        val margin = if (drawTitleBlock) 48f else 64f
        val scale = min((w - margin * 2f) / bb.width, (h - margin * 2.5f) / bb.height)
        val cx = bb.center.x; val cy = bb.center.y
        fun sx(x: Float) = (x - cx) * scale + w * 0.5f
        fun sy(y: Float) = h * 0.48f - (y - cy) * scale

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val layerMap = doc.layers.associateBy { it.name }

        for (e in doc.entities) {
            val l = layerMap[e.layer]
            if (l != null && !l.visible) continue
            val rawCol = (e.colorArgb ?: l?.colorArgb ?: 0xFFF1F5F9L).toInt()
            paint.color = if (sunlightMode && rawCol == 0xFFF1F5F9.toInt()) Color.parseColor("#0F172A") else rawCol
            paint.strokeWidth = max(1.2f, e.lineWeight * (if (drawTitleBlock) 0.9f else 1.5f))
            when (e) {
                is CadEntity.Line -> canvas.drawLine(sx(e.start.x), sy(e.start.y), sx(e.end.x), sy(e.end.y), paint)
                is CadEntity.Circle -> canvas.drawCircle(sx(e.center.x), sy(e.center.y), max(1f, e.radius * scale), paint)
                is CadEntity.Polyline -> {
                    for (i in 0 until e.points.lastIndex) {
                        canvas.drawLine(sx(e.points[i].x), sy(e.points[i].y), sx(e.points[i + 1].x), sy(e.points[i + 1].y), paint)
                    }
                    if (e.closed && e.points.size >= 3) {
                        canvas.drawLine(sx(e.points.last().x), sy(e.points.last().y), sx(e.points.first().x), sy(e.points.first().y), paint)
                    }
                }
                is CadEntity.TextAnnotation -> {
                    textPaint.color = paint.color
                    textPaint.textSize = (e.height * scale).coerceIn(10f, 36f)
                    canvas.drawText(e.text, sx(e.position.x), sy(e.position.y), textPaint)
                }
                else -> Unit
            }
        }

        for (m in markups) {
            paint.color = m.colorArgb.toInt()
            paint.strokeWidth = 2.4f
            when (m) {
                is MarkupItem.Callout -> {
                    canvas.drawLine(sx(m.anchor.x), sy(m.anchor.y), sx(m.labelPos.x), sy(m.labelPos.y), paint)
                    textPaint.color = m.colorArgb.toInt(); textPaint.textSize = 14f
                    canvas.drawText(m.note, sx(m.labelPos.x) + 6f, sy(m.labelPos.y), textPaint)
                }
                is MarkupItem.RevCloud -> {
                    canvas.drawRect(sx(m.min.x), sy(m.max.y), sx(m.max.x), sy(m.min.y), paint)
                }
                is MarkupItem.PinNote -> {
                    canvas.drawCircle(sx(m.position.x), sy(m.position.y), 7f, paint)
                }
            }
        }

        if (drawTitleBlock) {
            paint.color = Color.parseColor("#0F172A"); paint.strokeWidth = 1.6f
            canvas.drawRect(24f, 24f, w - 24f, h - 24f, paint)
            canvas.drawRect(w - 280f, h - 78f, w - 24f, h - 24f, paint)
            textPaint.color = Color.parseColor("#0F172A"); textPaint.textSize = 12f
            canvas.drawText(doc.fileName, w - 268f, h - 54f, textPaint)
            textPaint.textSize = 9.5f
            canvas.drawText("CadFlow Native • ${doc.entities.size} entities • ${doc.layers.size} layers", w - 268f, h - 36f, textPaint)
        }
    }
}
