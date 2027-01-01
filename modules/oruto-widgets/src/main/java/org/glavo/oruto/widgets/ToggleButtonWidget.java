package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticMergePolicy;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Stateful toggle button supporting text, icons, hybrid content slots, and optional tri-state {@link CheckState}.
@NotNullByDefault
public final class ToggleButtonWidget extends FormControl<ToggleButtonWidget> {
    /// Default contextual gamepad prompt for focused toggle buttons.
    private static final List<GamepadHint> DEFAULT_HINTS =
            List.of(GamepadHint.of(UINavigationAction.CONFIRM, "Toggle"));

    /// Visible label (or accessible fallback when using custom content).
    private final String label;
    /// Authoritative tri-state signal (backed by {@link #local} when uncontrolled).
    private final ReadableSignal<CheckState> source;
    /// Writable local state for uncontrolled toggles.
    private final @Nullable Signal<CheckState> local;
    /// Change callback for boolean toggles.
    private Consumer<Boolean> booleanChange = _ -> {};
    /// Change callback for tri-state toggles.
    private Consumer<CheckState> triStateChange = _ -> {};
    /// Whether this toggle uses explicit tri-state callbacks.
    private final boolean triStateMode;
    /// Color intent.
    private ControlVariant variant = ControlVariant.ACCENT;
    /// Surface treatment while unchecked.
    private ControlStyle treatment = ControlStyle.OUTLINE;
    /// Density-relative size tier.
    private ControlSize size = ControlSize.M;
    /// Optional leading icon.
    private @Nullable StandardIcon leading;
    /// Optional trailing icon.
    private @Nullable StandardIcon trailing;
    /// Optional custom non-interactive content widget.
    private @Nullable Widget customContent;
    /// Wrapper forwarding resolved contrasting foreground ink to {@link #customContent}.
    private @Nullable BoxWidget contentWrapper;
    /// Cached ink bound on {@link #contentWrapper}.
    private @Nullable Color contentInk;
    /// Whether automatic merge/clear semantics were applied for custom content.
    private boolean autoContentSemantics;

    /// Optional skin contract exposing contrasting foreground ink and clip radius for hybrid content slots.
    @NotNullByDefault
    public interface ContentSkin {
        /// Returns the foreground ink custom content inside {@code button} should inherit.
        Color contentInk(ToggleButtonWidget button);

        /// Returns the corner radius clipping custom content inside {@code box}.
        default float contentCornerRadius(ToggleButtonWidget button, Rect box) {
            return button.controlStyle() == ControlStyle.QUIET
                    ? 8f : Math.min(box.width(), box.height()) * 0.5f;
        }
    }

    /// Creates a toggle button backed by either local or external state.
    private ToggleButtonWidget(
            String label,
            ReadableSignal<CheckState> source,
            @Nullable Signal<CheckState> local,
            boolean triStateMode,
            Consumer<Boolean> booleanChange,
            Consumer<CheckState> triStateChange
    ) {
        super(new Skin());
        this.label = Objects.requireNonNull(label, "label");
        this.source = Objects.requireNonNull(source, "source");
        this.local = local;
        this.triStateMode = triStateMode;
        this.booleanChange = Objects.requireNonNull(booleanChange, "booleanChange");
        this.triStateChange = Objects.requireNonNull(triStateChange, "triStateChange");
        semanticName(label);
        focusedValue(FocusedValues.GAMEPAD_HINTS, DEFAULT_HINTS);
    }

    /// Creates an uncontrolled toggle button starting unchecked.
    public static ToggleButtonWidget of(String label) {
        return of(label, false, _ -> {});
    }

    /// Creates an uncontrolled boolean toggle button with initial state and change listener.
    public static ToggleButtonWidget of(String label, boolean initial, Consumer<Boolean> onChange) {
        Signal<CheckState> local = Signal.of(initial ? CheckState.CHECKED : CheckState.UNCHECKED);
        return new ToggleButtonWidget(label, local, local, false, Objects.requireNonNull(onChange, "onChange"), _ -> {});
    }

