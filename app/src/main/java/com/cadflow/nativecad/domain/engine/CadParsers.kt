package com.cadflow.nativecad.domain.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.cadflow.nativecad.domain.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Extension point for Android NDK C++ binary decoders (LibreDWG for .DWG, tinygltf for .GLB/.GLTF).
 */
object NativeCadBridge {
    private var nativeLoaded = false

    init {
        try {
            System.loadLibrary("cadflow_native_bridge")
            nativeLoaded = true
        } catch (_: UnsatisfiedLinkError) {
            nativeLoaded = false
        }
    }

    external fun nativeInspectDwgHeader(headerBytes: ByteArray): String

    fun inspectDwgVersion(bytes: ByteArray): String {
        val code = if (nativeLoaded && bytes.size >= 6) {
            nativeInspectDwgHeader(bytes.copyOf(6))
        } else if (bytes.size >= 6) {
            String(bytes, 0, 6, Charsets.US_ASCII)
        } else "UNKNOWN"
        return when (code) {
            "AC1015" -> "AutoCAD 2000 (AC1015)"
            "AC1018" -> "AutoCAD 2004 (AC1018)"
            "AC1021" -> "AutoCAD 2007 (AC1021)"
            "AC1024" -> "AutoCAD 2010 (AC1024)"
            "AC1027" -> "AutoCAD 2013 (AC1027)"
            "AC1032" -> "AutoCAD 2018+ (AC1032)"
            else -> "DWG ($code)"
        }
    }
}

object CadFileLoader {

    suspend fun loadFromUri(context: Context, uri: Uri): Result<CadDocument> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = resolveFileName(context, uri)
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Unable to open stream for $fileName")
            input.use { stream ->
                when (ext) {
                    "dxf" -> DxfStreamParser.parse(fileName, stream)
                    "obj" -> Mesh3DParser.parseObj(fileName, stream)
                    "stl" -> Mesh3DParser.parseStl(fileName, stream)
                    "dwg" -> parseDwgNativeOffline(context, fileName, stream)
                    "glb", "gltf" -> parseGltfHook(fileName, stream)
                    else -> error("Unsupported format .$ext (Supported: DXF, DWG, OBJ, STL, GLB/GLTF)")
                }
            }
        }
    }

    private suspend fun parseDwgNativeOffline(context: Context, fileName: String, stream: InputStream): CadDocument {
        val bytes = stream.readBytes()
        val version = NativeCadBridge.inspectDwgVersion(bytes)
        // Fast path: some files with .dwg extension are actually ASCII DXF
        val probe = String(bytes, 0, min(bytes.size, 2048), Charsets.ISO_8859_1)
        if (probe.contains("SECTION") && probe.contains("ENTITIES")) {
            return DxfStreamParser.parse(fileName, bytes.inputStream())
        }
        // Full offline binary AutoCAD DWG (AC1015–AC1032) decoding via headless LibreDWG WASM worker -> Native Kotlin CadDocument
        return NativeDwgDecoder.decodeDwgBytes(context.applicationContext, fileName, bytes, version)
    }

    private fun parseGltfHook(fileName: String, stream: InputStream): CadDocument {
        val bytes = stream.readBytes()
        val isGlb = bytes.size >= 4 && String(bytes, 0, 4, Charsets.US_ASCII) == "glTF"
        error(
            if (isGlb) "Detected binary GLB (${bytes.size / 1024} KB). Plug tinygltf/Filament loader into NativeCadBridge for full PBR mesh decoding."
            else "Detected glTF scene. Plug tinygltf loader into NativeCadBridge or open .OBJ/.STL directly."
        )
    }

    private fun resolveFileName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx)
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "drawing.dxf"
    }
}

/**
 * High-speed streaming ASCII DXF parser (non-blocking on Dispatchers.IO).
 * Handles LAYERS, LINE, LWPOLYLINE, CIRCLE, ARC, TEXT, MTEXT, INSERT.
 */
object DxfStreamParser {

    private val aciPalette = mapOf(
        1 to 0xFFEF4444L, 2 to 0xFFFACC15L, 3 to 0xFF4ADE80L,
        4 to 0xFF22D3EEL, 5 to 0xFF60A5FAL, 6 to 0xFFE879F9L,
        7 to 0xFFF1F5F9L, 8 to 0xFF94A3B8L, 9 to 0xFFCBD5E1L,
        30 to 0xFFFB923CL, 40 to 0xFFFBBF24L, 140 to 0xFF38BDF8L
    )

