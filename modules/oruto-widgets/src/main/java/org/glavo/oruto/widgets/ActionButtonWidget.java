package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A command with optional leading and trailing icons.
@NotNullByDefault
public final class ActionButtonWidget extends FormControl<ActionButtonWidget> {
    /// Default contextual gamepad prompt for focused action buttons.
    private static final List<GamepadHint> DEFAULT_HINTS =
            List.of(GamepadHint.of(UINavigationAction.CONFIRM, "Activate"));
    /// Accessible command label.
    private String label;
    /// Command invoked by all activation paths.
    private Runnable click = () -> {};
    /// Color intent.
    private ControlVariant variant = ControlVariant.ACCENT;
    /// Background treatment.
    private ControlStyle treatment = ControlStyle.FILL;
    /// Semantic action role.
    private ActionRole role = ActionRole.DEFAULT;
    /// Tracks whether the caller explicitly selected a color variant.
    private boolean explicitVariant;
    /// Tracks whether the caller explicitly selected a background treatment.
    private boolean explicitStyle;
    /// Density-relative scale.
    private ControlSize size = ControlSize.M;
    /// Icon before the label.
    private @Nullable StandardIcon leading;
    /// Icon after the label.
    private @Nullable StandardIcon trailing;

    /// Creates a labeled button.
    public ActionButtonWidget(String label) {
        super(new Skin());
        this.label = Objects.requireNonNull(label);
        semanticName(label);
        focusedValue(FocusedValues.GAMEPAD_HINTS, DEFAULT_HINTS);
    }

    /// Creates an unbound command.
    public static ActionButtonWidget of(String label) {
        return new ActionButtonWidget(label);
    }

    /// Creates a command with a listener.
    public static ActionButtonWidget of(String label, Runnable action) {
        return of(label).onClick(action);
    }

    /// Creates a command reactively bound to a first-class observable {@link UIAction}.
    public static ActionButtonWidget of(UIAction action) {
        Objects.requireNonNull(action, "action");
        var button = new ActionButtonWidget(action.label().peek());
        button.boundAction = action;
        button.leading = action.icon().peek();
        button.role(action.role().peek());
        button.disabled(!action.enabled().peek());
        button.onClick(action::trigger);
        @Nullable var std = action.standardShortcut().peek();
        if (std != null) {
            button.standardShortcut(std, action::isEnabled, action::trigger, action.label().peek());
        } else {
            var explicit = action.accelerators().peek();
            if (!explicit.isEmpty()) {
                for (var acc : explicit) {
                    button.accelerator(acc, action::isEnabled, action::trigger, action.label().peek());
                }
            } else {
                var acc = action.accelerator().peek();
                if (acc != null) {
                    button.accelerator(acc, action::isEnabled, action::trigger, action.label().peek());
                }
            }
        }
        if (action.isFocusedValueAction()) {
            button.attachMountEffect(scope ->
                    action.bindFocusedValues(scope, button.runtime().focusManager().focusedValuesSignal(),
                            task -> {
                                if (button.runtime().currentPhase() == org.glavo.oruto.core.CommitPhase.IDLE) task.run();
                                else button.runtime().scheduleAfterCommit(task);
                            }));
        }
        return button;
    }

    /// Optional bound observable command synchronized while mounted.
    private @Nullable UIAction boundAction;

    /// Visible command text.
    public String label() {
        return label;
    }

    /// Replaces the activation listener.
    public ActionButtonWidget onClick(Runnable listener) {
        checkMutation();
        click = Objects.requireNonNull(listener);
        return this;
    }

    /// Attaches a single-source {@link KeyboardAccelerator} that invokes this button when enabled.
    public ActionButtonWidget accelerator(KeyboardAccelerator value) {
        super.accelerator(Objects.requireNonNull(value, "accelerator"), () -> !isEffectivelyDisabled(), () -> click.run());
        return this;
    }

    /// Invokes this button's click action when activated by an access-key mnemonic.
    @Override public void invokeAccessKey() {
        if (!isEffectivelyDisabled()) click.run();
    }

    /// Color intent for this command.
    public ControlVariant variant() {
        return variant;
    }

