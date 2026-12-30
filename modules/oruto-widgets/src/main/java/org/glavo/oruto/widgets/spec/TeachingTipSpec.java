package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.BooleanProp;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.PopoverPlacement;
import org.glavo.oruto.widgets.TeachingTip;
import org.glavo.oruto.widgets.TeachingTipController;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link TeachingTip}.
@NotNullByDefault
public final class TeachingTipSpec extends AbstractWidgetSpec<TeachingTipSpec> {
    /// Optional formal controller.
    private final @Nullable TeachingTipController controller;
    /// Heading label.
    private final String title;
    /// Supporting descriptive text.
    private final String subtitle;
    /// Optional icon.
    private final @Nullable StandardIcon icon;
    /// Optional preferred placement.
    private final @Nullable PopoverPlacement placement;
    /// Optional light-dismiss flag.
    private final @Nullable Boolean lightDismiss;
    /// Optional action button label and callback.
    private final @Nullable String actionLabel;
    private final @Nullable Runnable actionCallback;
    /// Optional close button label.
    private final @Nullable String closeLabel;

    /// Full immutable constructor.
    private TeachingTipSpec(
            WidgetModifiers modifiers,
            @Nullable TeachingTipController controller,
            String title,
            String subtitle,
            @Nullable StandardIcon icon,
            @Nullable PopoverPlacement placement,
            @Nullable Boolean lightDismiss,
            @Nullable String actionLabel,
            @Nullable Runnable actionCallback,
            @Nullable String closeLabel
    ) {
        super(modifiers);
        this.controller = controller;
        this.title = Objects.requireNonNull(title, "title");
        this.subtitle = Objects.requireNonNull(subtitle, "subtitle");
        this.icon = icon;
        this.placement = placement;
        this.lightDismiss = lightDismiss;
        this.actionLabel = actionLabel;
        this.actionCallback = actionCallback;
        this.closeLabel = closeLabel;
    }

    /// Creates a teaching tip spec bound to {@code controller}.
    public static TeachingTipSpec of(TeachingTipController controller, String title, String subtitle) {
        return new TeachingTipSpec(WidgetModifiers.EMPTY, Objects.requireNonNull(controller, "controller"),
                title, subtitle, null, null, null, null, null, null);
    }

    @Override
    protected TeachingTipSpec withModifiers(WidgetModifiers next) {
        return new TeachingTipSpec(next, controller, title, subtitle, icon, placement, lightDismiss,
                actionLabel, actionCallback, closeLabel);
    }

    /// Returns a copy with an icon.
    public TeachingTipSpec icon(@Nullable StandardIcon icon) {
        return new TeachingTipSpec(modifiers, controller, title, subtitle, icon, placement, lightDismiss,
                actionLabel, actionCallback, closeLabel);
    }

    /// Returns a copy with preferred placement.
    public TeachingTipSpec preferredPlacement(PopoverPlacement placement) {
        return new TeachingTipSpec(modifiers, controller, title, subtitle, icon,
                Objects.requireNonNull(placement, "placement"), lightDismiss,
                actionLabel, actionCallback, closeLabel);
    }

    /// Returns a copy configuring light dismissal.
    public TeachingTipSpec lightDismiss(boolean enabled) {
        return new TeachingTipSpec(modifiers, controller, title, subtitle, icon, placement, enabled,
                actionLabel, actionCallback, closeLabel);
    }

    /// Returns a copy configuring a primary action button.
    public TeachingTipSpec actionButton(String label, Runnable callback) {
        return new TeachingTipSpec(modifiers, controller, title, subtitle, icon, placement, lightDismiss,
                Objects.requireNonNull(label, "label"), Objects.requireNonNull(callback, "callback"), closeLabel);
    }

    /// Returns a copy configuring a close button label.
    public TeachingTipSpec closeButton(String label) {
        return new TeachingTipSpec(modifiers, controller, title, subtitle, icon, placement, lightDismiss,
                actionLabel, actionCallback, Objects.requireNonNull(label, "label"));
    }

    @Override
    protected Widget createWidget() {
        var tip = new TeachingTip().title(title).subtitle(subtitle);
        if (icon != null) tip.icon(icon);
        if (placement != null) tip.preferredPlacement(placement);
        if (lightDismiss != null) tip.lightDismiss(lightDismiss);
        if (actionLabel != null && actionCallback != null) tip.actionButton(actionLabel, actionCallback);
        if (closeLabel != null) tip.closeButton(closeLabel);
        if (controller != null) {
            var ctrl = controller;
            BooleanProp.bind(ctrl.isOpenSignal()).apply(tip, want -> {
                if (!tip.isMounted()) {
                    if (want && !tip.isOpen()) tip.open();
                    else if (!want && tip.isOpen()) tip.close();
                    return;
                }
                var guard = tip.mountGuard();
                tip.runtime().scheduleAfterCommit(() -> {
                    if (!guard.isAlive()) return;
                    if (want && !tip.isOpen()) tip.open();
                    else if (!want && tip.isOpen()) tip.close();
                });
            });
            tip.attachMountEffect(scope -> {
                var mountId = ctrl.attach(tip);
                scope.onDispose(() -> ctrl.detach(tip, mountId));
            });
        }
        return tip;
    }
}
