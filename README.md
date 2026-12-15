# CadFlow Native — 100% Native Android CAD & 3D Engineering Workspace

- **Stack**: Kotlin 2.0.21, Jetpack Compose + Material 3, OpenGL ES 3.0 (GLSL ES 3.00), Android NDK C++ JNI bridge hook, Coroutines, Storage Access Framework (SAF), and Offline-First Local Vault.
- **Zero WebView / Zero Clutter**: Launches directly into a 120Hz edge-to-edge engineering workspace.
- **Included Native Modules**:
  - `Cad2DViewport.kt`: 120Hz Compose Canvas with frustum culling, unlimited zoom (`1e-6..1e6`), OSNAP reticle + haptics, Field/Sunlight high-contrast mode, Revision Diff overlay, and non-destructive Markup layer.
  - `Cad3DGlSurface.kt`: Hardware-accelerated OpenGL ES 3.0 renderer with Shaded/Wireframe/X-Ray modes, Perspective/Orthographic camera, and live Z-axis Section Cut clipping.
  - `CadParsers.kt`: Streaming ASCII DXF parser, Wavefront OBJ & ASCII/Binary STL parser, 2D-to-3D wall extrusion, and C++ NDK/JNI extension hook (`app/src/main/cpp/cad_native_bridge.cpp`) for linking LibreDWG / tinygltf.
  - `CadGeometryEngine.kt`: Outlier-proof bounding box, 6-mode OSNAP, Distance/Area/Angle measurements, spatial-hash Revision Diff engine, and high-res PNG/PDF/DXF exporter.