    /// Creates a controlled boolean toggle button backed by a primitive {@link ReadableBooleanSignal}.
    public static ToggleButtonWidget controlled(String label, ReadableBooleanSignal checked, Consumer<Boolean> onChange) {
        Objects.requireNonNull(checked, "checked");
        ReadableSignal<CheckState> adapted = new ReadableSignal<>() {
            @Override public CheckState get() { return checked.get() ? CheckState.CHECKED : CheckState.UNCHECKED; }
            @Override public CheckState peek() { return checked.peek() ? CheckState.CHECKED : CheckState.UNCHECKED; }
        };
        return new ToggleButtonWidget(label, adapted, null, false, Objects.requireNonNull(onChange, "onChange"), _ -> {});
    }

    /// Creates an uncontrolled tri-state toggle button.
    public static ToggleButtonWidget triState(String label, CheckState initial, Consumer<CheckState> onChange) {
        Signal<CheckState> local = Signal.of(Objects.requireNonNull(initial, "initial"));
        return new ToggleButtonWidget(label, local, local, true, _ -> {}, Objects.requireNonNull(onChange, "onChange"));
    }

    /// Creates a controlled tri-state toggle button.
    public static ToggleButtonWidget triStateControlled(
            String label, ReadableSignal<CheckState> state, Consumer<CheckState> onChange) {
        return new ToggleButtonWidget(label, Objects.requireNonNull(state, "state"), null, true,
                _ -> {}, Objects.requireNonNull(onChange, "onChange"));
    }

    /// Creates an uncontrolled hybrid toggle button hosting custom non-interactive content.
    public static ToggleButtonWidget ofContent(Widget content, boolean initial, Consumer<Boolean> onChange) {
        return ofContent("", content, initial, onChange);
    }

    /// Creates an uncontrolled hybrid toggle button with an explicit accessible name.
    public static ToggleButtonWidget ofContent(
            String accessibleName, Widget content, boolean initial, Consumer<Boolean> onChange) {
        return of(accessibleName, initial, onChange).content(Objects.requireNonNull(content, "content"));
    }

    /// Creates a controlled hybrid toggle button with an explicit accessible name.
    public static ToggleButtonWidget controlledContent(
            String accessibleName, Widget content, ReadableBooleanSignal checked, Consumer<Boolean> onChange) {
        return controlled(accessibleName, checked, onChange).content(Objects.requireNonNull(content, "content"));
    }

    /// Returns the visible label.
    public String label() {
        return label;
    }

    /// Returns the current {@link CheckState}.
    public CheckState checkState() {
        return source.peek();
    }

    /// Returns whether this toggle is currently checked (`CheckState.CHECKED`).
    public boolean isChecked() {
        return source.peek() == CheckState.CHECKED;
    }

    /// Returns whether this toggle was configured in tri-state mode.
    public boolean isTriState() {
        return triStateMode;
    }