    /// Changes the color intent.
    public ActionButtonWidget variant(ControlVariant value) {
        checkMutation();
        variant = Objects.requireNonNull(value);
        explicitVariant = true;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Background treatment for this command.
    public ControlStyle controlStyle() {
        return treatment;
    }

    /// Changes the background treatment.
    public ActionButtonWidget controlStyle(ControlStyle value) {
        checkMutation();
        treatment = Objects.requireNonNull(value);
        explicitStyle = true;
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Semantic action role for this command.
    public ActionRole role() {
        return role;
    }

    /// Assigns a semantic action role and applies role-derived styling unless explicitly overridden.
    public ActionButtonWidget role(ActionRole value) {
        checkMutation();
        role = Objects.requireNonNull(value, "role");
        if (!explicitVariant) {
            variant = switch (role) {
                case PRIMARY -> ControlVariant.ACCENT;
                case CANCEL, DEFAULT, SECONDARY, APPLY, HELP -> ControlVariant.SECONDARY;
                case DESTRUCTIVE -> ControlVariant.NEGATIVE;
            };
        }
        if (!explicitStyle) {
            treatment = switch (role) {
                case CANCEL -> ControlStyle.OUTLINE;
                case HELP -> ControlStyle.QUIET;
                case PRIMARY, DESTRUCTIVE, DEFAULT, SECONDARY, APPLY -> ControlStyle.FILL;
            };
        }
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Density scale for this command.
    public ControlSize size() {
        return size;
    }

    /// Changes the density scale.
    public ActionButtonWidget size(ControlSize value) {
        checkMutation();
        size = Objects.requireNonNull(value);
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Leading icon for this command.
    public @Nullable StandardIcon leadingIcon() {
        return leading;
    }

    /// Changes the leading icon.
    public ActionButtonWidget leadingIcon(@Nullable StandardIcon value) {
        checkMutation();
        leading = value;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Trailing icon for this command.
    public @Nullable StandardIcon trailingIcon() {
        return trailing;
    }

    /// Changes the trailing icon.
    public ActionButtonWidget trailingIcon(@Nullable StandardIcon value) {
        checkMutation();
        trailing = value;
        markDirty(DirtyDomain.LAYOUT);
        markDirty(DirtyDomain.PAINT);
        return this;
    }

    /// Publishes an invokable command.
    @Override public SemanticRole semanticRole() {
        return SemanticRole.BUTTON;
    }

    /// Fires once for each completed press.
    @Override void activate(@Nullable PartId part) {
        click.run();
    }

    /// Rounded command surface with centered inline content.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ActionButtonWidget> {
        /// Measured label.
        private @Nullable TextLayoutResult text;
        /// Label and icon span.
        private float span;

        /// Reserves symmetric padding around icons and text.
        @Override public LayoutMetrics measure(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits) {
            var theme = c.theme();
            text = c.labelLayout(c.label, c.size);
            float iconSize = iconSize(c.size);
            float iconGap = Math.round(iconSize * 0.375f);
            int count = (c.leading == null ? 0 : 1) + (c.trailing == null ? 0 : 1);
            span = c.advance(text) + count * iconSize + Math.max(0, count - (c.label.isEmpty() ? 1 : 0)) * iconGap;
            float height = theme.height(c.size);
            return c.preferred(limits, c.label.isEmpty() && count == 1 ? height
                    : Math.max(height, span + 2 * theme.padding(c.size)), height);
        }

        /// Scales vector icon edge slightly with control size.
        private static float iconSize(ControlSize size) {
            return switch (size) {
                case S -> 14f;
                case M -> 15f;
                case L -> 17f;
                case XL -> 18f;
            };
        }

        /// Resolves semantic colors without changing the behavior.
        @Override public void paint(ActionButtonWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = c.theme();
            var p = theme.palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean pressed = !disabled && c.state(PseudoState.PRESSED);
            boolean hover = !disabled && c.state(PseudoState.HOVERED);
            boolean fill = c.treatment == ControlStyle.FILL;
            var tone = switch (c.variant) {
                case ACCENT -> pressed ? p.accentActive() : hover ? p.accentHover() : p.accent();
                case NEGATIVE -> pressed || hover ? p.negativeHover() : p.negative();
                case PRIMARY -> p.textPrimary();
                case SECONDARY -> p.textSecondary();
            };
            var ink = disabled ? p.textDisabled() : !fill ? tone : switch (c.variant) {
                case ACCENT -> p.onAccent();
                case NEGATIVE -> p.onNegative();
                default -> p.surface();
            };
            float radius = theme.metrics().radiusMd();
            var r = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
            if (fill || hover || pressed) {
                var bg = disabled ? p.surfaceSubtle()
                        : fill ? tone : pressed ? p.surfaceActive() : p.surfaceHover();
                canvas.fillRoundedRect(r, Brush.solid(bg));
                if (fill && !disabled && (c.variant == ControlVariant.PRIMARY || c.variant == ControlVariant.SECONDARY)
                        && (hover || pressed)) {
                    var tint = p.surface();
                    canvas.fillRoundedRect(r, Brush.solid(org.glavo.oruto.base.color.Color.of(
                            tint.space(), tint.c0(), tint.c1(), tint.c2(), pressed ? 0.22f : 0.12f)));
                } else if (fill && !disabled && c.variant == ControlVariant.NEGATIVE && pressed) {
                    canvas.fillRoundedRect(r, Brush.solid(org.glavo.oruto.base.color.Color.srgb(0, 0, 0, 0.16f)));
                }
            }
            if (c.treatment == ControlStyle.OUTLINE
                    || (fill && disabled && theme.appearance() == ThemeAppearance.HIGH_CONTRAST)) {
                var inset = box.inset(0.5f, 0.5f);
                var outline = RoundedRect.of(inset, org.glavo.oruto.base.geometry.CornerRadii.all(Math.max(0, radius - 0.5f)));
                canvas.strokeRoundedRect(outline, 1f, Brush.solid(disabled ? p.textDisabled()
                        : c.variant == ControlVariant.SECONDARY ? p.borderStrong() : ink));
            }
            float iconSize = iconSize(c.size);
            float iconGap = Math.round(iconSize * 0.375f);
            float stroke = c.size == ControlSize.S ? 1.4f : 1.55f;
            canvas.withClip(r, clip -> {
                float start = (c.length(box) - span) / 2;
                if (c.leading != null) VectorIcons.paint(clip, c.expansion != null && c.expansion.getAsBoolean() ? StandardIcon.CHEVRON_DOWN : c.leading, c.slot(box, start, iconSize, iconSize), ink, stroke);
                c.text(clip, box, start + (c.leading == null ? 0 : iconSize + iconGap), text, ink);
                if (c.trailing != null) VectorIcons.paint(clip, c.trailing, c.slot(box, start + span - iconSize, iconSize, iconSize), ink, stroke);
            });
            c.ring(canvas, box, radius, null);
        }
    }

    /// Optional disclosure state for the leading chevron and accessibility tree.
    private java.util.function.@Nullable BooleanSupplier expansion;

    @Override protected void onMount() {
        super.onMount();
        if (localized != null) watchLayout(() -> label = Objects.requireNonNull(localized).get());
        if (expansion != null) watchPaint(expansion::getAsBoolean);
        if (boundAction != null) {
            var action = boundAction;
            watchLayout(() -> {
                label = action.label().get();
                leading = action.icon().get();
                var nextRole = action.role().get();
                if (nextRole != role) {
                    role = nextRole;
                    if (!explicitVariant) {
                        variant = switch (role) {
                            case PRIMARY -> ControlVariant.ACCENT;
                            case CANCEL, DEFAULT, SECONDARY, APPLY, HELP -> ControlVariant.SECONDARY;
                            case DESTRUCTIVE -> ControlVariant.NEGATIVE;
                        };
                    }
                    if (!explicitStyle) {
                        treatment = switch (role) {
                            case CANCEL -> ControlStyle.OUTLINE;
                            case HELP -> ControlStyle.QUIET;
                            case PRIMARY, DESTRUCTIVE, DEFAULT, SECONDARY, APPLY -> ControlStyle.FILL;
                        };
                    }
                }
            });
            watchPaint(() -> {
                boolean enabled = action.enabled().get();
                if (isDisabled() == enabled) {
                    runtime().scheduleAfterCommit(() -> {
                        if (isMounted() && isDisabled() == enabled) disabled(!enabled);
                    });
                }
            });
        }
    }

    ActionButtonWidget expansion(java.util.function.BooleanSupplier state) {
        expansion = state;
        return leadingIcon(StandardIcon.CHEVRON_RIGHT);
    }

    @Override public int semanticFlags(@Nullable PartId part) {
        return super.semanticFlags(part) | (expansion != null && expansion.getAsBoolean() ? SemanticFlag.EXPANDED.mask() : 0);
    }


    /// Optional label source for language changes without replacing a focused button.
    private java.util.function.@Nullable Supplier<String> localized;

    /// Binds the visible label and accessible name before mounting.
    public ActionButtonWidget bindLabel(java.util.function.Supplier<String> source) {
        if (isMounted()) throw new IllegalStateException("Bind the label before mounting");
        localized = Objects.requireNonNull(source);
        return this;
    }

    @Override public @Nullable String semanticName() {
        return localized == null && boundAction == null ? super.semanticName() : label;
    }

    @Override public boolean hasDynamicHitGeometry() { return false; }

}
