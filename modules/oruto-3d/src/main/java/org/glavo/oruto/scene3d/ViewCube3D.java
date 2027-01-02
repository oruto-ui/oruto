package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link ViewCube3DWidget}.
@NotNullByDefault
public final class ViewCube3D extends AbstractWidgetSpec<ViewCube3D> {
    /// Bound camera controls driven by clicks, drags, and keyboard shortcuts.
    private final CameraControls3D controls;
    /// Optional preferred square size in logical pixels.
    private final @Nullable Float sizeDp;
    /// Optional callback invoked whenever user interaction modifies the camera.
    private final @Nullable Runnable onCameraChanged;

    /// Full immutable constructor.
    private ViewCube3D(
            WidgetModifiers modifiers,
            CameraControls3D controls,
            @Nullable Float sizeDp,
            @Nullable Runnable onCameraChanged
    ) {
        super(modifiers);
        this.controls = controls;
        this.sizeDp = sizeDp;
        this.onCameraChanged = onCameraChanged;
    }

    /// Creates an interactive view cube spec bound to {@code controls}.
    public static ViewCube3D of(CameraControls3D controls) {
        return new ViewCube3D(WidgetModifiers.EMPTY, Objects.requireNonNull(controls, "controls"), null, null);
    }

    /// Returns a copy with the preferred square widget dimension in logical pixels.
    public ViewCube3D sizeDp(float value) {
        if (!(value > 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("sizeDp must be positive and finite: " + value);
        }
        return new ViewCube3D(modifiers, controls, value, onCameraChanged);
    }

    /// Returns a copy registering a listener invoked whenever user interaction modifies the camera.
    public ViewCube3D onCameraChanged(@Nullable Runnable listener) {
        return new ViewCube3D(modifiers, controls, sizeDp, listener);
    }

    @Override
    protected ViewCube3D withModifiers(WidgetModifiers next) {
        return new ViewCube3D(next, controls, sizeDp, onCameraChanged);
    }

    @Override
    protected Widget createWidget() {
        var widget = new ViewCube3DWidget(controls, onCameraChanged);
        if (sizeDp != null) {
            widget.sizeDp(sizeDp);
        }
        return widget;
    }
}
