package org.glavo.oruto.widgets.tests;

import static java.util.Objects.requireNonNull;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.spi.surface.NonClientHitRegion;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.TitlebarMode;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.widgets.TitlebarWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Verifies reactive `TitlebarWidget` inset updates (fullscreen collapse/restore, DPI changes)
/// without remounting, and maximize button hover/press feedback cleared by non-client leave.
@NotNullByDefault
final class TitlebarInsetReactivityTest {
    /// Fake host titlebar capability exposing dynamic inset notifications and height reporting.
    @NotNullByDefault
    private static final class ReactiveCaption implements TitlebarCapability {
        /// Recorded mode transitions.
        final List<TitlebarMode> modes = new ArrayList<>();
        /// Recorded custom titlebar heights reported by the widget.
        final List<Float> heights = new ArrayList<>();
        /// Active mode.
        private TitlebarMode mode = TitlebarMode.SYSTEM;
        /// Current logical caption-controls inset.
        private Rect inset;
        /// Active hit-test callback.
        private @Nullable BiFunction<Float, Float, NonClientHitRegion> hitTest;
        /// Active inset listener.
        private @Nullable Consumer<Rect> insetListener;

        /// Creates a reactive caption initialized with {@code initialInset}.
        ReactiveCaption(Rect initialInset) {
            this.inset = initialInset;
        }

        @Override
        public void setTitlebarMode(TitlebarMode mode) {
            this.mode = mode;
            modes.add(mode);
        }

        @Override
        public TitlebarMode titlebarMode() {
            return mode;
        }

        @Override
        public void setHitTestHandler(@Nullable BiFunction<Float, Float, NonClientHitRegion> handler) {
            this.hitTest = handler;
        }

        @Override
        public Rect captionControlsInset() {
            return inset;
        }

        @Override
        public void setCaptionControlsInsetListener(@Nullable Consumer<Rect> listener) {
            this.insetListener = listener;
        }

        @Override
        public void setTitlebarHeight(float logicalHeight) {
            heights.add(logicalHeight);
        }

        /// Simulates a native fullscreen/DPI inset transition and notifies the subscribed widget.
        void emitInset(Rect next) {
            this.inset = next;
            if (insetListener != null) insetListener.accept(next);
        }

        /// Returns whether a hit-test handler is bound.
        boolean hasHitTest() {
            return hitTest != null;
        }

        /// Returns whether an inset listener is bound.
        boolean hasInsetListener() {
            return insetListener != null;
        }
    }

    /// Updates caption inset across fullscreen enter/exit without remounting or reverting to SYSTEM mode.
    @Test
    void insetUpdatesReflowWithoutRemount() {
        var windowed = new Rect(0f, 0f, 180f, 48f);
        var caption = new ReactiveCaption(windowed);
        var bar = TitlebarWidget.of("Editor").bind(caption);
        try (var h = HeadlessTestPlatform.create(new Size(800, 480), 1f, Color.WHITE)) {
            h.mount(ColumnWidget.create().children(bar),
                    Environment.empty().with(PlatformEtiquette.KEY, PlatformEtiquette.MACOS));
            assertEquals(windowed, bar.reservedCaptionInset());
            assertEquals(List.of(TitlebarMode.MERGED), caption.modes);
            assertTrue(caption.hasInsetListener());
            assertTrue(caption.hasHitTest());
            var initialMax = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Maximize")).bounds();
            assertEquals(60f, initialMax.width(), 1f);
            assertEquals(48f, initialMax.height(), 1f);
            assertFalse(caption.heights.isEmpty());
            assertEquals(48f, caption.heights.getLast(), 0.5f);

            // Simulate entering native macOS fullscreen: traffic lights collapse to Rect.EMPTY.
            h.runtime().runEventBatch(() -> caption.emitInset(Rect.EMPTY));
            h.commit();
            assertTrue(bar.isMounted());
            assertEquals(Rect.EMPTY, bar.reservedCaptionInset());
            assertEquals(List.of(TitlebarMode.MERGED), caption.modes, "Must not remount or flash SYSTEM");
            assertTrue(caption.hasHitTest());
            var fullscreenMax = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Maximize")).bounds();
            assertEquals(44f, fullscreenMax.width(), 1f);
            assertEquals(40f, fullscreenMax.height(), 1f);

            // Simulate exiting fullscreen with a taller 52pt custom toolbar / DPI scale.
            var restored = new Rect(0f, 0f, 198f, 52f);
            h.runtime().runEventBatch(() -> caption.emitInset(restored));
            h.commit();
            assertEquals(restored, bar.reservedCaptionInset());
            assertEquals(List.of(TitlebarMode.MERGED), caption.modes);
            var restoredMax = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Maximize")).bounds();
            assertEquals(66f, restoredMax.width(), 1f);
            assertEquals(52f, restoredMax.height(), 1f);
        }
        assertFalse(caption.hasInsetListener());
        assertFalse(caption.hasHitTest());
        assertEquals(TitlebarMode.SYSTEM, caption.titlebarMode());
    }

    /// Synthesized non-client hover/press/leave events keep maximize button visual feedback synced
    /// and clear hover immediately on `WM_NCMOUSELEAVE`.
    @Test
    void maximizeButtonHoverClearsOnNonClientLeave() {
        var caption = new ReactiveCaption(new Rect(490f, 0f, 150f, 40f));
        var bar = TitlebarWidget.of("Win11").bind(caption);
        try (var h = HeadlessTestPlatform.create(new Size(640, 360), 1f, Color.WHITE)) {
            h.mount(ColumnWidget.create().children(bar),
                    Environment.empty().with(PlatformEtiquette.KEY, PlatformEtiquette.WINDOWS_LINUX));
            var maxNode = requireNonNull(h.findByRoleAndName(SemanticRole.BUTTON, "Maximize"));
            float mx = maxNode.bounds().centerX();
            float my = maxNode.bounds().centerY();
            var hits = requireNonNull(h.runtime().lastHitTestSnapshot());

            // Simulate WM_NCMOUSEMOVE over HTMAXBUTTON.
            h.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.MOVE,
                    mx, my, 1L, hits.surfaceGeneration(), hits.commitVersion()));
            h.commit();
            var hovered = requireNonNull(hits.hitTest(mx, my, PointerKind.MOUSE, h.runtime().visualPose())).widget();
            assertTrue((hovered.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0,
                    "Maximize button must show hover state during HTMAXBUTTON hover");

            // Simulate WM_NCLBUTTONDOWN over HTMAXBUTTON.
            h.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    mx, my, 2L, hits.surfaceGeneration(), hits.commitVersion()));
            h.commit();
            assertTrue((hovered.pseudoStateMask() & PseudoState.PRESSED.mask()) != 0,
                    "Maximize button must show pressed state during HTMAXBUTTON press");

            // Simulate WM_NCMOUSELEAVE clearing hover and active feedback immediately.
            h.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.CANCEL,
                    0, 0, 3L, hits.surfaceGeneration(), hits.commitVersion()));
            h.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.LEAVE,
                    0, 0, 4L, hits.surfaceGeneration(), hits.commitVersion()));
            h.commit();
            assertEquals(0, hovered.pseudoStateMask() & PseudoState.HOVERED.mask(),
                    "Hover state must clear immediately on WM_NCMOUSELEAVE");
            assertEquals(0, hovered.pseudoStateMask() & PseudoState.PRESSED.mask(),
                    "Pressed state must clear immediately on WM_NCMOUSELEAVE");
        }
    }
}
