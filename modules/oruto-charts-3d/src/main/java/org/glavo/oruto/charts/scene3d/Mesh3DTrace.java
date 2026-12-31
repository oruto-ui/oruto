package org.glavo.oruto.charts.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Wraps an arbitrary {@code :oruto-3d} {@link Mesh3D} and {@link Material3D} directly inside a {@code Chart3DWidget} plot.
@NotNullByDefault
public final class Mesh3DTrace implements Trace3D {
    /// Stable trace identifier.
    private final String id;
    /// Display name.
    private final String name;
    /// Custom geometry mesh.
    private final Mesh3D mesh;
    /// Surface material.
    private final Material3D material;
    /// Initial visibility flag.
    private final boolean initiallyVisible;
    /// Legend inclusion flag.
    private final boolean showInLegend;

    /// Full immutable constructor.
    private Mesh3DTrace(String id, String name, Mesh3D mesh, Material3D material,
                        boolean initiallyVisible, boolean showInLegend) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.mesh = Objects.requireNonNull(mesh, "mesh");
        this.material = Objects.requireNonNull(material, "material");
        this.initiallyVisible = initiallyVisible;
        this.showInLegend = showInLegend;
    }

    /// Creates a trace wrapping a custom mesh and material.
    public static Mesh3DTrace of(String name, Mesh3D mesh, Material3D material) {
        return new Mesh3DTrace(name, name, mesh, material, true, true);
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public @Nullable Color color() { return material.baseColor(); }
    @Override public boolean initiallyVisible() { return initiallyVisible; }
    @Override public boolean showInLegend() { return showInLegend; }
    @Override public float opacity() { return material.baseColor().alpha(); }
    @Override public int pointCount() { return mesh.vertexCount(); }

    /// Underlying 3D mesh geometry.
    public Mesh3D mesh() { return mesh; }
    /// Underlying 3D surface material.
    public Material3D material() { return material; }

    /// Returns a copy with an explicit stable identifier.
    public Mesh3DTrace id(String value) {
        return new Mesh3DTrace(value, name, mesh, material, initiallyVisible, showInLegend);
    }

    /// Returns a copy setting initial visibility.
    public Mesh3DTrace visible(boolean value) {
        return new Mesh3DTrace(id, name, mesh, material, value, showInLegend);
    }

    /// Returns a copy setting legend inclusion.
    public Mesh3DTrace showInLegend(boolean value) {
        return new Mesh3DTrace(id, name, mesh, material, initiallyVisible, value);
    }
}
