package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Tri-state choice. Activating a mixed checkbox selects it.
@NotNullByDefault
public final class CheckboxWidget extends FormControl<CheckboxWidget> {
    /// Box supports BACKGROUND, BORDER_COLOR, BORDER_WIDTH and CORNER_RADII.
    public static final PartId BOX = PartId.of("Box");
    /// Checkmark supports FOREGROUND.
    public static final PartId CHECKMARK = PartId.of("Checkmark");
    /// Label supports FOREGROUND.
    public static final PartId LABEL = PartId.of("Label");

    /// Visible label.
    private final String label;
    /// Authoritative value, local or application-owned.
    private final ReadableSignal<CheckState> source;
    /// Writable only in uncontrolled mode.
    private final @Nullable Signal<CheckState> local;
    /// Change request sent after user interaction.
    private Consumer<CheckState> change = ignored -> {};
    /// Optional validation error state controlling MD3 error palette rendering.
    private @Nullable ReadableBooleanSignal invalid;

    /// Creates a locally owned choice.
    public CheckboxWidget(String label, CheckState initial) {
        super(new Skin());
        this.label = Objects.requireNonNull(label);
        local = Signal.of(Objects.requireNonNull(initial));
        source = local;
        semanticName(label);
    }

    /// Binds the source without writing to it.
    private CheckboxWidget(String label, ReadableSignal<CheckState> source, Consumer<CheckState> listener) {
        super(new Skin());
        this.label = Objects.requireNonNull(label);
        this.source = Objects.requireNonNull(source);
        local = null;
        change = Objects.requireNonNull(listener);
        semanticName(label);
    }

    /// Creates an initially unchecked choice.
    public static CheckboxWidget of(String label) {
        return of(label, CheckState.UNCHECKED);
    }

    /// Creates a locally owned choice.
    public static CheckboxWidget of(String label, CheckState initial) {
        return new CheckboxWidget(label, initial);
    }

    /// Reports requested changes while the application retains ownership.
    public static CheckboxWidget controlled(String label, ReadableSignal<CheckState> source, Consumer<CheckState> listener) {
        return new CheckboxWidget(label, source, listener);
    }

    /// Installs the change callback.
    public CheckboxWidget onChange(Consumer<CheckState> listener) {
        checkMutation();
        change = Objects.requireNonNull(listener);
        return this;
    }

    /// Configures a constant validation error state.
    public CheckboxWidget invalid(boolean value) {
        return invalid(Signal.ofBoolean(value));
    }

    /// Binds a reactive validation error state.
    public CheckboxWidget invalid(ReadableSignal<Boolean> value) {
        Objects.requireNonNull(value, "value");
        return invalid(new ReadableBooleanSignal() {
            @Override public boolean get() { return value.get(); }
            @Override public boolean peek() { return value.peek(); }
        });
    }

    /// Binds a reactive validation error state using an unboxed primitive boolean signal.
    public CheckboxWidget invalid(ReadableBooleanSignal value) {
        checkMutation();
        invalid = Objects.requireNonNull(value);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Whether this checkbox is currently marked invalid.
    public boolean isInvalid() {
        return invalid != null && invalid.peek();
    }

    /// Current authoritative selection.
    public CheckState state() {
        return source.peek();
    }

    /// Visible option text.
    public String label() {
        return label;
    }

    /// Publishes the control type.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.CHECKBOX;
    }

    /// Exposes the authoritative selection.
    @Override public int semanticFlags(@Nullable PartId part) {
        return switch (state()) {
            case UNCHECKED -> 0;
            case CHECKED -> SemanticFlag.CHECKED.mask();
            case INDETERMINATE -> SemanticFlag.MIXED.mask();
        };
    }

    /// Tracks the model for this mount without relayout.
    @Override protected void onMount() {
        super.onMount();
        watchPseudoState(PseudoState.CHECKED, () -> source.get() == CheckState.CHECKED);
        if (invalid != null) watchPaint(invalid::get);
    }
    @Override public boolean hasDynamicHitGeometry() { return false; }

    /// Proposes one state transition.
    @Override void activate(@Nullable PartId part) {
        CheckState next = state() == CheckState.CHECKED ? CheckState.UNCHECKED : CheckState.CHECKED;
        if (local != null) local.set(next);
        change.accept(next);
    }

    /// Tri-state choice with a two-unit stroke and rounded tick.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<CheckboxWidget> {
        /// Measured label for the current font chain.
        private @Nullable TextLayoutResult caption;

        /// Allows a four-unit focus halo around the indicator.
        @Override public LayoutMetrics measure(CheckboxWidget c, LayoutContext cx, BoxConstraints limits) {
            caption = SkinDrawing.label(c, c.label, ControlSize.M, 400);
            return SkinDrawing.measureBox(c, limits, c.label.isEmpty() ? 24 : 28 + SkinDrawing.advance(c, caption, c.label),
                    Math.max(24, c.theme().height(ControlSize.M)));
        }

        /// Displays the selection state separately from the caption.
        @Override public void paint(CheckboxWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
            var mark = SkinDrawing.slot(c, box, 4, 16, 16);
            var shape = c.partShape(BOX, SkinDrawing.rounded(mark, 4));
            boolean empty = c.state() == CheckState.UNCHECKED;
            canvas.fillRoundedRect(shape, c.partBrush(BOX, !empty ? DefaultSkinDrawing.accent(c)
                    : hover ? p.surfaceHover() : p.surface()));
            c.paintPartBorder(BOX, canvas, shape, empty ? 2 : 0,
                    disabled ? p.textDisabled() : hover ? p.textPrimary() : p.borderStrong());
            if (!empty) {
                VectorIcons.paint(canvas, c.state() == CheckState.CHECKED ? StandardIcon.CHECK : StandardIcon.MINUS,
                        mark.inset(1, 1), c.partInk(CHECKMARK, disabled ? p.surface() : p.onAccent()), 2.2f);
            }
            var labelInk = c.partInk(LABEL, disabled ? p.textDisabled() : p.textPrimary());
            canvas.withClip(box, clip -> SkinDrawing.text(c, clip, box, 28, caption, labelInk));
            DefaultSkinDrawing.focus(c, canvas, box, mark, 4, null);
        }
    }
}
