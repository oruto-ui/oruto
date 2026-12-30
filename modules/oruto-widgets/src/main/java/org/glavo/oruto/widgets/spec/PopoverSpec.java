package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.scene.OpticalGlassSpec;
import org.glavo.oruto.widgets.Popover;
import org.glavo.oruto.widgets.PopoverController;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Popover}.
@NotNullByDefault
public final class PopoverSpec extends AbstractWidgetSpec<PopoverSpec> {
    /// Optional formal controller.
    private final @Nullable PopoverController controller;
    /// Authoritative open state signal.
    private final ReadableBooleanSignal open;
    /// Open state change callback.
    private final Consumer<Boolean> onOpenChange;
    /// Anchor widget spec.
    private final WidgetSpec anchor;
    /// Lazy floating card builder.
    private final Supplier<? extends WidgetSpec> content;
    /// Optional placement.
    private final @Nullable PopoverPlacement placement;
    /// Optional gap offset.
    private final @Nullable Float offset;
    /// Optional inline/block padding.
    private final @Nullable Float paddingInline, paddingBlock;
    /// Optional max dimensions.
    private final @Nullable Float maxWidth, maxHeight;
    /// Optional dismissal/focus flags.
    private final @Nullable Boolean dismissOnOutsidePress, dismissOnEscape, autoFocus;
    /// Optional optical glass backdrop.
    private final @Nullable OpticalGlassSpec opticalGlass;

    /// Full immutable constructor.
    private PopoverSpec(
            WidgetModifiers modifiers,
            @Nullable PopoverController controller,
            ReadableBooleanSignal open,
            Consumer<Boolean> onOpenChange,
            WidgetSpec anchor,
            Supplier<? extends WidgetSpec> content,
            @Nullable PopoverPlacement placement,
            @Nullable Float offset,
            @Nullable Float paddingInline,
            @Nullable Float paddingBlock,
            @Nullable Float maxWidth,
            @Nullable Float maxHeight,
            @Nullable Boolean dismissOnOutsidePress,
            @Nullable Boolean dismissOnEscape,
            @Nullable Boolean autoFocus,
            @Nullable OpticalGlassSpec opticalGlass
    ) {
        super(modifiers);
        this.controller = controller;
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.anchor = Objects.requireNonNull(anchor, "anchor");
        this.content = Objects.requireNonNull(content, "content");
        this.placement = placement;
        this.offset = offset;
        this.paddingInline = paddingInline;
        this.paddingBlock = paddingBlock;
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.dismissOnOutsidePress = dismissOnOutsidePress;
        this.dismissOnEscape = dismissOnEscape;
        this.autoFocus = autoFocus;
        this.opticalGlass = opticalGlass;
    }

