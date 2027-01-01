package org.glavo.oruto.scene3d;

import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateless keyboard camera shortcut handler extracted from {@link Viewport3DWidget}.
@NotNullByDefault
final class Viewport3DInputHandler {
    private Viewport3DInputHandler() {}

    /// Applies arrow-key orbit, +/- zoom, and R/Home reset onto {@code orbitController}.
    /// Returns {@code true} when the event was handled.
    static boolean handleKey(
            RoutedEventContext<KeyEvent> cx,
            @Nullable OrbitCameraController orbitController,
            boolean orbitEnabled,
            boolean zoomEnabled
    ) {
        if (orbitController == null) return false;
        var ev = cx.event();
        if (ev.action() != KeyAction.DOWN && ev.action() != KeyAction.REPEAT) return false;
        boolean handled = switch (ev.physicalKey()) {
            case LEFT -> {
                if (orbitEnabled) {
                    orbitController.orbit(-14f, 0f, 0.008f);
                    yield true;
                }
                yield false;
            }
            case RIGHT -> {
                if (orbitEnabled) {
                    orbitController.orbit(14f, 0f, 0.008f);
                    yield true;
                }
                yield false;
            }
            case UP -> {
                if (orbitEnabled) {
                    orbitController.orbit(0f, -14f, 0.008f);
                    yield true;
                }
                yield false;
            }
            case DOWN -> {
                if (orbitEnabled) {
                    orbitController.orbit(0f, 14f, 0.008f);
                    yield true;
                }
                yield false;
            }
            case R, HOME -> {
                orbitController.reset();
                yield true;
            }
            default -> {
                if (zoomEnabled && "+".equals(ev.text())) {
                    orbitController.zoom(1f / 1.15f);
                    yield true;
                }
                if (zoomEnabled && "-".equals(ev.text())) {
                    orbitController.zoom(1.15f);
                    yield true;
                }
                yield false;
            }
        };
        if (handled) {
            cx.preventDefault();
            cx.stopPropagation();
        }
        return handled;
    }
}
