package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.ControlSkinProvider;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Exercises mounted presentation changes through the real event route.
@NotNullByDefault
final class ControlSkinLifecycleTest {
    /// Records a skin lifetime without intercepting button activation.
    @NotNullByDefault
    private record Skin(String id, List<String> log) implements ControlSkin<Button> {
        /// Records attachment.
        @Override public void install(Button c) { log.add("install " + id); }
        /// Records retirement.
        @Override public void uninstall(Button c) { log.add("uninstall " + id); }
        /// Records contacts in dispatch order.
        @Override public void onPointer(Button c, RoutedEventContext<PointerEvent> cx) {
            log.add(cx.event().action().name());
        }
        /// Covers the test viewport.
        @Override public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
            return LayoutMetrics.of(100, 40);
        }
        /// No graphics needed.
        @Override public void paint(Button c, Canvas canvas, Rect box, float scale) {}
    }

    /// Both provider and explicit replacements retire their predecessor exactly once.
    @Test void mountedReplacement() {
        var log = new ArrayList<String>();
        var revision = Signal.of(new Skin("first", log));
        var provider = new ControlSkinProvider() {
            /// Publishes the current skin identity.
            @Override public Object skinRevision() { return revision.get(); }
            /// The test tree consists solely of a button.
            @Override @SuppressWarnings("unchecked")
            public <C extends Control<?, ?>> ControlSkin<C> resolve(C c, ControlSkin<C> fallback) {
                return (ControlSkin<C>) revision.peek();
            }
        };
        var button = Button.of("Save", () -> log.add("click"));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 40), 1, Color.WHITE);
            ui.mount(button, Environment.empty().with(ControlSkinProvider.KEY, provider));
            ui.commitFrame(1);
            for (var action : List.of(PointerAction.DOWN, PointerAction.UP)) {
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, action,
                        20, 20, 1, ui.surfaceGeneration(), ui.commitVersion()));
            }
            revision.set(new Skin("second", log));
            ui.commitFrame(2);
            button.skin(new Skin("local", log));
            button.skin(button.skin());
        }
        assertEquals(List.of("install first", "DOWN", "UP", "click", "uninstall first",
                "install second", "uninstall second", "install local", "uninstall local"), log);
    }
}
