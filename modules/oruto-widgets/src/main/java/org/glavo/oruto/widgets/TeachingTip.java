package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link TeachingTipWidget}.
@NotNullByDefault
public final class TeachingTip extends AbstractWidgetSpec<TeachingTip> {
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
    /// Optional hero content widget.
    private final @Nullable Widget heroContent;
    /// Optional anchor target widget.
    private final @Nullable Widget target;

    /// Full immutable constructor.
    private TeachingTip(
            WidgetModifiers modifiers,
            @Nullable TeachingTipController controller,
            String title,
            String subtitle,
            @Nullable StandardIcon icon,
            @Nullable PopoverPlacement placement,
            @Nullable Boolean lightDismiss,
            @Nullable String actionLabel,
            @Nullable Runnable actionCallback,
            @Nullable String closeLabel,
            @Nullable Widget heroContent,
            @Nullable Widget target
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
        this.heroContent = heroContent;
        this.target = target;
    }

    /// Creates a teaching tip spec bound to {@code controller}.
    public static TeachingTip of(TeachingTipController controller, String title, String subtitle) {
        return new TeachingTip(WidgetModifiers.EMPTY, Objects.requireNonNull(controller, "controller"),
                title, subtitle, null, null, null, null, null, null, null, null);
    }

    @Override
    protected TeachingTip withModifiers(WidgetModifiers next) {
        return new TeachingTip(next, controller, title, subtitle, icon, placement, lightDismiss,
                actionLabel, actionCallback, closeLabel, heroContent, target);
    }

    /// Returns a copy with an icon.
    public TeachingTip icon(@Nullable StandardIcon icon) {
        return new TeachingTip(modifiers, controller, title, subtitle, icon, placement, lightDismiss,
                actionLabel, actionCallback, closeLabel, heroContent, target);
    }

    /// Returns a copy with preferred placement.
    public TeachingTip preferredPlacement(PopoverPlacement placement) {
        return new TeachingTip(modifiers, controller, title, subtitle, icon,
                Objects.requireNonNull(placement, "placement"), lightDismiss,
                actionLabel, actionCallback, closeLabel, heroContent, target);
    }

    /// Returns a copy configuring light dismissal.
    public TeachingTip lightDismiss(boolean enabled) {
        return new TeachingTip(modifiers, controller, title, subtitle, icon, placement, enabled,
                actionLabel, actionCallback, closeLabel, heroContent, target);
    }

    /// Returns a copy configuring a primary action button.
    public TeachingTip actionButton(String label, Runnable callback) {
        return new TeachingTip(modifiers, controller, title, subtitle, icon, placement, lightDismiss,
                Objects.requireNonNull(label, "label"), Objects.requireNonNull(callback, "callback"),
                closeLabel, heroContent, target);
    }

    /// Returns a copy configuring a close button label.
    public TeachingTip closeButton(String label) {
        return new TeachingTip(modifiers, controller, title, subtitle, icon, placement, lightDismiss,
                actionLabel, actionCallback, Objects.requireNonNull(label, "label"), heroContent, target);
    }

    /// Returns a copy setting optional hero content above the body.
    public TeachingTip heroContent(@Nullable Widget content) {
        return new TeachingTip(modifiers, controller, title, subtitle, icon, placement, lightDismiss,
                actionLabel, actionCallback, closeLabel, content, target);
    }

    /// Returns a copy setting the optional anchor target widget.
    public TeachingTip target(@Nullable Widget target) {
        return new TeachingTip(modifiers, controller, title, subtitle, icon, placement, lightDismiss,
                actionLabel, actionCallback, closeLabel, heroContent, target);
    }

    @Override
    protected Widget createWidget() {
        var tip = new TeachingTipWidget().title(title).subtitle(subtitle);
        if (icon != null) tip.icon(icon);
        if (heroContent != null) tip.heroContent(heroContent);
        if (target != null) tip.target(target);
        if (placement != null) tip.preferredPlacement(placement);
        if (lightDismiss != null) tip.lightDismiss(lightDismiss);
        if (actionLabel != null && actionCallback != null) tip.actionButton(actionLabel, actionCallback);
        if (closeLabel != null) tip.closeButton(closeLabel);
        if (controller != null) tip.bindController(controller);
        return tip;
    }
}
