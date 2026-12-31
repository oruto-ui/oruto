package org.glavo.oruto.example.benchmark.scenes;

import java.util.ArrayList;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Viewport3D;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Embedded Viewport3D rendering an orbiting lit 3D mesh cluster beneath a translucent 2D HUD overlay.
@NotNullByDefault
public final class Viewport3DHUDScene implements BenchmarkScene {
    private static final int ORBITING_NODES = 12;

    private @Nullable Mesh3D coreMesh;
    private @Nullable Mesh3D satelliteMesh;
    private @Nullable Signal<Scene3D> sceneSignal;
    private @Nullable Signal<String> hudSignal;

    @Override public String id() { return "viewport_3d_hud"; }
    @Override public String title() { return "3D Viewport + 2D HUD Overlay"; }
    @Override public String category() { return "3D"; }
    @Override public float weight() { return 1.25f; }
    @Override public String description() { return "Orbiting lit 3D mesh scene composited beneath a translucent 2D HUD"; }

    @Override
    public WidgetSpec build(BenchmarkSceneContext cx) {
        coreMesh = Primitives3D.cube(1.8f);
        satelliteMesh = Primitives3D.cube(0.55f);
        var scene = Signal.of(buildScene(0));
        var hud = Signal.of("3D Scene · frame 0");
        sceneSignal = scene;
        hudSignal = hud;

        var overlay = Box.of(
                Box.of(
                        Flex.column(
                                Text.of("Viewport3D Composited HUD").fontSize(14f).color(Color.WHITE),
                                Text.of(hud).fontSize(12f).color(Color.argb8(0xFF93C5FD))
                        ).gap(4f)
                ).padding(14f, 10f).cornerRadius(10f).background(Color.argb8(0xAA0F172A))
        ).padding(20f, 20f);

        return Stack.of(
                Viewport3D.controlled(scene),
                overlay
        );
    }

    @Override
    public void step(int frameIndex, long simTimeNanos) {
        @Nullable var signal = sceneSignal;
        if (signal != null) {
            signal.set(buildScene(frameIndex));
        }
        if (hudSignal != null && frameIndex % 4 == 0) {
            hudSignal.set("3D Scene · frame " + frameIndex);
        }
    }

    @Override
    public void reset() {
        sceneSignal = null;
        hudSignal = null;
        coreMesh = null;
        satelliteMesh = null;
    }

    /// Constructs one deterministic orbiting camera and lit mesh cluster snapshot.
    private Scene3D buildScene(int frame) {
        float t = frame * 0.035f;
        var core = coreMesh != null ? coreMesh : Primitives3D.cube(1.8f);
        var sat = satelliteMesh != null ? satelliteMesh : Primitives3D.cube(0.55f);
        var nodes = new ArrayList<Node3D>(ORBITING_NODES + 1);
        nodes.add(Node3D.of("core", core,
                Material3D.builder().baseColor(Color.argb8(0xFF3B82F6)).shininess(32f).build(),
                Mat4.rotationY(t * 0.7f).multiply(Mat4.rotationX(t * 0.4f))));
        int[] palette = {0xFF38BDF8, 0xFFF43F5E, 0xFF34D399, 0xFFFBBF24, 0xFFA78BFA, 0xFFFB923C};
        for (int i = 0; i < ORBITING_NODES; i++) {
            float angle = t + i * (float) (Math.PI * 2.0 / ORBITING_NODES);
            float radius = 2.9f + (i % 2) * 0.6f;
            float y = (float) Math.sin(t * 1.4f + i * 0.8f) * 1.05f;
            var xform = Mat4.translation((float) Math.cos(angle) * radius, y, (float) Math.sin(angle) * radius)
                    .multiply(Mat4.rotationY(-angle * 1.5f))
                    .multiply(Mat4.rotationX(t + i));
            nodes.add(Node3D.of("sat-" + i, sat,
                    Material3D.builder().baseColor(Color.argb8(palette[i % palette.length])).shininess(16f).build(),
                    xform));
        }
        var camera = new PerspectiveCamera(
                new Vec3((float) Math.sin(t * 0.25f) * 6.5f, 3.0f, (float) Math.cos(t * 0.25f) * 6.5f),
                Vec3.ZERO,
                Vec3.UNIT_Y,
                (float) Math.toRadians(45.0),
                0.2f,
                60f);
        return new Scene3D(camera, LightRig3D.STUDIO_DEFAULT, Color.argb8(0xFF0B1120), nodes);
    }
}