    /// Creates a popover spec driven by {@code controller}.
    public static PopoverSpec of(PopoverController controller, WidgetSpec anchor,
                                 Supplier<? extends WidgetSpec> content) {
        Objects.requireNonNull(controller, "controller");
        return new PopoverSpec(WidgetModifiers.EMPTY, controller, controller.isOpenSignal(),
                controller::setOpen, anchor, content, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled popover spec driven by external open state.
    public static PopoverSpec controlled(ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                         WidgetSpec anchor, Supplier<? extends WidgetSpec> content) {
        return new PopoverSpec(WidgetModifiers.EMPTY, null, open, onOpenChange,
                anchor, content, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected PopoverSpec withModifiers(WidgetModifiers next) {
        return new PopoverSpec(next, controller, open, onOpenChange, anchor, content, placement, offset,
                paddingInline, paddingBlock, maxWidth, maxHeight, dismissOnOutsidePress,
                dismissOnEscape, autoFocus, opticalGlass);
    }

    /// Returns a copy with updated placement.
    public PopoverSpec placement(PopoverPlacement placement) {
        return new PopoverSpec(modifiers, controller, open, onOpenChange, anchor, content,
                Objects.requireNonNull(placement, "placement"), offset, paddingInline, paddingBlock,
                maxWidth, maxHeight, dismissOnOutsidePress, dismissOnEscape, autoFocus, opticalGlass);
    }

    /// Returns a copy with updated anchor gap offset.
    public PopoverSpec offset(float offset) {
        return new PopoverSpec(modifiers, controller, open, onOpenChange, anchor, content, placement,
                offset, paddingInline, paddingBlock, maxWidth, maxHeight, dismissOnOutsidePress,
                dismissOnEscape, autoFocus, opticalGlass);
    }

    /// Returns a copy with updated card padding.
    public PopoverSpec padding(float inline, float block) {
        return new PopoverSpec(modifiers, controller, open, onOpenChange, anchor, content, placement,
                offset, inline, block, maxWidth, maxHeight, dismissOnOutsidePress,
                dismissOnEscape, autoFocus, opticalGlass);
    }

    /// Returns a copy capping popover width.
    public PopoverSpec maxWidth(float maxWidth) {
        return new PopoverSpec(modifiers, controller, open, onOpenChange, anchor, content, placement,
                offset, paddingInline, paddingBlock, maxWidth, maxHeight, dismissOnOutsidePress,
                dismissOnEscape, autoFocus, opticalGlass);
    }

    /// Returns a copy capping popover height.
    public PopoverSpec maxHeight(float maxHeight) {
        return new PopoverSpec(modifiers, controller, open, onOpenChange, anchor, content, placement,
                offset, paddingInline, paddingBlock, maxWidth, maxHeight, dismissOnOutsidePress,
                dismissOnEscape, autoFocus, opticalGlass);
    }

    /// Returns a copy configuring outside-press dismissal.
    public PopoverSpec dismissOnOutsidePress(boolean enabled) {
        return new PopoverSpec(modifiers, controller, open, onOpenChange, anchor, content, placement,
                offset, paddingInline, paddingBlock, maxWidth, maxHeight, enabled,
                dismissOnEscape, autoFocus, opticalGlass);
    }

    /// Returns a copy configuring Escape dismissal.
    public PopoverSpec dismissOnEscape(boolean enabled) {
        return new PopoverSpec(modifiers, controller, open, onOpenChange, anchor, content, placement,
                offset, paddingInline, paddingBlock, maxWidth, maxHeight, dismissOnOutsidePress,
                enabled, autoFocus, opticalGlass);
    }

    /// Returns a copy configuring initial panel auto-focus.
    public PopoverSpec autoFocus(boolean enabled) {
        return new PopoverSpec(modifiers, controller, open, onOpenChange, anchor, content, placement,
                offset, paddingInline, paddingBlock, maxWidth, maxHeight, dismissOnOutsidePress,
                dismissOnEscape, enabled, opticalGlass);
    }

    /// Returns a copy configuring optional optical glass backdrop.
    public PopoverSpec opticalGlass(@Nullable OpticalGlassSpec glass) {
        return new PopoverSpec(modifiers, controller, open, onOpenChange, anchor, content, placement,
                offset, paddingInline, paddingBlock, maxWidth, maxHeight, dismissOnOutsidePress,
                dismissOnEscape, autoFocus, glass);
    }

    @Override
    protected Widget createWidget() {
        var popover = Popover.controlled(anchor.materialize(), open, onOpenChange,
                () -> content.get().materialize());
        if (placement != null) popover.placement(placement);
        if (offset != null) popover.offset(offset);
        if (paddingInline != null && paddingBlock != null) popover.padding(paddingInline, paddingBlock);
        if (maxWidth != null) popover.maxWidth(maxWidth);
        if (maxHeight != null) popover.maxHeight(maxHeight);
        if (dismissOnOutsidePress != null) popover.dismissOnOutsidePress(dismissOnOutsidePress);
        if (dismissOnEscape != null) popover.dismissOnEscape(dismissOnEscape);
        if (autoFocus != null) popover.autoFocus(autoFocus);
        if (opticalGlass != null) popover.opticalGlass(opticalGlass);
        if (controller != null) {
            var ctrl = controller;
            popover.attachMountEffect(scope -> {
                var mountId = ctrl.attach(popover, popover::close);
                scope.onDispose(() -> ctrl.detach(popover, mountId));
            });
        }
        return popover;
    }
}
