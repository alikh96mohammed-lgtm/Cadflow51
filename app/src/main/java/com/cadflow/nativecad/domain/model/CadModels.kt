package com.cadflow.nativecad.domain.model

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class Vec2(val x: Float, val y: Float) {
    fun distanceTo(other: Vec2): Float = hypot(other.x - x, other.y - y)
    fun midpoint(other: Vec2): Vec2 = Vec2((x + other.x) * 0.5f, (y + other.y) * 0.5f)
}

data class Vec3(val x: Float, val y: Float, val z: Float)

data class BoundingBox2D(
    val minX: Float,
    val minY: Float,
    val maxX: Float,
    val maxY: Float
) {
    val width: Float get() = max(1e-4f, maxX - minX)
    val height: Float get() = max(1e-4f, maxY - minY)
    val center: Vec2 get() = Vec2((minX + maxX) * 0.5f, (minY + maxY) * 0.5f)

    fun intersects(other: BoundingBox2D): Boolean =
        maxX >= other.minX && minX <= other.maxX && maxY >= other.minY && minY <= other.maxY

    fun contains(p: Vec2, pad: Float = 0f): Boolean =
        p.x in (minX - pad)..(maxX + pad) && p.y in (minY - pad)..(maxY + pad)
}

enum class Linetype(val label: String, val intervals: FloatArray?) {
    CONTINUOUS("Continuous", null),
    DASHED("Dashed", floatArrayOf(14f, 8f)),
    DASHDOT("DashDot", floatArrayOf(16f, 6f, 4f, 6f)),
    CENTER("Center", floatArrayOf(22f, 6f, 6f, 6f)),
    HIDDEN("Hidden", floatArrayOf(7f, 5f)),
    DOTTED("Dotted", floatArrayOf(3f, 6f))
}

data class CadLayer(
    val name: String,
    val colorArgb: Long = 0xFFF1F5F9,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val lineWeight: Float = 1.6f,
    val linetype: Linetype = Linetype.CONTINUOUS
)

data class CadBlock(
    val name: String,
    val basePoint: Vec2 = Vec2(0f, 0f),
    val entities: List<CadEntity> = emptyList()
)

sealed class CadEntity {
    abstract val id: String
    abstract val layer: String
    abstract val colorArgb: Long? // null => BYLAYER
    abstract val lineWeight: Float
    abstract val linetype: Linetype
    abstract val elevationZ: Float
    abstract val extrusionHeight: Float
    abstract fun bounds(): BoundingBox2D
    abstract fun typeLabel(): String

    data class Line(
        override val id: String,
        override val layer: String,
        override val colorArgb: Long? = null,
        override val lineWeight: Float = 1.6f,
        override val elevationZ: Float = 0f,
        override val extrusionHeight: Float = 2.8f,
        val start: Vec2,
        val end: Vec2,
        override val linetype: Linetype = Linetype.CONTINUOUS
    ) : CadEntity() {
        override fun bounds() = BoundingBox2D(
            min(start.x, end.x), min(start.y, end.y),
            max(start.x, end.x), max(start.y, end.y)
        )
        override fun typeLabel() = "LINE"
        fun length(): Float = start.distanceTo(end)
    }

    data class Polyline(
        override val id: String,
        override val layer: String,
        override val colorArgb: Long? = null,
        override val lineWeight: Float = 1.6f,
        override val elevationZ: Float = 0f,
        override val extrusionHeight: Float = 2.8f,
        val points: List<Vec2>,
        val closed: Boolean = false,
        override val linetype: Linetype = Linetype.CONTINUOUS,
        val filled: Boolean = false
    ) : CadEntity() {
        override fun bounds(): BoundingBox2D {
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (p in points) {
                if (p.x < minX) minX = p.x
                if (p.y < minY) minY = p.y
                if (p.x > maxX) maxX = p.x
                if (p.y > maxY) maxY = p.y
            }
            return if (minX.isFinite()) BoundingBox2D(minX, minY, maxX, maxY)
            else BoundingBox2D(0f, 0f, 1f, 1f)
        }
        override fun typeLabel() = when {
            filled -> "HATCH"
            closed -> "LWPOLYLINE (Closed)"
            else -> "LWPOLYLINE"
        }
        fun perimeter(): Float {
            if (points.size < 2) return 0f
            var total = 0f
            for (i in 0 until points.lastIndex) total += points[i].distanceTo(points[i + 1])
            if (closed) total += points.last().distanceTo(points.first())
            return total
        }
        fun area(): Float {
            if (!closed || points.size < 3) return 0f
            var sum = 0f
            for (i in points.indices) {
                val p1 = points[i]
                val p2 = points[(i + 1) % points.size]
                sum += (p1.x * p2.y - p2.x * p1.y)
            }
            return abs(sum) * 0.5f
        }
    }