    fun parse(fileName: String, stream: InputStream): CadDocument {
        val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8), 32768)
        val layers = LinkedHashMap<String, CadLayer>()
        val entities = ArrayList<CadEntity>(1024)
        var inEntities = false
        var inTables = false
        var currentType: String? = null
        val tags = ArrayList<Pair<Int, String>>(32)

        fun flushRecord() {
            val t = currentType ?: return
            if (inTables && t == "LAYER") {
                val name = tags.firstOrNull { it.first == 2 }?.second ?: "0"
                val aci = tags.firstOrNull { it.first == 62 }?.second?.toIntOrNull() ?: 7
                val flags = tags.firstOrNull { it.first == 70 }?.second?.toIntOrNull() ?: 0
                layers[name] = CadLayer(
                    name = name,
                    colorArgb = aciPalette[kotlin.math.abs(aci)] ?: 0xFFF1F5F9L,
                    visible = aci >= 0,
                    locked = (flags and 4) != 0
                )
            } else if (inEntities) {
                buildEntity(t, tags, layers)?.let { entities.add(it) }
            }
            tags.clear()
        }

        while (true) {
            val codeLine = reader.readLine() ?: break
            val valLine = reader.readLine() ?: break
            val code = codeLine.trim().toIntOrNull() ?: continue
            val value = valLine.trim()

            if (code == 0) {
                flushRecord()
                when (value) {
                    "SECTION" -> currentType = null
                    "ENDSEC" -> {
                        inEntities = false
                        inTables = false
                        currentType = null
                    }
                    else -> currentType = value
                }
            } else if (code == 2 && currentType == null) {
                if (value == "ENTITIES") inEntities = true
                if (value == "TABLES") inTables = true
            } else {
                tags.add(code to value)
            }
        }
        flushRecord()

        if (layers.isEmpty()) layers["0"] = CadLayer("0")
        if (layers.values.all { !it.visible }) {
            layers.keys.forEach { k -> layers[k] = layers[k]!!.copy(visible = true) }
        }

        return CadDocument(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            format = "DXF",
            layers = layers.values.toList(),
            entities = entities,
            metadata = mapOf(
                "Format" to "AutoCAD DXF",
                "Entities" to entities.size.toString(),
                "Layers" to layers.size.toString()
            )
        )
    }

    private fun buildEntity(
        type: String,
        tags: List<Pair<Int, String>>,
        layers: MutableMap<String, CadLayer>
    ): CadEntity? {
        val layer = tags.firstOrNull { it.first == 8 }?.second?.ifBlank { "0" } ?: "0"
        if (!layers.containsKey(layer)) layers[layer] = CadLayer(layer, 0xFF93C5FDL)
        val aci = tags.firstOrNull { it.first == 62 }?.second?.toIntOrNull()
        val color = aci?.let { aciPalette[kotlin.math.abs(it)] }
        val id = UUID.randomUUID().toString()

        fun f(code: Int, def: Float = 0f) = tags.firstOrNull { it.first == code }?.second?.toFloatOrNull() ?: def

        return when (type) {
            "LINE" -> CadEntity.Line(
                id = id, layer = layer, colorArgb = color,
                start = Vec2(f(10), f(20)), end = Vec2(f(11), f(21))
            )
            "CIRCLE" -> CadEntity.Circle(
                id = id, layer = layer, colorArgb = color,
                center = Vec2(f(10), f(20)), radius = max(1e-4f, f(40, 1f))
            )
            "ARC" -> {
                val sa = f(50, 0f)
                val ea = f(51, 90f)
                val sweep = ((ea - sa) + 360f) % 360f
                CadEntity.Arc(
                    id = id, layer = layer, colorArgb = color,
                    center = Vec2(f(10), f(20)), radius = max(1e-4f, f(40, 1f)),
                    startAngleDeg = sa, sweepAngleDeg = if (sweep == 0f) 360f else sweep
                )
            }
            "LWPOLYLINE" -> {
                val xs = tags.filter { it.first == 10 }.mapNotNull { it.second.toFloatOrNull() }
                val ys = tags.filter { it.first == 20 }.mapNotNull { it.second.toFloatOrNull() }
                val pts = xs.zip(ys) { x, y -> Vec2(x, y) }
                val closed = ((tags.firstOrNull { it.first == 70 }?.second?.toIntOrNull() ?: 0) and 1) != 0
                if (pts.size >= 2) CadEntity.Polyline(id = id, layer = layer, colorArgb = color, points = pts, closed = closed) else null
            }
            "TEXT", "MTEXT" -> {
                val raw = tags.firstOrNull { it.first == 1 }?.second ?: return null
                val clean = raw.replace("\\P", " ").replace(Regex("""\{\\[^;]*;([^}]*)\}"""), "$1").trim()
                if (clean.isEmpty()) null else CadEntity.TextAnnotation(
                    id = id, layer = layer, colorArgb = color,
                    position = Vec2(f(10), f(20)), text = clean, height = max(0.15f, f(40, 0.45f))
                )
            }
            "INSERT" -> {
                val blockName = tags.firstOrNull { it.first == 2 }?.second ?: "BLOCK"
                CadEntity.BlockInsert(
                    id = id, layer = layer, colorArgb = color,
                    blockName = blockName,
                    insertionPoint = Vec2(f(10), f(20)),
                    scaleX = f(41, 1f), scaleY = f(42, 1f), rotationDeg = f(50, 0f)
                )
            }
            else -> null
        }
    }
}