    /// Replaces the boolean change listener.
    public ToggleButtonWidget onChange(Consumer<Boolean> listener) {
        checkMutation();
        booleanChange = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Replaces the tri-state change listener.
    public ToggleButtonWidget onStateChange(Consumer<CheckState> listener) {
        checkMutation();
        triStateChange = Objects.requireNonNull(listener, "listener");
        return this;
    }

    /// Returns the color intent.
    public ControlVariant variant() {
        return variant;
    }

    /// Updates the color intent.
    public ToggleButtonWidget variant(ControlVariant value) {
        checkMutation();
        variant = Objects.requireNonNull(value, "value");
        syncContentInk();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the surface treatment.
    public ControlStyle controlStyle() {
        return treatment;
    }

    /// Updates the surface treatment.
    public ToggleButtonWidget controlStyle(ControlStyle value) {
        checkMutation();
        treatment = Objects.requireNonNull(value, "value");
        syncContentInk();
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the density-relative size tier.
    public ControlSize size() {
        return size;
    }

    /// Updates the density-relative size tier.
    public ToggleButtonWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the optional leading icon.
    public @Nullable StandardIcon leadingIcon() {
        return leading;
    }

    /// Sets or clears the leading icon.
    public ToggleButtonWidget leadingIcon(@Nullable StandardIcon value) {
        checkMutation();
        leading = value;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the optional trailing icon.
    public @Nullable StandardIcon trailingIcon() {
        return trailing;
    }

    /// Sets or clears the trailing icon.
    public ToggleButtonWidget trailingIcon(@Nullable StandardIcon value) {
        checkMutation();
        trailing = value;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Returns the optional custom content widget.
    public @Nullable Widget content() {
        return customContent;
    }

    /// Attaches, replaces, or clears custom non-interactive visual content inside this toggle button.
    public ToggleButtonWidget content(@Nullable Widget widget) {
        checkMutation();
        if (customContent == widget) return this;
        customContent = widget;
        if (widget == null) {
            contentWrapper = null;
            contentInk = null;
            setControlChildren();
            if (autoContentSemantics) {
                semanticMergePolicy(SemanticMergePolicy.NONE);
                autoContentSemantics = false;
            }
        } else {
            contentInk = resolveContentInk();
            var wrapper = BoxWidget.create().child(widget);
            wrapper.hitTestPolicy(HitTestPolicy.PASSTHROUGH);
            wrapper.style(s -> s.bind(StyleKey.FOREGROUND, this::effectiveContentInk));
            contentWrapper = wrapper;
            setControlChildren(wrapper);
            semanticMergePolicy(label.isEmpty()
                    ? SemanticMergePolicy.MERGE_DESCENDANTS : SemanticMergePolicy.CLEAR_AND_SET);
            autoContentSemantics = true;
        }
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        markDirty(DirtyDomain.SEMANTICS);
        return this;
    }

    /// Resolves contrasting foreground ink from the active skin or Spectrum 2 defaults.
    Color resolveContentInk() {
        if (skin() instanceof ContentSkin cs) {
            return cs.contentInk(this);
        }
        return defaultContentInk(this);
    }

    /// Computes default Spectrum 2 contrasting foreground ink.
    static Color defaultContentInk(ToggleButtonWidget c) {
        var p = c.theme().palette();
        if (c.isEffectivelyDisabled()) return p.textDisabled();
        boolean engaged = c.checkState() != CheckState.UNCHECKED;
        boolean filled = engaged || c.treatment == ControlStyle.FILL;
        if (!filled) {
            return switch (c.variant) {
                case ACCENT -> c.hasPseudoState(PseudoState.PRESSED) ? p.accentActive()
                        : c.hasPseudoState(PseudoState.HOVERED) ? p.accentHover() : p.accent();
                case NEGATIVE -> p.negative();
                case PRIMARY -> p.textPrimary();
                case SECONDARY -> p.textSecondary();
            };
        }
        return switch (c.variant) {
            case ACCENT -> p.onAccent();
            case NEGATIVE -> p.onNegative();
            default -> engaged ? p.onAccent() : p.surface();
        };
    }

    /// Reads and tracks foreground ink for custom content.
    private Color effectiveContentInk() {
        if (isMounted()) {
            Theme.from(environment());
            contentInk = resolveContentInk();
            return contentInk;
        }
        return contentInk != null ? contentInk : resolveContentInk();
    }

    /// Invalidates wrapper style when appearance state changes outside commit phases.
    private void syncContentInk() {
        if (contentWrapper == null) return;
        Color next = resolveContentInk();
        if (!next.equals(contentInk)) {
            contentInk = next;
            if (isMounted()) {
                var phase = runtime().currentPhase();
                if (phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                        || phase == CommitPhase.POST_COMMIT_EFFECTS) {
                    contentWrapper.markDirty(DirtyDomain.STYLE);
                }
            }
        }
    }

    @Override
    public boolean clipsContentChildren() {
        return customContent != null;
    }

    @Override
    public @Nullable ClipShape contentClipShape(Rect bounds, float scale) {
        if (customContent == null) return null;
        float radius = skin() instanceof ContentSkin cs
                ? cs.contentCornerRadius(this, bounds)
                : treatment == ControlStyle.QUIET ? 8f : Math.min(bounds.width(), bounds.height()) * 0.5f;
        float capped = Math.max(0f, Math.min(radius, Math.min(bounds.width(), bounds.height()) * 0.5f));
        return new RoundedRectClip(RoundedRect.of(bounds, CornerRadii.all(capped)));
    }

    @Override
    protected void onPseudoStateChanged(PseudoState state, boolean active) {
        super.onPseudoStateChanged(state, active);
        if (contentWrapper != null) {
            syncContentInk();
        }
    }

    @Override
    protected void onMount() {
        super.onMount();
        if (contentWrapper != null) {
            contentInk = resolveContentInk();
        }
        watchPseudoState(PseudoState.CHECKED, () -> source.get() == CheckState.CHECKED);
        watchPaint(() -> {
            source.get();
            syncContentInk();
        });
    }

    @Override
    public SemanticRole semanticRole() {
        return SemanticRole.BUTTON;
    }

    @Override
    public int semanticFlags(@Nullable PartId part) {
        return switch (checkState()) {
            case UNCHECKED -> 0;
            case CHECKED -> SemanticFlag.CHECKED.mask();
            case INDETERMINATE -> SemanticFlag.MIXED.mask();
        };
    }

    @Override
    void activate(@Nullable PartId part) {
        CheckState next = checkState() == CheckState.CHECKED ? CheckState.UNCHECKED : CheckState.CHECKED;
        if (local != null) local.set(next);
        booleanChange.accept(next == CheckState.CHECKED);
        triStateChange.accept(next);
    }

    @Override
    public void invokeAccessKey() {
        if (!isEffectivelyDisabled()) activate(null);
    }

    @Override
    public boolean hasDynamicHitGeometry() {
        return false;
    }

    /// Default Spectrum 2 toggle button skin switching from neutral outline/quiet/fill to accent fill when checked.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ToggleButtonWidget>, ContentSkin {
        /// Cached shaped label for the active size and font chain.
        private @Nullable TextLayoutResult caption;

        @Override
        public Color contentInk(ToggleButtonWidget button) {
            return defaultContentInk(button);
        }

        @Override
        public LayoutMetrics measure(ToggleButtonWidget c, LayoutContext cx, BoxConstraints limits) {
            float height = c.theme().height(c.size);
            float pad = c.theme().padding(c.size);
            if (c.contentSlot() != null) {
                caption = null;
                return SkinDrawing.measureContentSlot(c, cx, limits, pad, 0f, height, height);
            }
            caption = SkinDrawing.label(c, c.label, c.size, 600);
            float edge = c.theme().fontSize(c.size) + 2f;
            float width = SkinDrawing.span(SkinDrawing.advance(c, caption, c.label),
                    c.leading, c.trailing, edge, DefaultSkinDrawing.ICON_GAP);
            return SkinDrawing.measureBox(c, limits, Math.max(height, width + 2f * pad), height);
        }

        @Override
        public void paint(ToggleButtonWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            float radius = c.treatment == ControlStyle.QUIET ? 8f : SkinDrawing.thickness(c, box) * 0.5f;
            boolean engaged = c.checkState() != CheckState.UNCHECKED;
            ControlStyle effectiveStyle = engaged ? ControlStyle.FILL : c.treatment;
            var ink = DefaultSkinDrawing.command(c, canvas, box, radius, c.variant, effectiveStyle, engaged);
            if (c.contentSlot() == null) {
                @Nullable StandardIcon leading = c.checkState() == CheckState.INDETERMINATE && c.leading == null
                        ? StandardIcon.MINUS : c.leading;
                SkinDrawing.content(c, canvas, box, caption, leading, c.trailing,
                        c.theme().fontSize(c.size) + 2f, DefaultSkinDrawing.ICON_GAP, DefaultSkinDrawing.ICON_STROKE, ink);
            }
            DefaultSkinDrawing.focus(c, canvas, box, box, radius, null);
        }
    }
}