    data class Circle(
        override val id: String,
        override val layer: String,
        override val colorArgb: Long? = null,
        override val lineWeight: Float = 1.6f,
        override val elevationZ: Float = 0f,
        override val extrusionHeight: Float = 2.8f,
        val center: Vec2,
        val radius: Float,
        override val linetype: Linetype = Linetype.CONTINUOUS,
        val filled: Boolean = false
    ) : CadEntity() {
        override fun bounds() = BoundingBox2D(
            center.x - radius, center.y - radius,
            center.x + radius, center.y + radius
        )
        override fun typeLabel() = "CIRCLE"
        fun circumference(): Float = (2.0 * Math.PI * radius).toFloat()
        fun area(): Float = (Math.PI * radius * radius).toFloat()
    }

    data class Arc(
        override val id: String,
        override val layer: String,
        override val colorArgb: Long? = null,
        override val lineWeight: Float = 1.6f,
        override val elevationZ: Float = 0f,
        override val extrusionHeight: Float = 0f,
        val center: Vec2,
        val radius: Float,
        val startAngleDeg: Float,
        val sweepAngleDeg: Float,
        override val linetype: Linetype = Linetype.CONTINUOUS
    ) : CadEntity() {
        override fun bounds() = BoundingBox2D(
            center.x - radius, center.y - radius,
            center.x + radius, center.y + radius
        )
        override fun typeLabel() = "ARC"
        fun arcLength(): Float = abs(Math.toRadians(sweepAngleDeg.toDouble())).toFloat() * radius
    }

    data class TextAnnotation(
        override val id: String,
        override val layer: String,
        override val colorArgb: Long? = null,
        override val lineWeight: Float = 1.2f,
        override val elevationZ: Float = 0f,
        override val extrusionHeight: Float = 0f,
        val position: Vec2,
        val text: String,
        val height: Float = 0.45f,
        override val linetype: Linetype = Linetype.CONTINUOUS
    ) : CadEntity() {
        override fun bounds(): BoundingBox2D {
            val w = max(height, text.length * height * 0.55f)
            return BoundingBox2D(position.x, position.y - height * 0.3f, position.x + w, position.y + height)
        }
        override fun typeLabel() = "MTEXT"
    }

    data class BlockInsert(
        override val id: String,
        override val layer: String,
        override val colorArgb: Long? = null,
        override val lineWeight: Float = 1.4f,
        override val elevationZ: Float = 0f,
        override val extrusionHeight: Float = 0f,
        val blockName: String,
        val insertionPoint: Vec2,
        val scaleX: Float = 1f,
        val scaleY: Float = 1f,
        val rotationDeg: Float = 0f,
        val attributes: Map<String, String> = emptyMap(),
        override val linetype: Linetype = Linetype.CONTINUOUS
    ) : CadEntity() {
        override fun bounds() = BoundingBox2D(
            insertionPoint.x - 0.5f, insertionPoint.y - 0.5f,
            insertionPoint.x + 0.5f, insertionPoint.y + 0.5f
        )
        override fun typeLabel() = "INSERT ($blockName)"
    }
}

data class Mesh3DData(
    val name: String,
    val vertices: FloatArray,
    val normals: FloatArray,
    val triangleCount: Int,
    val center: Vec3,
    val radius: Float
)

data class CadDocument(
    val id: String,
    val fileName: String,
    val format: String,
    val layers: List<CadLayer>,
    val blocks: List<CadBlock> = emptyList(),
    val entities: List<CadEntity>,
    val mesh3D: Mesh3DData? = null,
    val metadata: Map<String, String> = emptyMap()
)

enum class DiffStatus { ADDED, REMOVED, MODIFIED, UNCHANGED }

data class CadDiffResult(
    val baseName: String,
    val compareName: String,
    val added: List<CadEntity>,
    val removed: List<CadEntity>,
    val unchanged: List<CadEntity>
)

sealed class MarkupItem {
    abstract val id: String
    abstract val colorArgb: Long

    data class Callout(
        override val id: String,
        override val colorArgb: Long = 0xFFFB7185,
        val anchor: Vec2,
        val labelPos: Vec2,
        val note: String
    ) : MarkupItem()

    data class RevCloud(
        override val id: String,
        override val colorArgb: Long = 0xFFFBBF24,
        val min: Vec2,
        val max: Vec2
    ) : MarkupItem()

    data class PinNote(
        override val id: String,
        override val colorArgb: Long = 0xFF34D399,
        val position: Vec2,
        val title: String
    ) : MarkupItem()
}

enum class SnapMode(val label: String) {
    ENDPOINT("Endpoint"),
    MIDPOINT("Midpoint"),
    CENTER("Center"),
    INTERSECTION("Intersection"),
    NODE("Node"),
    NEAREST("Nearest")
}

data class SnapResult(val point: Vec2, val mode: SnapMode)

