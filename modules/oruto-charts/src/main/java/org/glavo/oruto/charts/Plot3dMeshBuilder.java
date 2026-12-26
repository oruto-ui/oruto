package org.glavo.oruto.charts;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.charts.data.CategoryColumn;
import org.glavo.oruto.charts.data.DoubleColumn;
import org.glavo.oruto.charts.scale.AxisTick;
import org.glavo.oruto.charts.scale.ColorScale;
import org.glavo.oruto.charts.trace.Line3dTrace;
import org.glavo.oruto.charts.trace.Mesh3dTrace;
import org.glavo.oruto.charts.trace.Scatter3dTrace;
import org.glavo.oruto.charts.trace.Surface3dTrace;
import org.glavo.oruto.charts.trace.Trace3d;
import org.glavo.oruto.scene3d.Camera3d;
import org.glavo.oruto.scene3d.Material3d;
import org.glavo.oruto.scene3d.Node3d;
import org.glavo.oruto.scene3d.PickHit3d;
import org.glavo.oruto.scene3d.Scene3d;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3d;
import org.glavo.oruto.scene3d.mesh.Primitives3d;
import org.glavo.oruto.spi.gpu.GpuCullMode;
import org.glavo.oruto.spi.gpu.GpuDepthState;
import org.glavo.oruto.spi.gpu.GpuTopology;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Internal pure-Java builder turning a {@link Plot3dModel} into cached {@link Node3d} geometry,
/// adaptive camera-facing back walls, color bar specs, and $O(1)$ ray-pick decoders.
@NotNullByDefault
final class Plot3dMeshBuilder {
    /// Cached reusable geometry for one {@code (Plot3dModel, hiddenIds)} snapshot.
    @NotNullByDefault
    static final class CompiledPlot {
        private final Plot3dSpace space;
        private final List<Node3d> traceNodes;
        private final Map<String, ScatterMeta> scatterMeta;
        private final Map<String, Trace3d> traceById;
        private final @Nullable ColorBarSpec colorBar;
        private final Map<WallKey, List<Node3d>> wallCache = new ConcurrentHashMap<>();

        CompiledPlot(Plot3dSpace space, List<Node3d> traceNodes, Map<String, ScatterMeta> scatterMeta,
                     Map<String, Trace3d> traceById, @Nullable ColorBarSpec colorBar) {
            this.space = space;
            this.traceNodes = traceNodes;
            this.scatterMeta = scatterMeta;
            this.traceById = traceById;
            this.colorBar = colorBar;
        }

        Plot3dSpace space() { return space; }
        List<Node3d> traceNodes() { return traceNodes; }
        Map<String, ScatterMeta> scatterMeta() { return scatterMeta; }
        Map<String, Trace3d> traceById() { return traceById; }
        @Nullable ColorBarSpec colorBar() { return colorBar; }

        /// Returns cached adaptive back-wall nodes keyed by camera octant, colors, and locale.
        List<Node3d> cachedWalls(Plot3dModel model, Vec3 camPos, Color wallFill,
                                 Color gridColor, Color spineColor, Locale locale) {
            int octant = (camPos.x() >= 0f ? 1 : 0)
                    | (camPos.y() >= 0f ? 2 : 0)
                    | (camPos.z() >= 0f ? 4 : 0);
            var key = new WallKey(octant, wallFill.toRgba8(), gridColor.toRgba8(), spineColor.toRgba8(), locale);
            List<Node3d> existing = wallCache.get(key);
            if (existing != null) return existing;
            if (wallCache.size() >= 16) {
                wallCache.clear();
            }
            List<Node3d> built = buildAdaptiveWalls(model, space, camPos, wallFill, gridColor, spineColor, locale);
            wallCache.put(key, built);
            return built;
        }
    }

    /// Cache key identifying one camera octant and theme/locale styling combination for 3D chart walls.
    @NotNullByDefault
    private record WallKey(int octant, int wallRgba, int gridRgba, int spineRgba, Locale locale) {}

    /// Metadata describing a right-hand continuous color bar.
    @NotNullByDefault
    record ColorBarSpec(ColorScale scale, double min, double max, String title) {}

