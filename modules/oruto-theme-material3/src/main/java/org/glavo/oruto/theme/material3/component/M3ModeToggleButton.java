package org.glavo.oruto.theme.material3.component;

import java.util.function.BooleanSupplier;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.jetbrains.annotations.NotNullByDefault;

/// Keyboard-accessible picker toggle displaying the destination input mode.
@NotNullByDefault
final class M3ModeToggleButton extends Widget implements OverlayPainter {
    /// Destination shown when leaving keyboard entry.
    @NotNullByDefault
    enum Mode {
        /// Date picker grid.
        CALENDAR,
        /// Time picker dial.
        CLOCK
    }

    /// Graphical input mode offered by the picker.
    private final Mode mode;
    /// Whether the next activation switches to keyboard entry.
    private final BooleanSupplier showKeyboard;

    /// Creates a toggle with the accessible name of the corresponding picker action.
    M3ModeToggleButton(Mode mode, BooleanSupplier showKeyboard, Runnable onToggle) {
        this.mode = mode;
        this.showKeyboard = showKeyboard;
        focusable(true);
        semanticName(mode == Mode.CALENDAR ? "Toggle input mode" : "Toggle dial or keyboard input");
        onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                cx.stopPropagation();
                onToggle.run();
            }
        });
        onKey(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == KeyAction.DOWN
                    && (cx.event().physicalKey() == PhysicalKey.ENTER
                    || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                cx.preventDefault();
                cx.stopPropagation();
                onToggle.run();
            }
        });
    }

    /// Updates the glyph whenever the picker mode changes.
    @Override protected void onMount() {
    super.onMount();
        watchPaint(showKeyboard::getAsBoolean);
    }

    /// Exposes the picker toggle as a button.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.BUTTON;
    }

    /// Reserves a square hit target.
    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(40f, 40f));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Draws the keyboard, calendar, or clock glyph with a focus ring.
    @Override public void paintOverlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var ink = Material3Tokens.from(environment()).colors().onSurfaceVariant();
        var b = Brush.solid(ink);
        float cx = bounds.centerX();
        float cy = bounds.centerY();
        if (showKeyboard.getAsBoolean()) {
            var body = RoundedRect.of(new Rect(cx - 10f, cy - 7f, 20f, 14f), CornerRadii.all(2f));
            canvas.strokeRoundedRect(body, 1.6f, b);
            for (int r = 0; r < 2; r++) {
                for (int c = 0; c < 4; c++) {
                    canvas.fillRect(new Rect(cx - 7f + c * 4f, cy - 3.5f + r * 3.5f, 2f, 2f), b);
                }
            }
            canvas.fillRect(new Rect(cx - 5f, cy + 3.5f, 10f, 1.6f), b);
        } else if (mode == Mode.CALENDAR) {
            var body = RoundedRect.of(new Rect(cx - 9f, cy - 8f, 18f, 16f), CornerRadii.all(2f));
            canvas.strokeRoundedRect(body, 1.6f, b);
            canvas.fillRect(new Rect(cx - 9f, cy - 3.75f, 18f, 1.5f), b);
            canvas.fillRect(new Rect(cx - 5.8f, cy - 10.5f, 1.6f, 4f), b);
            canvas.fillRect(new Rect(cx + 4.2f, cy - 10.5f, 1.6f, 4f), b);
        } else {
            canvas.strokeCircle(cx, cy, 9f, 1.6f, b);
            var hands = Path.builder();
            hands.moveTo(cx, cy);
            hands.lineTo(cx, cy - 5f);
            hands.moveTo(cx, cy);
            hands.lineTo(cx + 4f, cy + 2f);
            canvas.strokePath(hands.build(), Stroke.width(1.6f), b);
        }
        M3Typography.outerFocusRing(this, canvas, bounds.outset(4f, 4f), bounds, 20f);
    }
}
