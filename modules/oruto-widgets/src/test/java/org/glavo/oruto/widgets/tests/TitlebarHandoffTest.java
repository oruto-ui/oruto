package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.surface.NonClientHitRegion;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.Titlebar;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Regression tests verifying atomic {@link TitlebarCapability} ownership handoff across replacements.
@NotNullByDefault
final class TitlebarHandoffTest {
    /// Recording titlebar capability tracking every mode transition and hit-test handler assignment.
    @NotNullByDefault
    private static final class RecordingTitlebar implements TitlebarCapability {
        /// Recorded mode transitions in call order.
        final List<TitlebarMode> modes = new ArrayList<>();
        /// Recorded nullability of every hit-test handler assignment.
        final List<Boolean> hitTestPresent = new ArrayList<>();
        /// Active mode.
        private TitlebarMode mode = TitlebarMode.SYSTEM;
        /// Active hit-test handler.
        private @Nullable BiFunction<Float, Float, NonClientHitRegion> handler;

        @Override
        public TitlebarMode titlebarMode() {
            return mode;
        }

        @Override
        public void setTitlebarMode(TitlebarMode mode) {
            this.mode = mode;
            modes.add(mode);
        }

        @Override
        public Rect captionControlsInset() {
            return new Rect(0f, 0f, 132f, 36f);
        }

        @Override
        public void setHitTestHandler(@Nullable BiFunction<Float, Float, NonClientHitRegion> handler) {
            this.handler = handler;
            hitTestPresent.add(handler != null);
        }

        /// Reports whether a non-null hit-test handler is currently bound.
        boolean hasHandler() {
            return handler != null;
        }
    }

    /// Replacing one Titlebar with another never flashes SYSTEM mode or a null hit-test handler.
    @Test
    void replacementHandsOffWithoutRevertingToSystem() {
        var capability = new RecordingTitlebar();
        var branch = Signal.of("A");
        var env = Themes.light().environment().with(TextWidget.FONTS, TestFonts.chain());
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(800, 600), 1f, Color.WHITE);
            ui.mount(Switch.of(branch, key -> switch (key) {
                case "A" -> Titlebar.of("Window A").bind(capability);
                case "B" -> Titlebar.of("Window B").bind(capability);
                default -> Box.create();
            }), env);
            ui.commitFrame(1_000_000L);
            ui.commitFrame(2_000_000L);
            assertEquals(List.of(TitlebarMode.MERGED), capability.modes);
            assertTrue(capability.hasHandler());

            capability.modes.clear();
            capability.hitTestPresent.clear();

            // Swap Titlebar A -> Titlebar B inside the same Switch commit.
            branch.set("B");
            ui.commitFrame(3_000_000L);
            ui.commitFrame(4_000_000L);
            assertFalse(capability.modes.contains(TitlebarMode.SYSTEM),
                    "Handoff must never transiently revert to SYSTEM: " + capability.modes);
            assertFalse(capability.hitTestPresent.contains(Boolean.FALSE),
                    "Handoff must never flash a null hit-test handler: " + capability.hitTestPresent);
            assertEquals(TitlebarMode.MERGED, capability.titlebarMode());
            assertTrue(capability.hasHandler());

            // Unmounting to a non-titlebar branch cleanly restores SYSTEM mode.
            branch.set("NONE");
            ui.commitFrame(5_000_000L);
            ui.commitFrame(6_000_000L);
            assertEquals(TitlebarMode.SYSTEM, capability.titlebarMode());
            assertFalse(capability.hasHandler());
        }
    }
}