    /// Parallel pick-correlation metadata for a batched {@link Scatter3dTrace}.
    @NotNullByDefault
    record ScatterMeta(Scatter3dTrace trace, int trianglesPerMarker, int[] markerToPointIndex, Color color) {}

    /// Compiled static utility class.
    private Plot3dMeshBuilder() {}

    /// Builds all trace meshes, normals, wireframe overlays, floor projections, and pick maps.
    static CompiledPlot compile(Plot3dModel model, Set<String> hiddenIds) {
        Plot3dSpace space = model.computeSpace(hiddenIds);
        var nodes = new ArrayList<Node3d>();
        var scatterMeta = new HashMap<String, ScatterMeta>();
        var traceById = new HashMap<String, Trace3d>();
        @Nullable ColorBarSpec colorBar = null;

        List<Trace3d> traces = model.traces();
        for (int ti = 0; ti < traces.size(); ti++) {
            Trace3d trace = traces.get(ti);
            traceById.put(trace.id(), trace);
            if (hiddenIds.contains(trace.id())) continue;
            Color fallbackColor = model.palette().colorAt(ti);

            switch (trace) {
                case Surface3dTrace s -> {
                    nodes.addAll(buildSurfaceNodes(s, space));
                    if (colorBar == null && s.showColorBar()) {
                        double[] b = s.resolveColorBounds();
                        colorBar = new ColorBarSpec(s.colorScale(), b[0], b[1], s.colorBarTitle());
                    }
                }
                case Scatter3dTrace sc -> {
                    BuiltScatter bs = buildScatter(sc, space, fallbackColor);
                    if (bs != null) {
                        nodes.add(bs.node());
                        scatterMeta.put(sc.id(), bs.meta());
                    }
                    if (colorBar == null && sc.showColorBar() && sc.colorColumn() != null) {
                        DoubleColumn cc = sc.colorColumn();
                        double lo = cc.min(), hi = cc.max();
                        if (Double.isFinite(lo) && Double.isFinite(hi)) {
                            if (!(hi > lo)) { lo -= 0.5; hi += 0.5; }
                            colorBar = new ColorBarSpec(sc.colorScale(), lo, hi, sc.colorBarTitle());
                        }
                    }
                }
                case Line3dTrace l -> {
                    @Nullable Node3d lineNode = buildLine(l, space, fallbackColor);
                    if (lineNode != null) nodes.add(lineNode);
                    if (colorBar == null && l.showColorBar() && l.colorColumn() != null) {
                        DoubleColumn cc = l.colorColumn();
                        double lo = cc.min(), hi = cc.max();
                        if (Double.isFinite(lo) && Double.isFinite(hi)) {
                            if (!(hi > lo)) { lo -= 0.5; hi += 0.5; }
                            colorBar = new ColorBarSpec(l.colorScale(), lo, hi, l.colorBarTitle());
                        }
                    }
                }
                case Mesh3dTrace m -> nodes.add(Node3d.of(m.id(), m.mesh(), m.material(), Mat4.IDENTITY));
            }
        }
        return new CompiledPlot(space, List.copyOf(nodes), Map.copyOf(scatterMeta), Map.copyOf(traceById), colorBar);
    }

    /// Assembles a complete {@link Scene3d} reusing cached adaptive back-wall planes per camera octant.
    static Scene3d assembleScene(Plot3dModel model, CompiledPlot compiled, Camera3d camera,
                                 Color background, Color wallFill, Color gridColor, Color spineColor,
                                 Locale locale) {
        var all = new ArrayList<Node3d>(compiled.traceNodes().size() + 3);
        if (model.showGridWalls()) {
            all.addAll(compiled.cachedWalls(model, camera.position(), wallFill, gridColor, spineColor, locale));
        }
        all.addAll(compiled.traceNodes());
        return new Scene3d(camera, model.lights(), background, all);
    }

