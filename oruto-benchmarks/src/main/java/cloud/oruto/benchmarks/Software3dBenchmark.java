package cloud.oruto.benchmarks;

import cloud.oruto.base.color.Color;
import cloud.oruto.scene3d.*;
import cloud.oruto.scene3d.math.Mat4;
import cloud.oruto.scene3d.math.Vec3;
import cloud.oruto.scene3d.mesh.Mesh3d;
import cloud.oruto.scene3d.mesh.Primitives3d;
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
    /// Alternates between the two poses.
    private boolean alternate;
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
