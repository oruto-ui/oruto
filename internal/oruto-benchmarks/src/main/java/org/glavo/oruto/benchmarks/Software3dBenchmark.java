package org.glavo.oruto.benchmarks;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.*;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3d;
import org.glavo.oruto.scene3d.mesh.Primitives3d;
import org.glavo.oruto.spi.gpu.GpuFilterMode;
import org.glavo.oruto.spi.gpu.GpuTopology;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNullByDefault;
import org.openjdk.jmh.annotations.*;

/// Measures complete CPU Z-buffer frames with a reused output segment.
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 2, time = 2)
@Measurement(iterations = 2, time = 3)
@Fork(1)
@NotNullByDefault
public class Software3dBenchmark {
    /// Output dimensions shared by all workloads.
    private static final int WIDTH = 800, HEIGHT = 600;
    /// Camera looking along the negative Z axis.
    private static final Camera3d CAMERA = new PerspectiveCamera(new Vec3(0, 0, 3), Vec3.ZERO, Vec3.UNIT_Y,
            (float) Math.toRadians(45), 0.1f, 100);
    /// Maximum rendering threads including the caller. Zero selects the default.
    @Param({"0"})
    public int parallelism;
    /// One renderer per JMH worker.
    private Software3dRasterizer renderer = new Software3dRasterizer();
    /// Tightly packed RGBA8 output.
    private final MemorySegment target = MemorySegment.ofArray(new byte[WIDTH * HEIGHT * 4]);
    /// Heavy vertex reuse with small projected triangles.
    private final Mesh3d dense = Primitives3d.uvSphere(1, 256, 256);
    /// Mostly fragment shading.
    private final Scene3d lit = sphere(Primitives3d.uvSphere(1, 32, 32), 0);
    /// Geometry-heavy rendering at the same projected size.
    private final Scene3d detailed = sphere(dense, 0);
    /// Translated snapshots keep vertex transformation and binning in the measured frame.
    private final Scene3d moved = sphere(dense, 0.12f);
    /// Unlit objects have no per-vertex normal requirements.
    private final Scene3d flat = unlit(0), flatMoved = unlit(0.12f);
    /// Many independently transformed instances sharing a mesh and tint.
    private final Scene3d cubes = cubes(0), cubesMoved = cubes(0.02f);
    /// Alternates between the two poses.
    private boolean alternate;
    /// Long narrow faces occupying only a fraction of their screen bounds.
    private final Scene3d strips = diagonals();
    /// Bilinear texture samples on a low-polygon sphere.
    private final Scene3d textured = textured();
    /// Geometry outside the frustum.
    private final Scene3d hidden = sphere(dense, 8);
    /// Overlapping translucent surfaces on a transparent background.
    private final Scene3d layers = layers(true);
    /// Opaque surfaces submitted from far to near.
    private final Scene3d covered = layers(false);

    /// Configures the concurrency limit outside measurement.
    @Setup
    public void setup() {
        if (parallelism != 0) renderer = new Software3dRasterizer(parallelism);
    }

    /// Places an indexed sphere at a fixed depth.
    private static Scene3d sphere(Mesh3d mesh, float x) {
        var node = Node3d.of("sphere", mesh, Material3d.DEFAULT_LIT, Mat4.translation(x, 0, 0));
        return new Scene3d(CAMERA, LightRig3d.STUDIO_DEFAULT, Color.BLACK, List.of(node));
    }

    /// Places an unlit copy of the dense mesh at the requested offset.
    private Scene3d unlit(float x) {
        var node = Node3d.of("flat", dense, Material3d.DEFAULT_UNLIT, Mat4.translation(x, 0, 0));
        return new Scene3d(CAMERA, LightRig3d.STUDIO_DEFAULT, Color.BLACK, List.of(node));
    }

    /// Submits small visible nodes so draw preparation is a measurable part of each frame.
    private static Scene3d cubes(float dx) {
        var mesh = Primitives3d.cube(1);
        var model = Mat4.scale(0.045f);
        var nodes = new ArrayList<Node3d>();
        for (int i = 0; i < 1024; i++) {
            float x = ((i % 32) - 15.5f) * 0.09f + dx;
            float y = ((i / 32) - 15.5f) * 0.07f;
            nodes.add(Node3d.of("cube" + i, mesh, Material3d.DEFAULT_LIT,
                    Mat4.translation(x, y, 0).multiply(model)));
        }
        return new Scene3d(CAMERA, LightRig3d.STUDIO_DEFAULT, Color.BLACK, nodes);
    }