    /// Resolves a {@link PickHit3d} into user-facing {@link Hover3dInfo}.
    static @Nullable Hover3dInfo decodePick(CompiledPlot compiled, PickHit3d hit, Plot3dModel model) {
        String id = hit.node().id();
        @Nullable ScatterMeta sm = compiled.scatterMeta().get(id);
        if (sm != null) {
            int markerIdx = hit.triangleIndex() / sm.trianglesPerMarker();
            if (markerIdx >= 0 && markerIdx < sm.markerToPointIndex().length) {
                int pt = sm.markerToPointIndex()[markerIdx];
                Scatter3dTrace sc = sm.trace();
                @Nullable CategoryColumn labels = sc.labels();
                @Nullable String lbl = labels != null && pt < labels.size() ? labels.label(pt) : null;
                return new Hover3dInfo(sc.id(), sc.name(),
                        sc.x().get(pt), sc.y().get(pt), sc.z().get(pt), pt, lbl, sm.color());
            }
        }
        @Nullable Trace3d trace = compiled.traceById().get(id);
        if (trace == null) return null;
        double[] d = compiled.space().worldToData(hit.worldPoint());
        @Nullable Color c = trace.color();
        if (c == null) {
            int idx = model.traces().indexOf(trace);
            c = idx >= 0 ? model.palette().colorAt(idx) : Color.WHITE;
        }
        return new Hover3dInfo(trace.id(), trace.name(), d[0], d[1], d[2], null, null, c);
    }

    /// Builds smooth surface mesh plus optional lifted wireframe and floor projection sheet.
    private static List<Node3d> buildSurfaceNodes(Surface3dTrace s, Plot3dSpace space) {
        int cols = s.cols();
        int rows = s.rows();
        DoubleColumn xc = s.xCoords();
        DoubleColumn yc = s.yCoords();
        DoubleColumn zc = s.z();
        double[] bounds = s.resolveColorBounds();
        double cLo = bounds[0], cSpan = Math.max(1e-12, bounds[1] - bounds[0]);
        float opacity = s.opacity();
        @Nullable Color solid = s.solidColor();
        ColorScale scale = s.colorScale();

        var mb = Mesh3d.builder(GpuTopology.TRIANGLES);
        int[] vMap = new int[rows * cols];
        Vec3[] posGrid = new Vec3[rows * cols];

        for (int r = 0; r < rows; r++) {
            double dy = yc.get(r);
            for (int c = 0; c < cols; c++) {
                int idx = r * cols + c;
                double dz = zc.get(idx);
                double dx = xc.get(c);
                if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) {
                    vMap[idx] = -1;
                    continue;
                }
                Vec3 p = space.dataToWorld(dx, dy, dz);
                posGrid[idx] = p;
                Color base = solid != null ? solid : scale.sample((dz - cLo) / cSpan);
                Color vertColor = opacity < 1f ? Color.srgb(base.toSrgb().c0(), base.toSrgb().c1(), base.toSrgb().c2(), base.alpha() * opacity) : base;
                vMap[idx] = mb.vertex(p, Vec3.UNIT_Y,
                        (float) c / Math.max(1, cols - 1),
                        (float) r / Math.max(1, rows - 1),
                        vertColor);
            }
        }
        for (int r = 0; r < rows - 1; r++) {
            for (int c = 0; c < cols - 1; c++) {
                int i00 = vMap[r * cols + c];
                int i10 = vMap[r * cols + c + 1];
                int i01 = vMap[(r + 1) * cols + c];
                int i11 = vMap[(r + 1) * cols + c + 1];
                if (i00 >= 0 && i10 >= 0 && i01 >= 0) mb.triangle(i00, i10, i01);
                if (i10 >= 0 && i11 >= 0 && i01 >= 0) mb.triangle(i10, i11, i01);
            }
        }
        mb.recomputeSmoothNormals();
        Mesh3d surfaceMesh = mb.build();

        var matBuilder = Material3d.builder()
                .lit(true)
                .cullMode(GpuCullMode.NONE)
                .specularStrength(s.specularStrength())
                .shininess(s.shininess())
                .transparent(opacity < 0.999f);
        if (opacity < 0.999f) {
            matBuilder.depthState(GpuDepthState.READ_ONLY_LESS_EQUAL);
        }
        var out = new ArrayList<Node3d>(3);
        out.add(Node3d.of(s.id(), surfaceMesh, matBuilder.build(), Mat4.IDENTITY));

