package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 `56dp` full-pill Search Bar usable as a non-editable trigger opening {@link M3SearchView}
/// or as an inline editable search input with Escape-to-clear semantics.
@NotNullByDefault
public final class M3SearchBarWidget extends ContainerWidget implements UnderlayPainter, OverlayPainter, HoverBoundary {
    /// Whether this bar is inline-editable or a clickable trigger bar.
    private final boolean editable;
    /// Optional click handler fired when activating a trigger bar.
    private final @Nullable Runnable onActivate;
    /// Controlled query signal (used when editable).
    private final ReadableSignal<String> query;
    /// Query update handler.
    private final Consumer<String> onQueryChange;
    /// Placeholder text.
    private String placeholder;
    /// Optional custom leading widget (defaults to `StandardIcon.SEARCH`).
    private @Nullable Widget leadingWidget;
    /// Optional trailing widget (e.g. avatar or action icons).
    private @Nullable Widget trailingWidget;
    /// Optional submit callback fired on Enter when editable.
    private @Nullable Runnable onSubmit;
    /// Whether to draw Level 3 elevation shadow.
    private boolean elevated;
    /// Optional inline editor when editable.
    private @Nullable TextInput input;
    /// Hover/press ripple state for trigger mode.
    private final M3Ripple ripple = new M3Ripple();
    /// State-layer alpha spring.
    private final SpringDriver stateAlpha = Material3MotionScheme.springDriver();
    /// Hover state.
    private final BooleanSignal hovered = Signal.ofBoolean(false);
    /// Press state.
    private final BooleanSignal pressed = Signal.ofBoolean(false);

    /// Constructs a trigger or inline-editable search bar.
    private M3SearchBarWidget(boolean editable, String placeholder, @Nullable Runnable onActivate,
                              ReadableSignal<String> query, Consumer<String> onQueryChange) {
        this.editable = editable;
        this.placeholder = Objects.requireNonNull(placeholder, "placeholder");
        this.onActivate = onActivate;
        this.query = Objects.requireNonNull(query, "query");
        this.onQueryChange = Objects.requireNonNull(onQueryChange, "onQueryChange");
        semanticName(placeholder);
        if (!editable) {
            focusable(true);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (M3Typography.isEffectivelyDisabled(this)) return;
                var e = cx.event();
                switch (e.action()) {
                    case ENTER -> { hovered.set(true); markDirty(DirtyDomain.PAINT); }
                    case LEAVE -> { hovered.set(false); pressed.set(false); ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                    case DOWN -> {
                        if (e.button() <= 1) {
                            pressed.set(true);
                            ripple.trigger(this, cx.localX(), cx.localY());
                            markDirty(DirtyDomain.PAINT);
                            cx.stopPropagation();
                        }
                    }
                    case UP -> {
                        if (pressed.peek() && e.button() <= 1) {
                            pressed.set(false);
                            ripple.release();
                            markDirty(DirtyDomain.PAINT);
                            if (this.onActivate != null) this.onActivate.run();
                            cx.stopPropagation();
                        }
                    }
                    case CANCEL -> { pressed.set(false); ripple.cancel(); markDirty(DirtyDomain.PAINT); }
                    default -> {}
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (M3Typography.isEffectivelyDisabled(this)) return;
                var e = cx.event();
                if (e.action() == KeyAction.DOWN
                        && (e.physicalKey() == PhysicalKey.ENTER || e.physicalKey() == PhysicalKey.SPACE)) {
                    cx.preventDefault();
                    if (this.onActivate != null) this.onActivate.run();
                }
            });
        }
        rebuild();
    }

    /// Creates a non-editable trigger search bar opening an {@link M3SearchView}.
    public static M3SearchBarWidget trigger(String placeholder, Runnable onActivate) {
        return new M3SearchBarWidget(false, placeholder, Objects.requireNonNull(onActivate, "onActivate"),
                Signal.of(""), _ -> {});
    }

    /// Creates an inline editable pill search bar bound to {@code query}.
    public static M3SearchBarWidget controlled(ReadableSignal<String> query, Consumer<String> onQueryChange) {
        return new M3SearchBarWidget(true, "Search", null, query, onQueryChange);
    }

    /// Updates the placeholder text.
    public M3SearchBarWidget placeholder(String value) {
        checkMutation();
        placeholder = Objects.requireNonNull(value, "value");
        semanticName(value);
        rebuild();
        return this;
    }

    /// Replaces the leading icon slot (defaults to {@link StandardIcon#SEARCH}).
    public M3SearchBarWidget leadingIcon(@Nullable Widget value) {
        checkMutation();
        leadingWidget = value;
        rebuild();
        return this;
    }

    /// Sets the optional trailing adornment widget.
    public M3SearchBarWidget trailing(@Nullable Widget value) {
        checkMutation();
        trailingWidget = value;
        rebuild();
        return this;
    }