    /// Places diagonal strips across the view to measure empty tile rejection.
    private static Scene3d diagonals() {
        var mesh = Mesh3d.builder(GpuTopology.TRIANGLES);
        for (int i = 0; i < 16; i++) {
            float y = i * 0.06f - 0.45f;
            int j = i * 4;
            mesh.vertex(new Vec3(-1.4f, y - 0.8f, 0), Vec3.UNIT_Z, 0, 0, Color.WHITE);
            mesh.vertex(new Vec3(1.4f, y + 0.8f, 0), Vec3.UNIT_Z, 1, 0, Color.WHITE);
            mesh.vertex(new Vec3(1.4f, y + 0.82f, 0), Vec3.UNIT_Z, 1, 1, Color.WHITE);
            mesh.vertex(new Vec3(-1.4f, y - 0.78f, 0), Vec3.UNIT_Z, 0, 1, Color.WHITE);
            mesh.quad(j, j + 1, j + 2, j + 3);
        }
        var node = Node3d.of("strips", mesh.build(), Material3d.DEFAULT_UNLIT, Mat4.IDENTITY);
        return new Scene3d(CAMERA, LightRig3d.STUDIO_DEFAULT, Color.BLACK, List.of(node));
    }

    /// Uses an odd-sized texture to exercise wrapping without a power-of-two assumption.
    private static Scene3d textured() {
        var rgba = new byte[257 * 193 * 4];
        new java.util.Random(413).nextBytes(rgba);
        for (int i = 3; i < rgba.length; i += 4) rgba[i] = -1;
        var texture = Texture3d.ofRgba8(257, 193, rgba, GpuFilterMode.LINEAR);
        var material = Material3d.builder().lit(false).albedoTexture(texture).build();
        var node = Node3d.of("texture", Primitives3d.uvSphere(1, 32, 32), material, Mat4.IDENTITY);
        return new Scene3d(CAMERA, LightRig3d.STUDIO_DEFAULT, Color.BLACK, List.of(node));
    }

    /// Builds a stack of thin, depth-separated slabs.
    private static Scene3d layers(boolean transparent) {
        var mesh = Primitives3d.cube(1);
        var nodes = new ArrayList<Node3d>();
        for (int i = 0; i < 8; i++) {
            var tint = Color.srgb(0.8f, i * 0.1f, 0.2f, transparent ? 0.25f : 1);
            var material = Material3d.builder().baseColor(tint).transparent(transparent).build();
            var model = Mat4.translation(0, 0, (i - 4) * 0.1f).multiply(Mat4.scale(1.5f, 1.5f, 0.05f));
            nodes.add(Node3d.of("slab" + i, mesh, material, model));
        }
        return new Scene3d(CAMERA, LightRig3d.STUDIO_DEFAULT, Color.TRANSPARENT, nodes);
    }

    /// Draws a low-polygon lit sphere.
    @Benchmark
    public MemorySegment litSphere() {
        renderer.render(lit, WIDTH, HEIGHT, target);
        return target;
    }

    /// Draws a densely tessellated lit sphere.
    @Benchmark
    public MemorySegment denseSphere() {
        renderer.render(detailed, WIDTH, HEIGHT, target);
        return target;
    }

    /// Alternates model transforms on the same densely tessellated sphere.
    @Benchmark
    public MemorySegment movingSphere() {
        alternate = !alternate;
        renderer.render(alternate ? detailed : moved, WIDTH, HEIGHT, target);
        return target;
    }

    /// Exercises per-frame geometry processing without fragment lighting.
    @Benchmark
    public MemorySegment movingUnlit() {
        alternate = !alternate;
        renderer.render(alternate ? flat : flatMoved, WIDTH, HEIGHT, target);
        return target;
    }

    /// Updates 1,024 model transforms with a fixed camera and lighting.
    @Benchmark
    public MemorySegment movingNodes() {
        alternate = !alternate;
        renderer.render(alternate ? cubes : cubesMoved, WIDTH, HEIGHT, target);
        return target;
    }

    /// Draws thin diagonal quads with large bounding rectangles.
    @Benchmark
    public MemorySegment diagonalStrips() {
        renderer.render(strips, WIDTH, HEIGHT, target);
        return target;
    }

    /// Renders perspective-correct bilinear texture samples.
    @Benchmark
    public MemorySegment texturedSphere() {
        renderer.render(textured, WIDTH, HEIGHT, target);
        return target;
    }

    /// Renders a frame containing a dense offscreen node.
    @Benchmark
    public MemorySegment offscreenSphere() {
        renderer.render(hidden, WIDTH, HEIGHT, target);
        return target;
    }

    /// Composites overlapping translucent surfaces.
    @Benchmark
    public MemorySegment translucentLayers() {
        renderer.render(layers, WIDTH, HEIGHT, target);
        return target;
    }

    /// Renders a stack with a single visible front surface.
    @Benchmark
    public MemorySegment opaqueLayers() {
        renderer.render(covered, WIDTH, HEIGHT, target);
        return target;
    }
}
