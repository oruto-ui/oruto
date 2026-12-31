package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.PortalWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification projecting {@code child} into a named {@link PortalTarget}.
@NotNullByDefault
public final class Portal extends AbstractWidgetSpec<Portal> {
    /// Destination slot key matched against the enclosing {@link PortalScope} or root registry.
    private final PortalKey targetKey;
    /// Projected content specification owned logically by this portal.
    private final WidgetSpec child;
    /// Optional reactive inline-display toggle.
    private final @Nullable ReadableBooleanSignal inlineSignal;
    /// Static inline-display flag used when {@link #inlineSignal} is {@code null}.
    private final boolean inlineMode;
    /// Sort priority among multiple portals targeting the same slot.
    private final int order;
    /// Behavior when no matching target is currently mounted.
    private final PortalMissingTargetPolicy missingPolicy;
    /// Whether descendant focus restores after returning from hibernation.
    private final boolean restoreFocus;

    /// Full immutable constructor.
    private Portal(WidgetModifiers modifiers, PortalKey targetKey, WidgetSpec child,
                   @Nullable ReadableBooleanSignal inlineSignal, boolean inlineMode,
                   int order, PortalMissingTargetPolicy missingPolicy, boolean restoreFocus) {
        super(modifiers);
        this.targetKey = Objects.requireNonNull(targetKey, "targetKey");
        this.child = Objects.requireNonNull(child, "child");
        this.inlineSignal = inlineSignal;
        this.inlineMode = inlineMode;
        this.order = order;
        this.missingPolicy = Objects.requireNonNull(missingPolicy, "missingPolicy");
        this.restoreFocus = restoreFocus;
    }

    /// Creates a portal projecting {@code child} into the slot identified by {@code target}.
    public static Portal to(PortalKey target, WidgetSpec child) {
        return new Portal(WidgetModifiers.EMPTY, target, child, null, false,
                0, PortalMissingTargetPolicy.HIDE, true);
    }

    /// Returns a copy setting static inline display instead of projecting into {@code target}.
    public Portal inline(boolean inline) {
        return new Portal(modifiers, targetKey, child, null, inline, order, missingPolicy, restoreFocus);
    }

    /// Returns a copy binding reactive inline display toggling live without unmounting content.
    public Portal inline(ReadableBooleanSignal inline) {
        return new Portal(modifiers, targetKey, child, Objects.requireNonNull(inline, "inline"),
                false, order, missingPolicy, restoreFocus);
    }

    /// Returns a copy configuring ordering priority among portals sharing the same target.
    public Portal order(int order) {
        return new Portal(modifiers, targetKey, child, inlineSignal, inlineMode, order, missingPolicy, restoreFocus);
    }

    /// Returns a copy configuring behavior when no matching target is currently mounted.
    public Portal whenTargetMissing(PortalMissingTargetPolicy policy) {
        return new Portal(modifiers, targetKey, child, inlineSignal, inlineMode, order, policy, restoreFocus);
    }

    /// Returns a copy controlling whether focus restores upon returning from hibernation.
    public Portal restoreFocus(boolean enabled) {
        return new Portal(modifiers, targetKey, child, inlineSignal, inlineMode, order, missingPolicy, enabled);
    }

    @Override
    protected Portal withModifiers(WidgetModifiers next) {
        return new Portal(next, targetKey, child, inlineSignal, inlineMode, order, missingPolicy, restoreFocus);
    }

    @Override
    protected Widget createWidget() {
        PortalWidget widget = PortalWidget.to(targetKey, child)
                .order(order)
                .whenTargetMissing(missingPolicy)
                .restoreFocusOnReturn(restoreFocus);
        if (inlineSignal != null) {
            widget.inline(inlineSignal);
        } else if (inlineMode) {
            widget.inline(true);
        }
        return widget;
    }
}