    /// Enables Level 3 elevation shadow (`false` = Level 0 flat tonal pill).
    public M3SearchBarWidget elevated(boolean value) {
        checkMutation();
        elevated = value;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Registers an optional submit handler invoked on Enter in inline-editable mode.
    public M3SearchBarWidget onSubmit(@Nullable Runnable handler) {
        checkMutation();
        onSubmit = handler;
        if (input != null) input.onSubmit(handler == null ? () -> {} : handler);
        return this;
    }

    /// Returns the inner {@link TextInput} when editable, or {@code null} in trigger mode.
    public @Nullable TextInput input() {
        return input;
    }

    /// Rebuilds the horizontal pill row content.
    private void rebuild() {
        Widget lead = leadingWidget != null ? leadingWidget : new SearchGlyph();
        var items = new java.util.ArrayList<Widget>(4);
        items.add(lead);
        if (editable) {
            var editor = TextInput.controlled(query, onQueryChange)
                    .chromeless(true)
                    .placeholder(placeholder);
            editor.semanticName(placeholder);
            editor.onSubmit(onSubmit == null ? () -> {} : onSubmit);
            editor.onKey(EventPhase.CAPTURING, cx -> {
                if (cx.event().action() == KeyAction.DOWN
                        && cx.event().physicalKey() == PhysicalKey.ESCAPE
                        && !editor.hasPreedit()
                        && !query.peek().isEmpty()) {
                    cx.preventDefault();
                    cx.stopPropagation();
                    onQueryChange.accept("");
                }
            });
            editor.style(s -> s
                    .bind(StyleKey.FONT_SIZE, () -> Material3Tokens.from(environment()).typography().bodyLarge().fontSize())
                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurface()));
            input = editor;
            items.add(FlexLayoutData.grow(1f).applyTo(editor));
            var clearBtn = IconButtonWidget.of(StandardIcon.CLOSE, "Clear search", () -> onQueryChange.accept(""))
                    .controlStyle(ControlStyle.QUIET)
                    .size(ControlSize.S);
            clearBtn.focusable(false);
            items.add(org.glavo.oruto.core.component.ShowWidget.when(
                    () -> !query.get().isEmpty(), () -> clearBtn));
        } else {
            input = null;
            var label = TextWidget.of(placeholder).maxLines(1);
            M3Typography.apply(label, t -> t.bodyLarge());
            label.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(environment()).colors().onSurfaceVariant()));
            items.add(FlexLayoutData.grow(1f).applyTo(label));
        }
        if (trailingWidget != null) items.add(trailingWidget);
        var row = FlexWidget.create(FlexDirection.INLINE)
                .gap(16f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(items.toArray(Widget[]::new));
        children(row);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
    }

    @Override
    public SemanticRole semanticRole() {
        return editable ? SemanticRole.TEXT_FIELD : SemanticRole.BUTTON;
    }

    @Override
    public void onHoverWithin(boolean inside) {
        if (!editable) {
            hovered.set(inside && !M3Typography.isEffectivelyDisabled(this));
            markDirty(DirtyDomain.PAINT);
        }
    }

    @Override
    public void paintUnderlay(Canvas canvas, Rect bounds) {
        if (bounds.isEmpty()) return;
        var tokens = Material3Tokens.from(environment());
        var colors = tokens.colors();
        var shape = RoundedRect.of(bounds, CornerRadii.all(bounds.height() * 0.5f));
        if (elevated) {
            Material3Elevation.drawElevation(canvas, shape, colors, Material3Elevation.LEVEL_3, 1f);
        }
        canvas.fillRoundedRect(shape, Brush.solid(colors.surfaceContainerHigh()));
        if (!editable && !M3Typography.isEffectivelyDisabled(this)) {
            boolean focused = (pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            M3FabWidget.paintStateAndRipple(this, canvas, bounds, shape, colors.onSurface(),
                    hovered.peek(), focused, pressed.peek(), stateAlpha, ripple, tokens);
        }
    }

    @Override
    public void paintOverlay(Canvas canvas, Rect bounds) {
        if (!bounds.isEmpty()) {
            M3Typography.outerFocusRing(this, canvas, bounds.outset(5f, 5f), bounds, bounds.height() * 0.5f);
        }
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float px = 16f;
        float h = 56f;
        float maxW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 360f;
        var m = cx.layout(children().getFirst(),
                BoxConstraints.loose(new Size(Math.max(0f, maxW - px * 2f), h)), false);
        var total = limits.constrain(new Size(maxW, h));
        cx.place(children().getFirst(), px, (total.height() - m.height()) * 0.5f);
        return LayoutMetrics.of(total.width(), total.height());
    }

    /// Vector magnifier glyph colored with `onSurface`.
    @NotNullByDefault
    private static final class SearchGlyph extends Widget implements OverlayPainter {
        SearchGlyph() {
            focusable(false);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(24f, 24f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect bounds) {
            if (!bounds.isEmpty()) {
                var ink = Material3Tokens.from(environment()).colors().onSurface();
                VectorIcons.paint(canvas, StandardIcon.SEARCH, bounds.inset(2f, 2f), ink, 1.8f);
            }
        }
    }
}
