package org.glavo.oruto.core.control;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyPattern;
import org.glavo.oruto.core.input.ModifierMatch;
import org.glavo.oruto.core.input.ModifierSpec;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerCaptureMode;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticAction;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.text.TextLayoutResult;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A press-and-release action with a centered label and replaceable skin.
@NotNullByDefault
public final class Button extends Control<Button, ControlBehavior<Button>> {
    /// Default contextual gamepad prompt for focused buttons.
    private static final List<GamepadHint> DEFAULT_HINTS =
            List.of(GamepadHint.of(UINavigationAction.CONFIRM, "Activate"));
    /// Shared immutable default keybinding table.
    public static final InputMap<Button> DEFAULT_INPUT_MAP = InputMap.<Button>builder()
            .bind(KeyPattern.down(PhysicalKey.ENTER, ModifierSpec.NONE.withShift(ModifierMatch.ANY)), c -> c.click.run())
            .bind(KeyPattern.down(PhysicalKey.SPACE, ModifierSpec.NONE.withShift(ModifierMatch.ANY)), c -> c.click.run())
            .build();
    /// Shared stateless interaction handler.
    private static final ControlBehavior<Button> BEHAVIOR = new Behavior();
    /// Shared stateless default skin.
    private static final ControlSkin<Button> SKIN = new Skin();
    /// Visible label and default accessible name.
    private final String label;
    /// Activation listener.
    private Runnable click = () -> {};
    /// Captured pointer while armed.
    private int pointer;
    /// Current text metrics, absent in a host without fonts.
    private @Nullable TextLayoutResult layout;