        if (s.showWireframe()) {
            var wb = Mesh3d.builder(GpuTopology.LINES);
            int stride = s.wireframeStride();
            Color wireColor = Color.argb8(0x660f172a);
            float lift = 0.006f;
            for (int r = 0; r < rows; r += stride) {
                for (int c = 0; c < cols - 1; c++) {
                    int a = r * cols + c, b = a + 1;
                    if (vMap[a] >= 0 && vMap[b] >= 0) {
                        Vec3 pa = posGrid[a].add(new Vec3(0f, lift, 0f));
                        Vec3 pb = posGrid[b].add(new Vec3(0f, lift, 0f));
                        int ia = wb.vertex(pa, Vec3.UNIT_Y, 0f, 0f, wireColor);
                        int ib = wb.vertex(pb, Vec3.UNIT_Y, 1f, 0f, wireColor);
                        wb.line(ia, ib);
                    }
                }
            }
            for (int c = 0; c < cols; c += stride) {
                for (int r = 0; r < rows - 1; r++) {
                    int a = r * cols + c, b = (r + 1) * cols + c;
                    if (vMap[a] >= 0 && vMap[b] >= 0) {
                        Vec3 pa = posGrid[a].add(new Vec3(0f, lift, 0f));
                        Vec3 pb = posGrid[b].add(new Vec3(0f, lift, 0f));
                        int ia = wb.vertex(pa, Vec3.UNIT_Y, 0f, 0f, wireColor);
                        int ib = wb.vertex(pb, Vec3.UNIT_Y, 1f, 0f, wireColor);
                        wb.line(ia, ib);
                    }
                }
            }
            Mesh3d wireMesh = wb.build();
            if (wireMesh.indexCount() > 0) {
                out.add(Node3d.helper(s.id() + "#wire", wireMesh, Material3d.DEFAULT_UNLIT, Mat4.IDENTITY));
            }
        }