enum class MeasureUnit(val symbol: String, val fromMeters: Float, val decimals: Int) {
    MM("mm", 1000f, 0),
    CM("cm", 100f, 1),
    M("m", 1f, 3),
    IN("in", 39.3701f, 2),
    FT("ft", 3.28084f, 2);

    fun formatLength(meters: Float): String = "%.${decimals}f %s".format(meters * fromMeters, symbol)
    fun formatArea(sqMeters: Float): String = "%.${decimals}f %s²".format(sqMeters * fromMeters * fromMeters, symbol)
}

enum class ToolCategory(val labelEn: String, val labelAr: String) {
    VIEW("View", "عرض"),
    DRAW("Draw", "رسم"),
    MODIFY("Modify", "تعديل"),
    MEASURE("Measure", "قياس"),
    MARKUP("Markup", "ملاحظات"),
    TOOLS("Pro", "أدوات")
}

enum class ActiveTool(val label: String) {
    SELECT("Select"),
    // 2D CAD Drafting
    DRAW_LINE("Line"),
    DRAW_POLYLINE("Polyline"),
    DRAW_RECT("Rectangle"),
    DRAW_CIRCLE("Circle"),
    DRAW_ARC("3-Pt Arc"),
    DRAW_POLYGON("Polygon"),
    DRAW_TEXT("Text"),
    DRAW_HATCH("Hatch"),
    // 2D CAD Modify
    MODIFY_MOVE("Move"),
    MODIFY_COPY("Copy"),
    MODIFY_ROTATE("Rotate"),
    MODIFY_SCALE("Scale"),
    MODIFY_MIRROR("Mirror"),
    MODIFY_OFFSET("Offset"),
    MODIFY_TRIM("Trim"),
    // Precision Measure
    MEASURE_DISTANCE("Distance"),
    MEASURE_AREA("Area"),
    MEASURE_ANGLE("Angle"),
    MEASURE_RADIUS("Radius"),
    // Non-destructive Markup
    MARKUP_CALLOUT("Callout"),
    MARKUP_REVCLOUD("RevCloud"),
    MARKUP_PIN("Field Pin")
}

enum class ViewMode3D(val label: String) {
    SHADED("Shaded"),
    WIREFRAME("Wireframe"),
    XRAY("X-Ray")
}

enum class CameraProjection(val label: String) {
    PERSPECTIVE("Persp"),
    ORTHOGRAPHIC("Ortho")
}

enum class ViewCubePreset(val label: String, val yawDeg: Float, val pitchDeg: Float) {
    TOP("TOP", 0f, 89f),
    ISO("ISO", 42f, 34f),
    FRONT("FRONT", 0f, 2f),
    RIGHT("RIGHT", 90f, 2f),
    BACK("BACK", 180f, 2f),
    LEFT("LEFT", -90f, 2f)
}

enum class AppLanguage(val code: String, val label: String) {
    EN("en", "English"),
    AR("ar", "العربية")
}

enum class AppFontStyle(val labelEn: String, val labelAr: String) {
    GEOMETRIC("Geometric Sans", "هندسي عصري"),
    TECHNICAL("Technical Mono", "تقني أحادي"),
    EDITORIAL("Classic Serif", "كلاسيكي")
}

enum class StandardBlockType(val labelEn: String, val labelAr: String) {
    DOOR_90("Door 90cm", "باب 90 سم"),
    WINDOW_120("Window 120cm", "شباك 120 سم"),
    COLUMN_40("Column 40x40", "عمود خرساني"),
    NORTH_ARROW("North Arrow", "سهم الشمال"),
    WC_FIXTURE("WC Fixture", "حمام / صحي"),
    TREE("Tree Symbol", "شجرة / موقع")
}

data class BoqRow(
    val layerName: String,
    val colorArgb: Long,
    val entityCount: Int,
    val totalLengthMeters: Float,
    val totalAreaSqMeters: Float
)

data class BoqSummary(
    val rows: List<BoqRow>,
    val totalEntities: Int,
    val totalLengthMeters: Float,
    val totalAreaSqMeters: Float,
    val blockCount: Int
)

data class VaultProject(
    val id: String,
    val name: String,
    val folder: String,
    val uriString: String?,
    val format: String,
    val pinned: Boolean,
    val lastOpenedMillis: Long,
    val entityCount: Int
)

object CadAciPalette {
    val colors: List<Long> = listOf(
        0xFFF8FAFC, 0xFF38BDF8, 0xFF34D399, 0xFFA78BFA,
        0xFFFBBF24, 0xFFFB7185, 0xFFEF4444, 0xFFF97316,
        0xFF22C55E, 0xFF14B8A6, 0xFF06B6D4, 0xFF3B82F6,
        0xFF6366F1, 0xFFEC4899, 0xFFEAB308, 0xFF84CC16,
        0xFF94A3B8, 0xFF64748B, 0xFFCBD5E1, 0xFF0F172A
    )
}