/**
 * Hardware-accelerated 3D Mesh Parser (.OBJ and ASCII/Binary .STL) outputting flat VBO FloatArrays.
 */
object Mesh3DParser {

    fun parseObj(fileName: String, stream: InputStream): CadDocument {
        val verts = ArrayList<Vec3>(1024)
        val triVerts = ArrayList<Float>(4096)
        val triNorms = ArrayList<Float>(4096)
        val reader = BufferedReader(InputStreamReader(stream))
        reader.forEachLine { line ->
            val t = line.trim()
            if (t.startsWith("v ")) {
                val p = t.split(Regex("\\s+"))
                if (p.size >= 4) {
                    verts.add(Vec3(p[1].toFloatOrNull() ?: 0f, p[2].toFloatOrNull() ?: 0f, p[3].toFloatOrNull() ?: 0f))
                }
            } else if (t.startsWith("f ")) {
                val idx = t.split(Regex("\\s+")).drop(1).mapNotNull {
                    it.substringBefore('/').toIntOrNull()?.let { i -> if (i > 0) i - 1 else verts.size + i }
                }
                for (k in 1 until idx.lastIndex) {
                    val a = verts.getOrNull(idx[0]) ?: continue
                    val b = verts.getOrNull(idx[k]) ?: continue
                    val c = verts.getOrNull(idx[k + 1]) ?: continue
                    emitTriangle(a, b, c, triVerts, triNorms)
                }
            }
        }
        val mesh = buildMeshData(fileName, triVerts, triNorms)
        return CadDocument(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            format = "OBJ",
            layers = listOf(CadLayer("3D_MESH", 0xFF2DD4BFL)),
            entities = emptyList(),
            mesh3D = mesh,
            metadata = mapOf("Format" to "Wavefront OBJ", "Triangles" to mesh.triangleCount.toString())
        )
    }

    fun parseStl(fileName: String, stream: InputStream): CadDocument {
        val bytes = stream.readBytes()
        val triVerts = ArrayList<Float>(4096)
        val triNorms = ArrayList<Float>(4096)
        val headerText = String(bytes, 0, min(bytes.size, 80), Charsets.US_ASCII)
        val isAscii = headerText.startsWith("solid") && String(bytes, 0, min(bytes.size, 512), Charsets.US_ASCII).contains("facet normal")

        if (isAscii) {
            val pts = ArrayList<Vec3>(3)
            bytes.inputStream().bufferedReader().forEachLine { ln ->
                val t = ln.trim()
                if (t.startsWith("vertex ")) {
                    val p = t.split(Regex("\\s+"))
                    if (p.size >= 4) pts.add(Vec3(p[1].toFloatOrNull() ?: 0f, p[2].toFloatOrNull() ?: 0f, p[3].toFloatOrNull() ?: 0f))
                    if (pts.size == 3) {
                        emitTriangle(pts[0], pts[1], pts[2], triVerts, triNorms)
                        pts.clear()
                    }
                }
            }
        } else if (bytes.size >= 84) {
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            bb.position(80)
            val count = min(bb.int, (bytes.size - 84) / 50)
            repeat(count) {
                bb.float; bb.float; bb.float // skip stored normal, recompute clean
                val a = Vec3(bb.float, bb.float, bb.float)
                val b = Vec3(bb.float, bb.float, bb.float)
                val c = Vec3(bb.float, bb.float, bb.float)
                bb.short // attribute byte count
                emitTriangle(a, b, c, triVerts, triNorms)
            }
        }

        val mesh = buildMeshData(fileName, triVerts, triNorms)
        return CadDocument(
            id = UUID.randomUUID().toString(),
            fileName = fileName,
            format = "STL",
            layers = listOf(CadLayer("3D_STL", 0xFF38BDF8L)),
            entities = emptyList(),
            mesh3D = mesh,
            metadata = mapOf("Format" to "3D STL", "Triangles" to mesh.triangleCount.toString())
        )
    }

