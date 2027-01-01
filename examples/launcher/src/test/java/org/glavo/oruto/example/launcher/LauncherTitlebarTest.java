package org.glavo.oruto.example.launcher;

import java.io.IOException;
import java.util.EnumSet;
import java.util.function.BiFunction;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.host.VirtualOutputSurface;
import org.glavo.oruto.spi.surface.NonClientHitRegion;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static java.util.Objects.requireNonNull;
import static org.glavo.oruto.spi.surface.NonClientHitRegion.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies the window regions published by the mounted launcher.
@NotNullByDefault
final class LauncherTitlebarTest {
    /// Records the active native caption binding.
    @NotNullByDefault
    private static final class Caption implements TitlebarCapability {
        /// The common host requests a merged caption before mounting.
        private TitlebarMode mode = TitlebarMode.MERGED;
        /// Logical hit test supplied by the mounted titlebar.
        private @Nullable BiFunction<Float, Float, NonClientHitRegion> handler;

        /// Records frame changes.
        @Override public void setTitlebarMode(TitlebarMode mode) { this.mode = mode; }

        /// Returns the current frame.
        @Override public TitlebarMode titlebarMode() { return mode; }

        /// Tracks installation and removal.
        @Override public void setHitTestHandler(@Nullable BiFunction<Float, Float, NonClientHitRegion> handler) {
            this.handler = handler;
        }

        /// Uses the default button dimensions.
        @Override public Rect captionControlsInset() { return Rect.EMPTY; }
    }

    /// Resizing and switching languages must leave the drag strip and all three buttons accessible.
    @Test
    void mergedCaption() throws IOException {
        var caption = new Caption();
        LauncherFixture.run(shell -> shell.buildRoot(caption), shell -> {
            var store = shell.ui.store;
            var surface = (VirtualOutputSurface) store.context.window();
            var session = store.context.session();
            store.applyTheme(LauncherModels.ThemeFamily.MATERIAL_3);
            store.selectSection(LauncherModels.LauncherSection.ACCOUNTS);
            for (int width : new int[]{1280, 540, 760, 849, 850}) {
                surface.resize(new Size(width, 800), 1);
                if (width != 1280) store.toggleLanguage();
                session.commit();
                session.commit();
                assertEquals(TitlebarMode.MERGED, caption.mode);
                var hit = requireNonNull(caption.handler);
                var regions = EnumSet.noneOf(NonClientHitRegion.class);
                for (float x = 10; x < width; x += 10) regions.add(hit.apply(x, 20f));
                assertTrue(regions.containsAll(EnumSet.of(DRAG_AREA, MINIMIZE_BUTTON, MAXIMIZE_BUTTON, CLOSE_BUTTON)),
                        () -> width + " dp: " + regions);
                assertEquals(DRAG_AREA, hit.apply(180f, 20f));
                assertEquals(CLIENT, hit.apply(width / 2f, 150f));
            }
        });
        assertNull(caption.handler);
        assertEquals(TitlebarMode.SYSTEM, caption.mode);
    }
}