        if (s.projectContourFloor()) {
            var fb = Mesh3d.builder(GpuTopology.TRIANGLES);
            float floorY = -space.halfZ() + 0.004f;
            int[] fMap = new int[rows * cols];
            for (int r = 0; r < rows; r++) {
                double dy = yc.get(r);
                for (int c = 0; c < cols; c++) {
                    int idx = r * cols + c;
                    double dz = zc.get(idx);
                    double dx = xc.get(c);
                    if (!Double.isFinite(dx) || !Double.isFinite(dy) || !Double.isFinite(dz)) {
                        fMap[idx] = -1;
                        continue;
                    }
                    Vec3 p = space.dataToWorld(dx, dy, dz);
                    Color base = solid != null ? solid : scale.sample((dz - cLo) / cSpan);
                    fMap[idx] = fb.vertex(new Vec3(p.x(), floorY, p.z()), Vec3.UNIT_Y, 0f, 0f, base);
                }
            }
            for (int r = 0; r < rows - 1; r++) {
                for (int c = 0; c < cols - 1; c++) {
                    int i00 = fMap[r * cols + c];
                    int i10 = fMap[r * cols + c + 1];
                    int i01 = fMap[(r + 1) * cols + c];
                    int i11 = fMap[(r + 1) * cols + c + 1];
                    if (i00 >= 0 && i10 >= 0 && i01 >= 0) fb.triangle(i00, i10, i01);
                    if (i10 >= 0 && i11 >= 0 && i01 >= 0) fb.triangle(i10, i11, i01);
                }
            }
            Mesh3d floorMesh = fb.build();
            if (floorMesh.indexCount() > 0) {
                out.add(Node3d.helper(s.id() + "#floor", floorMesh,
                        Material3d.builder().lit(false).cullMode(GpuCullMode.NONE).build(), Mat4.IDENTITY));
            }
        }
        return out;
    }

    /// Batched scatter marker pair.
    @NotNullByDefault
    private record BuiltScatter(Node3d node, ScatterMeta meta) {}

    /// Packs all finite scatter points into a single batched {@link Mesh3d}.
    private static @Nullable BuiltScatter buildScatter(Scatter3dTrace sc, Plot3dSpace space, Color fallback) {
        int n = sc.pointCount();
        int finite = 0;
        for (int i = 0; i < n; i++) {
            if (sc.x().isFinite(i) && sc.y().isFinite(i) && sc.z().isFinite(i)) finite++;
        }
        if (finite == 0) return null;

        Mesh3d template = finite <= 400
                ? Primitives3d.uvSphere(1f, 10, 6)
                : Primitives3d.uvSphere(1f, 4, 2); // Octahedron-like low-poly sphere for dense clouds.
        int tVerts = template.vertexCount();
        int tIdx = template.indexCount();
        int trisPerMarker = tIdx / 3;

        @Nullable DoubleColumn sizes = sc.sizeColumn();
        boolean hasValidSizes = sizes != null && Double.isFinite(sizes.min()) && Double.isFinite(sizes.max());
        double sLo = hasValidSizes ? sizes.min() : 0.0;
        double sSpan = hasValidSizes ? Math.max(1e-12, sizes.max() - sLo) : 1.0;
        @Nullable DoubleColumn colors = sc.colorColumn();
        boolean hasValidColors = colors != null && Double.isFinite(colors.min()) && Double.isFinite(colors.max());
        double cLo = hasValidColors ? colors.min() : 0.0;
        double cSpan = hasValidColors ? Math.max(1e-12, colors.max() - cLo) : 1.0;
        Color baseUniform = sc.color() != null ? sc.color() : fallback;
        float opacity = sc.opacity();

        float[] verts = new float[finite * tVerts * Mesh3d.FLOATS_PER_VERTEX];
        int[] indices = new int[finite * tIdx];
        int[] markerToPoint = new int[finite];

        int m = 0;
        for (int i = 0; i < n; i++) {
            if (!sc.x().isFinite(i) || !sc.y().isFinite(i) || !sc.z().isFinite(i)) continue;
            Vec3 center = space.dataToWorld(sc.x().get(i), sc.y().get(i), sc.z().get(i));
            float radius = sc.markerRadius();
            if (hasValidSizes && sizes.isFinite(i)) {
                float t = (float) Math.clamp((sizes.get(i) - sLo) / sSpan, 0.0, 1.0);
                radius = sc.minRadius() + (sc.maxRadius() - sc.minRadius()) * t;
            }
            Color ptColor = (hasValidColors && colors.isFinite(i))
                    ? sc.colorScale().sample((colors.get(i) - cLo) / cSpan)
                    : baseUniform;
            Color lin = ptColor.toLinearSrgb();
            float lr = lin.c0(), lg = lin.c1(), lb = lin.c2(), la = lin.alpha() * opacity;

            int vBase = m * tVerts;
            for (int v = 0; v < tVerts; v++) {
                int so = v * Mesh3d.FLOATS_PER_VERTEX;
                int doff = (vBase + v) * Mesh3d.FLOATS_PER_VERTEX;
                verts[doff] = template.vertexFloat(so) * radius + center.x();
                verts[doff + 1] = template.vertexFloat(so + 1) * radius + center.y();
                verts[doff + 2] = template.vertexFloat(so + 2) * radius + center.z();
                verts[doff + 3] = 1f;
                verts[doff + 4] = template.vertexFloat(so + 4);
                verts[doff + 5] = template.vertexFloat(so + 5);
                verts[doff + 6] = template.vertexFloat(so + 6);
                verts[doff + 7] = 0f;
                verts[doff + 8] = template.vertexFloat(so + 8);
                verts[doff + 9] = template.vertexFloat(so + 9);
                verts[doff + 10] = 0f;
                verts[doff + 11] = 0f;
                verts[doff + 12] = lr;
                verts[doff + 13] = lg;
                verts[doff + 14] = lb;
                verts[doff + 15] = la;
            }
            int iBase = m * tIdx;
            for (int k = 0; k < tIdx; k++) {
                indices[iBase + k] = vBase + template.indexAt(k);
            }
            markerToPoint[m] = i;
            m++;
        }

        Mesh3d mesh = Mesh3d.ofRaw(verts, indices, GpuTopology.TRIANGLES);
        var mat = Material3d.builder()
                .lit(true)
                .specularStrength(0.45f)
                .shininess(36f)
                .transparent(opacity < 0.999f)
                .build();
        return new BuiltScatter(Node3d.of(sc.id(), mesh, mat, Mat4.IDENTITY),
                new ScatterMeta(sc, trisPerMarker, markerToPoint, baseUniform));
    }

    /// Builds a 3D trajectory line mesh breaking cleanly across {@code NaN} entries.
    private static @Nullable Node3d buildLine(Line3dTrace l, Plot3dSpace space, Color fallback) {
        int n = l.pointCount();
        if (n < 2) return null;
        @Nullable DoubleColumn colors = l.colorColumn();
        double cLo = colors != null ? colors.min() : 0.0;
        double cSpan = colors != null ? Math.max(1e-12, colors.max() - cLo) : 1.0;
        Color uniform = l.color() != null ? l.color() : fallback;
        float opacity = l.opacity();

        var b = Mesh3d.builder(GpuTopology.LINES);
        int prevVert = -1;
        for (int i = 0; i < n; i++) {
            if (!l.x().isFinite(i) || !l.y().isFinite(i) || !l.z().isFinite(i)) {
                prevVert = -1;
                continue;
            }
            Vec3 p = space.dataToWorld(l.x().get(i), l.y().get(i), l.z().get(i));
            Color raw = (colors != null && colors.isFinite(i))
                    ? l.colorScale().sample((colors.get(i) - cLo) / cSpan)
                    : uniform;
            Color c = opacity < 1f ? Color.srgb(raw.toSrgb().c0(), raw.toSrgb().c1(), raw.toSrgb().c2(), raw.alpha() * opacity) : raw;
            int idx = b.vertex(p, Vec3.UNIT_Y, 0f, 0f, c);
            if (prevVert >= 0) b.line(prevVert, idx);
            prevVert = idx;
        }
        Mesh3d mesh = b.build();
        if (mesh.indexCount() == 0) return null;
        var mat = Material3d.builder().lit(false).cullMode(GpuCullMode.NONE).transparent(opacity < 0.999f).build();
        return Node3d.helper(l.id(), mesh, mat, Mat4.IDENTITY);
    }

    /// Generates the 3 adaptive back-facing wall planes, tick-aligned gridlines, and outer frame spines.
    private static List<Node3d> buildAdaptiveWalls(Plot3dModel model, Plot3dSpace space, Vec3 camPos,
                                                   Color wallFill, Color gridColor, Color spineColor,
                                                   Locale locale) {
        float hx = space.halfX(), hy = space.halfY(), hz = space.halfZ();
        float[] bw = space.backWallCoords(camPos);
        float bx = bw[0], by = bw[1], bz = bw[2];

        // Translucent backing quads on the 3 farthest walls.
        var qb = Mesh3d.builder(GpuTopology.TRIANGLES);
        // Bottom/Top XZ wall at y = by
        addQuad(qb, new Vec3(-hx, by, -hy), new Vec3(hx, by, -hy), new Vec3(hx, by, hy), new Vec3(-hx, by, hy), wallFill);
        // Side YZ wall at x = bx
        addQuad(qb, new Vec3(bx, -hz, -hy), new Vec3(bx, -hz, hy), new Vec3(bx, hz, hy), new Vec3(bx, hz, -hy), wallFill);
        // Back XY wall at z = bz
        addQuad(qb, new Vec3(-hx, -hz, bz), new Vec3(hx, -hz, bz), new Vec3(hx, hz, bz), new Vec3(-hx, hz, bz), wallFill);
        var wallMat = Material3d.builder()
                .lit(false)
                .cullMode(GpuCullMode.NONE)
                .transparent(true)
                .depthState(GpuDepthState.READ_ONLY_LESS_EQUAL)
                .build();

        // Tick-aligned grid lines lifted slightly inward to avoid Z-fighting with wall quads.
        var gb = Mesh3d.builder(GpuTopology.LINES);
        float ex = bx < 0f ? 0.002f : -0.002f;
        float ey = by < 0f ? 0.002f : -0.002f;
        float ez = bz < 0f ? 0.002f : -0.002f;

        List<AxisTick> xTicks = model.xAxis().scale().generateTicks(space.xRange(), model.xAxis().tickCountHint(), locale, model.xAxis().tickFormatter());
        List<AxisTick> yTicks = model.yAxis().scale().generateTicks(space.yRange(), model.yAxis().tickCountHint(), locale, model.yAxis().tickFormatter());
        List<AxisTick> zTicks = model.zAxis().scale().generateTicks(space.zRange(), model.zAxis().tickCountHint(), locale, model.zAxis().tickFormatter());

        for (AxisTick t : xTicks) {
            float wx = (float) (-hx + 2.0 * hx * space.xScale().toNormalized(t.value(), space.xRange()));
            addLine(gb, new Vec3(wx, by + ey, -hy), new Vec3(wx, by + ey, hy), gridColor);
            addLine(gb, new Vec3(wx, -hz, bz + ez), new Vec3(wx, hz, bz + ez), gridColor);
        }
        for (AxisTick t : yTicks) {
            float wz = (float) (hy - 2.0 * hy * space.yScale().toNormalized(t.value(), space.yRange()));
            addLine(gb, new Vec3(-hx, by + ey, wz), new Vec3(hx, by + ey, wz), gridColor);
            addLine(gb, new Vec3(bx + ex, -hz, wz), new Vec3(bx + ex, hz, wz), gridColor);
        }
        for (AxisTick t : zTicks) {
            float wy = (float) (-hz + 2.0 * hz * space.zScale().toNormalized(t.value(), space.zRange()));
            addLine(gb, new Vec3(bx + ex, wy, -hy), new Vec3(bx + ex, wy, hy), gridColor);
            addLine(gb, new Vec3(-hx, wy, bz + ez), new Vec3(hx, wy, bz + ez), gridColor);
        }

        // Bold outer border spines framing the 3 visible back walls.
        var sb = Mesh3d.builder(GpuTopology.LINES);
        float fx = -bx, fy = -by, fz = -bz;
        // Floor/ceiling rectangle
        addLine(sb, new Vec3(-hx, by, -hy), new Vec3(hx, by, -hy), spineColor);
        addLine(sb, new Vec3(-hx, by, hy), new Vec3(hx, by, hy), spineColor);
        addLine(sb, new Vec3(-hx, by, -hy), new Vec3(-hx, by, hy), spineColor);
        addLine(sb, new Vec3(hx, by, -hy), new Vec3(hx, by, hy), spineColor);
        // Three vertical corners
        addLine(sb, new Vec3(bx, by, bz), new Vec3(bx, fy, bz), spineColor);
        addLine(sb, new Vec3(fx, by, bz), new Vec3(fx, fy, bz), spineColor);
        addLine(sb, new Vec3(bx, by, fz), new Vec3(bx, fy, fz), spineColor);
        // Top edges on back walls
        addLine(sb, new Vec3(bx, fy, bz), new Vec3(fx, fy, bz), spineColor);
        addLine(sb, new Vec3(bx, fy, bz), new Vec3(bx, fy, fz), spineColor);

        return List.of(
                Node3d.helper("__walls", qb.build(), wallMat, Mat4.IDENTITY),
                Node3d.helper("__grid", gb.build(), Material3d.DEFAULT_UNLIT, Mat4.IDENTITY),
                Node3d.helper("__spines", sb.build(), Material3d.DEFAULT_UNLIT, Mat4.IDENTITY));
    }

    /// Appends one unlit quad.
    private static void addQuad(Mesh3d.Builder b, Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, Color c) {
        int i0 = b.vertex(p0, Vec3.UNIT_Y, 0f, 0f, c);
        int i1 = b.vertex(p1, Vec3.UNIT_Y, 1f, 0f, c);
        int i2 = b.vertex(p2, Vec3.UNIT_Y, 1f, 1f, c);
        int i3 = b.vertex(p3, Vec3.UNIT_Y, 0f, 1f, c);
        b.quad(i0, i1, i2, i3);
    }

    /// Appends one line segment.
    private static void addLine(Mesh3d.Builder b, Vec3 a, Vec3 e, Color c) {
        int ia = b.vertex(a, Vec3.UNIT_Y, 0f, 0f, c);
        int ie = b.vertex(e, Vec3.UNIT_Y, 1f, 0f, c);
        b.line(ia, ie);
    }
}