    /// Creates a button with the standard presentation.
    public Button(String label) {
        super(BEHAVIOR, SKIN);
        this.label = Objects.requireNonNull(label);
        onNavigation(org.glavo.oruto.core.input.EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() != org.glavo.oruto.spi.controller.UINavigationAction.CONFIRM || isDisabled()) return;
            setPseudoState(PseudoState.PRESSED, cx.event().isPressedOrRepeat());
        });
        focusedValue(FocusedValues.GAMEPAD_HINTS, DEFAULT_HINTS);
    }

    /// Creates a button without a listener.
    public static Button of(String label) {
        return new Button(label);
    }

    /// Creates a button with an activation listener.
    public static Button of(String label, Runnable action) {
        return of(label).onClick(action);
    }

    /// Replaces the activation listener.
    public Button onClick(Runnable action) {
        checkMutation();
        click = Objects.requireNonNull(action);
        return this;
    }

    /// Label used by the default skin.
    public String label() {
        return label;
    }

    /// Centered text can move inside a fixed-height button.
    @Override
    public boolean exportsDynamicBaseline() {
        return true;
    }

    /// Buttons expose no moving hit-test subparts.
    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Whether this binding currently owns a press.
    private boolean pressed() {
        return (pseudoStateMask() & PseudoState.PRESSED.mask()) != 0;
    }

    /// Pointer, keyboard and accessibility activation share the same listener.
    @NotNullByDefault
    private static final class Behavior implements ControlBehavior<Button> {
        /// Activates only when the captured pointer is released inside the visible bounds.
        @Override
        public void pointer(Button c, RoutedEventContext<PointerEvent> cx) {
            var event = cx.event();
            if (event.button() > 1 && (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP)) {
                return;
            }
            int id = event.pointerId();
            if (event.action() == PointerAction.DOWN && !c.pressed()) {
                c.runtime().focusManager().requestFocus(new FocusTarget(c, null), false);
                c.runtime().inputDispatcher().setPointerCapture(id, c, null, PointerCaptureMode.INTERRUPTIBLE);
                c.pointer = id;
                c.setPseudoState(PseudoState.PRESSED, true);
            } else if ((event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL)
                    && c.pressed() && id == c.pointer) {
                c.runtime().inputDispatcher().releasePointerCapture(id);
                c.setPseudoState(PseudoState.PRESSED, false);
                if (event.action() == PointerAction.UP) {
                    var hits = Objects.requireNonNull(c.runtime().lastHitTestSnapshot());
                    int before = hits.entries().size();
                    var pose = c.runtime().visualPose();
                    while ((before = hits.hitIndex(event.x(), event.y(), event.kind(), before, pose)) >= 0) {
                        var current = hits.entries().get(before);
                        if (current.widget() == c) {
                            c.click.run();
                            break;
                        }
                        if (current.policy() != HitTestPolicy.TRANSLUCENT) break;
                    }
                }
            }
        }

        /// Exposes the shared immutable default button keybindings.
        @Override
        public InputMap<Button> defaultInputMap() {
            return DEFAULT_INPUT_MAP;
        }

        /// Unmatched keys perform no action.
        @Override
        public void key(Button c, RoutedEventContext<KeyEvent> cx) {}

        /// Invokes the button without synthesizing pointer input.
        @Override
        public boolean perform(Button c, @Nullable PartId part, SemanticAction action, @Nullable Object arg) {
            if (action != SemanticAction.CLICK || part != null) return false;
            c.click.run();
            return true;
        }
    }

    /// Minimal rounded button with a centered single-line label.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<Button> {
        /// Natural extent so shrinkable flex layouts preserve button dimensions.
        @Override
        public float intrinsic(Button c, IntrinsicKind kind, float crossExtent) {
            var layout = c.shape(c.label, 0);
            var text = layout == null ? Size.ZERO : layout.extent();
            boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            return inline != c.environment().get(org.glavo.oruto.core.environment.Environment.WRITING_MODE).isVertical()
                    ? Math.max(72, text.width() + 24) : Math.max(32, text.height() + 12);
        }

        /// Reserves label padding and reports the centered baseline.
        @Override
        public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
            c.layout = c.shape(c.label, 0);
            var text = c.layout == null ? Size.ZERO : c.layout.extent();
            var size = limits.constrain(new Size(Math.max(72, text.width() + 24), Math.max(32, text.height() + 12)));
            float baseline = c.layout == null ? Float.NaN : c.layout.firstBaseline() + (size.height() - text.height()) / 2;
            return new LayoutMetrics(size.width(), size.height(), baseline, Float.NaN);
        }

        /// Uses style ink and supplies a default fill when none was specified.
        @Override
        public void paint(Button c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 6);
            var fill = c.presented(StyleKey.BACKGROUND);
            if (fill instanceof SolidBrush solid && solid.color().alpha() == 0) {
                fill = Brush.solid(Color.srgb(0.83f, 0.88f, 0.99f));
            }
            boolean disabled = c.isDisabled();
            boolean hovered = (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            boolean hc = c.environment().get(Environment.HIGH_CONTRAST);
            boolean dark = c.environment().get(Environment.SYSTEM_APPEARANCE).colorScheme() == ColorScheme.DARK;
            var bgBrush = fill;
            if (disabled) {
                if (hc || dark) {
                    var base = fill instanceof SolidBrush sb ? sb.color() : Color.srgb(0.22f, 0.24f, 0.28f);
                    bgBrush = Brush.solid(Color.of(base.space(), base.c0(), base.c1(), base.c2(),
                            base.alpha() * (hc ? 0.6f : 0.45f)));
                } else {
                    bgBrush = Brush.solid(Color.srgb(0.88f, 0.89f, 0.91f));
                }
            }
            canvas.fillRoundedRect(shape, bgBrush);
            if (!disabled && c.pressed()) {
                canvas.fillRoundedRect(shape, Brush.solid(dark || hc
                        ? Color.srgb(1, 1, 1, 0.16f) : Color.srgb(0, 0, 0, 0.14f)));
            } else if (!disabled && hovered) {
                canvas.fillRoundedRect(shape, Brush.solid(dark || hc
                        ? Color.srgb(1, 1, 1, 0.08f) : Color.srgb(0, 0, 0, 0.06f)));
            }
            var ink = c.presented(StyleKey.FOREGROUND);
            if (disabled) ink = Color.of(ink.space(), ink.c0(), ink.c1(), ink.c2(), ink.alpha() * 0.45f);
            if (c.layout != null) {
                var text = c.layout;
                var textBrush = Brush.solid(ink);
                canvas.withClip(shape, clip -> clip.drawGlyphRuns(text.glyphRuns(),
                        box.centerX() - text.extent().width() / 2, box.centerY() - text.extent().height() / 2,
                        textBrush));
            }
            if ((c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0 && !disabled) {
                var ring = RoundedRect.of(box.inset(0.75f, 0.75f), org.glavo.oruto.base.geometry.CornerRadii.all(5.25f));
                canvas.strokeRoundedRect(ring, 1.5f, Brush.solid(c.presented(StyleKey.FOREGROUND)));
            }
        }
    }
}