    private fun emitTriangle(a: Vec3, b: Vec3, c: Vec3, outV: MutableList<Float>, outN: MutableList<Float>) {
        val ux = b.x - a.x; val uy = b.y - a.y; val uz = b.z - a.z
        val vx = c.x - a.x; val vy = c.y - a.y; val vz = c.z - a.z
        var nx = uy * vz - uz * vy
        var ny = uz * vx - ux * vz
        var nz = ux * vy - uy * vx
        val len = sqrt(nx * nx + ny * ny + nz * nz).coerceAtLeast(1e-6f)
        nx /= len; ny /= len; nz /= len
        outV.add(a.x); outV.add(a.y); outV.add(a.z)
        outV.add(b.x); outV.add(b.y); outV.add(b.z)
        outV.add(c.x); outV.add(c.y); outV.add(c.z)
        repeat(3) { outN.add(nx); outN.add(ny); outN.add(nz) }
    }

    private fun buildMeshData(name: String, v: List<Float>, n: List<Float>): Mesh3DData {
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        var i = 0
        while (i + 2 < v.size) {
            minX = min(minX, v[i]); maxX = max(maxX, v[i])
            minY = min(minY, v[i + 1]); maxY = max(maxY, v[i + 1])
            minZ = min(minZ, v[i + 2]); maxZ = max(maxZ, v[i + 2])
            i += 3
        }
        val cx = if (minX.isFinite()) (minX + maxX) * 0.5f else 0f
        val cy = if (minY.isFinite()) (minY + maxY) * 0.5f else 0f
        val cz = if (minZ.isFinite()) (minZ + maxZ) * 0.5f else 0f
        val rad = if (minX.isFinite()) max(0.5f, hypot(maxX - minX, maxY - minY) * 0.6f) else 5f
        return Mesh3DData(name, v.toFloatArray(), n.toFloatArray(), v.size / 9, Vec3(cx, cy, cz), rad)
    }

    /** Extrudes 2D CAD walls/polylines/circles into a real OpenGL ES 3.0 mesh! */
    fun extrudeCadDocument(doc: CadDocument): Mesh3DData {
        if (doc.mesh3D != null) return doc.mesh3D
        val v = ArrayList<Float>(4096)
        val n = ArrayList<Float>(4096)
        val visibleLayers = doc.layers.filter { it.visible }.map { it.name }.toSet()

        fun addWallQuad(a: Vec2, b: Vec2, z0: Float, z1: Float) {
            val p1 = Vec3(a.x, a.y, z0); val p2 = Vec3(b.x, b.y, z0)
            val p3 = Vec3(b.x, b.y, z1); val p4 = Vec3(a.x, a.y, z1)
            emitTriangle(p1, p2, p3, v, n)
            emitTriangle(p1, p3, p4, v, n)
        }

        for (e in doc.entities) {
            if (e.layer !in visibleLayers) continue
            val h = if (e.extrusionHeight > 0.05f) e.extrusionHeight else 0.15f
            when (e) {
                is CadEntity.Line -> addWallQuad(e.start, e.end, e.elevationZ, e.elevationZ + h)
                is CadEntity.Polyline -> {
                    for (i in 0 until e.points.lastIndex) addWallQuad(e.points[i], e.points[i + 1], e.elevationZ, e.elevationZ + h)
                    if (e.closed && e.points.size >= 3) addWallQuad(e.points.last(), e.points.first(), e.elevationZ, e.elevationZ + h)
                }
                is CadEntity.Circle -> {
                    val segs = 24
                    for (i in 0 until segs) {
                        val a1 = (i * 2.0 * Math.PI / segs).toFloat()
                        val a2 = ((i + 1) * 2.0 * Math.PI / segs).toFloat()
                        val p1 = Vec2(e.center.x + cos(a1) * e.radius, e.center.y + sin(a1) * e.radius)
                        val p2 = Vec2(e.center.x + cos(a2) * e.radius, e.center.y + sin(a2) * e.radius)
                        addWallQuad(p1, p2, e.elevationZ, e.elevationZ + h)
                    }
                }
                else -> Unit
            }
        }
        return buildMeshData(doc.fileName, v, n)
    }
}
