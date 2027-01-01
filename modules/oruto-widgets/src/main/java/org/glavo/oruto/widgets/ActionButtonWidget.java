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

    /// Pill command with compact rounded corners for quiet actions.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<ActionButtonWidget> {
        /// Retained text for the current label and density.
        private @Nullable TextLayoutResult caption;

        /// Reserves equal end padding including space for both icons.
        @Override public LayoutMetrics measure(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits) {
            caption = SkinDrawing.label(c, c.label, c.size, 600);
            float height = c.theme().height(c.size);
            float width = SkinDrawing.span(SkinDrawing.advance(c, caption, c.label),
                    c.leading, c.trailing, c.theme().fontSize(c.size) + 2, DefaultSkinDrawing.ICON_GAP);
            return SkinDrawing.measureBox(c, limits, Math.max(height, width + 2 * c.theme().padding(c.size)), height);
        }

        /// Keeps a disclosure arrow synchronized with the expanded state.
        @Override public void paint(ActionButtonWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            float radius = c.treatment == ControlStyle.QUIET ? 8 : SkinDrawing.thickness(c, box) / 2;
            var ink = DefaultSkinDrawing.command(c, canvas, box, radius, c.variant, c.treatment, false);
            @Nullable var leading = (c.semanticFlags(null) & SemanticFlag.EXPANDED.mask()) != 0
                    ? StandardIcon.CHEVRON_DOWN : c.leading;
            SkinDrawing.content(c, canvas, box, caption, leading, c.trailing,
                    c.theme().fontSize(c.size) + 2, DefaultSkinDrawing.ICON_GAP, DefaultSkinDrawing.ICON_STROKE, ink);
            DefaultSkinDrawing.focus(c, canvas, box, box, radius, null);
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
