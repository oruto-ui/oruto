package org.glavo.oruto.example.gallery;

import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Avatar;
import org.glavo.oruto.widgets.AvatarGroup;
import org.glavo.oruto.widgets.AvatarShape;
import org.glavo.oruto.widgets.AvatarStatus;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.BadgedBox;
import org.glavo.oruto.widgets.BadgeVariant;
import org.glavo.oruto.widgets.ControllerGlyph;
import org.glavo.oruto.widgets.EmptyState;
import org.glavo.oruto.widgets.GamepadPromptBar;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.InfoLabel;
import org.glavo.oruto.widgets.InlineAlert;
import org.glavo.oruto.widgets.NumericRollDirection;
import org.glavo.oruto.widgets.NumericText;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.ProgressRing;
import org.glavo.oruto.widgets.Skeleton;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.SwipeDirection;
import org.glavo.oruto.widgets.SwipeToDismiss;
import org.glavo.oruto.widgets.Tag;
import org.glavo.oruto.widgets.TagGroup;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.example.gallery.WidgetCatalogRegistry.CatalogPreviewContext;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.caption;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.col;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.envText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.frame;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.motionGated;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.mutedText;
import static org.glavo.oruto.example.gallery.WidgetCatalogPreviews.wrapRow;

/// Feedback control previews for the widget catalog.
@NotNullByDefault
final class CatalogFeedbackPreviews {
    /// Static helpers only.
    private CatalogFeedbackPreviews() {}

    /// Card preview for Badge.
    static WidgetSpec badgeCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                Badge.of("Neutral", Tone.NEUTRAL),
                Badge.of("Accent", Tone.ACCENT),
                Badge.of("Positive", Tone.POSITIVE),
                Badge.of("Warning", Tone.WARNING),
                Badge.of("Negative", Tone.NEGATIVE),
                Badge.count(42),
                Badge.dot(Tone.POSITIVE));
    }

    /// Detail preview for Badge across every Tone × BadgeVariant.
    static WidgetSpec badgeDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var rows = new java.util.ArrayList<WidgetSpec>();
        for (var variant : BadgeVariant.values()) {
            rows.add(caption(variant.name()));
            var items = new WidgetSpec[Tone.values().length];
            for (int i = 0; i < Tone.values().length; i++) {
                var tone = Tone.values()[i];
                items[i] = Badge.of(tone.name(), tone).variant(variant);
            }
            rows.add(wrapRow(items));
        }
        return col(rows.toArray(WidgetSpec[]::new));
    }

    /// Card preview for Tag / TagGroup.
    static WidgetSpec tagGroupCard(CatalogPreviewContext ctx, StudioMessages m) {
        var active = Signal.of(true);
        return TagGroup.of(
                Tag.of("Filter").selectable(active, active::set),
                Tag.of("Java 25", Tone.ACCENT),
                Tag.of("Removable").removable(() -> ctx.onEvent().accept("Tag removed")));
    }

    /// Detail preview for Tag / TagGroup with restore support.
    static WidgetSpec tagGroupDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var a = Signal.of(true);
        var b = Signal.of(false);
        var removed = Signal.ofBoolean(false);
        return col(
                TagGroup.of(
                        Tag.of("Desktop", Tone.ACCENT).selectable(a, a::set),
                        Tag.of("WebGPU", Tone.INFORMATIVE).selectable(b, b::set),
                        Tag.of("AOT Safe", Tone.POSITIVE).leadingIcon(StandardIcon.CHECK)),
                Switch.of(Signal.computed(removed::get), gone -> gone
                        ? ActionButton.of("Restore tag", () -> removed.set(false)).controlStyle(ControlStyle.QUIET)
                        : Tag.of("Removable chip").removable(() -> {
                            removed.set(true);
                            ctx.onEvent().accept("Removed tag");
                        })));
    }

    /// Card preview for Avatar and AvatarGroup.
    static WidgetSpec avatarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                Avatar.of("Ada Lovelace").shape(AvatarShape.CIRCLE).status(AvatarStatus.ONLINE),
                Avatar.of("Grace Hopper").shape(AvatarShape.ROUNDED).status(AvatarStatus.BUSY),
                AvatarGroup.of(
                        Avatar.of("Linus"),
                        Avatar.of("Alan"),
                        Avatar.of("Barbara"),
                        Avatar.of("Ken")).maxVisible(3).size(30f));
    }

    /// Detail preview for Avatar shapes, statuses, and sizes.
    static WidgetSpec avatarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Presence Statuses"),
                wrapRow(
                        Avatar.of("Online").status(AvatarStatus.ONLINE),
                        Avatar.of("Away").status(AvatarStatus.AWAY),
                        Avatar.of("Busy").status(AvatarStatus.BUSY),
                        Avatar.of("Offline").status(AvatarStatus.OFFLINE),
                        Avatar.of("Rounded").shape(AvatarShape.ROUNDED).status(AvatarStatus.ONLINE)),
                caption("Sizes & Group"),
                wrapRow(
                        Avatar.of("S").size(ControlSize.S),
                        Avatar.of("M").size(ControlSize.M),
                        Avatar.of("L").size(ControlSize.L),
                        AvatarGroup.of(
                                Avatar.of("Alice"),
                                Avatar.of("Bob"),
                                Avatar.of("Carol"),
                                Avatar.of("Dave"),
                                Avatar.of("Eve")).maxVisible(3)));
    }

    /// Card preview for ProgressBar.
    static WidgetSpec progressBarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                ProgressBar.of(0.64f),
                motionGated(ctx.animate(), ProgressBar::indeterminate));
    }

    /// Detail preview for determinate and indeterminate ProgressBar.
    static WidgetSpec progressBarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var value = Signal.ofDouble(55.0);
        return col(
                caption("Interactive Determinate Progress"),
                Slider.controlled(0, 100, 1, value, value::set).disabled(ctx.disabled()),
                ProgressBar.of(Signal.computedFloat(() -> (float) (value.get() / 100.0))),
                caption("Indeterminate (requires Animate toggle)"),
                motionGated(ctx.animate(), ProgressBar::indeterminate));
    }

    /// Card preview for Spinner.
    static WidgetSpec spinnerCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(motionGated(ctx.animate(), Spinner::create));
    }

    /// Detail preview for Spinner gated on Animate.
    static WidgetSpec spinnerDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                mutedText("Continuous rotation stays paused while Animate is off (zero idle cost)."),
                wrapRow(motionGated(ctx.animate(), Spinner::create)));
    }

    /// Card preview for InlineAlert.
    static WidgetSpec inlineAlertCard(CatalogPreviewContext ctx, StudioMessages m) {
        return InlineAlert.of(Tone.INFORMATIVE, "Heads up", "Preview adapts inside ThemeScope.");
    }

    /// Detail preview for InlineAlert across all tones.
    static WidgetSpec inlineAlertDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                InlineAlert.of(Tone.NEUTRAL, "Neutral", "Subtle informational message."),
                InlineAlert.of(Tone.ACCENT, "Accent", "Highlighted product update.")
                        .action("Learn more", () -> ctx.onEvent().accept("InlineAlert action")),
                InlineAlert.of(Tone.POSITIVE, "Success", "Changes saved cleanly."),
                InlineAlert.of(Tone.WARNING, "Warning", "Contrast may vary under custom accents."),
                InlineAlert.of(Tone.NEGATIVE, "Error", "Failed to save configuration.")
                        .dismissible(() -> ctx.onEvent().accept("InlineAlert dismissed")));
    }

    /// Card preview for Skeleton.
    static WidgetSpec skeletonCard(CatalogPreviewContext ctx, StudioMessages m) {
        return Switch.of(Signal.computed(ctx.animate()::get), animated -> col(
                Skeleton.textLine(0.75f).animated(animated),
                Skeleton.rounded(180f, 16f, 6f).animated(animated)));
    }

    /// Detail preview for Skeleton shapes.
    static WidgetSpec skeletonDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return Switch.of(Signal.computed(ctx.animate()::get), animated -> col(
                Flex.inline(
                        Skeleton.circle(40f).animated(animated),
                        Flex.grow(1f, col(
                                Skeleton.textLine(0.6f).animated(animated),
                                Skeleton.textLine(0.9f).animated(animated))))
                        .gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER),
                Skeleton.rect(280f, 64f).animated(animated)));
    }

    /// Card preview for EmptyState.
    static WidgetSpec emptyStateCard(CatalogPreviewContext ctx, StudioMessages m) {
        return EmptyState.of("No results", "Try another search query.")
                .icon(StandardIcon.SEARCH).compact(true);
    }

    /// Detail preview for EmptyState with primary action.
    static WidgetSpec emptyStateDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return EmptyState.of("No documents yet", "Create a new document to populate this workspace.")
                .icon(StandardIcon.PLUS)
                .primaryAction(ActionButton.of("Create Document", () -> ctx.onEvent().accept("EmptyState CTA"))
                        .variant(ControlVariant.ACCENT));
    }

    /// Card preview for NumericText.
    static WidgetSpec numericTextCard(CatalogPreviewContext ctx, StudioMessages m) {
        var count = Signal.ofInt(1248);
        return Flex.inline(
                NumericText.of(count).fontSize(22f),
                ActionButton.of("+1", () -> {
                    count.inc();
                    ctx.onEvent().accept("Count=" + count.peek());
                }).size(ControlSize.S).controlStyle(ControlStyle.OUTLINE))
                .gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Detail preview for NumericText roll directions.
    static WidgetSpec numericTextDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var count = Signal.ofInt(4200);
        return col(
                NumericText.of(count, v -> v + " ms").fontSize(28f).rollDirection(NumericRollDirection.AUTO),
                wrapRow(
                        ActionButton.of("-125", () -> count.set(count.peek() - 125)).controlStyle(ControlStyle.OUTLINE),
                        ActionButton.of("+125", () -> count.set(count.peek() + 125)).variant(ControlVariant.ACCENT),
                        ActionButton.of("+1000", () -> count.set(count.peek() + 1000)).controlStyle(ControlStyle.OUTLINE)));
    }

    /// Card preview for GamepadPromptBar & ControllerGlyph.
    static WidgetSpec gamepadPromptBarCard(CatalogPreviewContext ctx, StudioMessages m) {
        return GamepadPromptBar.of(List.of(
                GamepadHint.of(UINavigationAction.CONFIRM, "Select"),
                GamepadHint.of(UINavigationAction.CANCEL, "Back")))
                .autoHideWhenNotGamepad(false);
    }

    /// Detail preview for ControllerGlyph styles across Xbox, PlayStation, and Switch.
    static WidgetSpec gamepadPromptBarDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Controller Glyph Styles"),
                wrapRow(
                        ControllerGlyph.of(UINavigationAction.CONFIRM).styleOverride(ControllerGlyphStyle.XBOX).size(24f),
                        ControllerGlyph.of(UINavigationAction.CONFIRM).styleOverride(ControllerGlyphStyle.PLAYSTATION).size(24f),
                        ControllerGlyph.of(UINavigationAction.CONFIRM).styleOverride(ControllerGlyphStyle.NINTENDO).size(24f),
                        ControllerGlyph.of(UINavigationAction.CANCEL).styleOverride(ControllerGlyphStyle.XBOX).size(24f)),
                caption("Prompt Bar"),
                frame(GamepadPromptBar.of(List.of(
                        GamepadHint.of(UINavigationAction.CONFIRM, "Confirm"),
                        GamepadHint.of(UINavigationAction.CANCEL, "Cancel"),
                        GamepadHint.of(UINavigationAction.PAGE_NEXT, "Next")))
                        .autoHideWhenNotGamepad(false)));
    }

    /// Card preview for InfoLabel.
    static WidgetSpec infoLabelCard(CatalogPreviewContext ctx, StudioMessages m) {
        return InfoLabel.of("Display scaling", "Adjusts logical UI text and spacing across monitors.").strong(true);
    }

    /// Detail preview for tooltip and rich popover InfoLabel modes.
    static WidgetSpec infoLabelDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Tooltip Help"),
                InfoLabel.of("Hardware acceleration", "Uses GPU compositing when available."),
                caption("Rich Popover Help"),
                InfoLabel.ofContent("Color profile", col(
                        envText("Display P3 / sRGB", 13f, 600f),
                        mutedText("Click outside or press Escape to dismiss."))));
    }

    /// Card preview for ProgressRing.
    static WidgetSpec progressRingCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                ProgressRing.of(0.35f).size(ControlSize.S),
                ProgressRing.of(0.72f).size(ControlSize.M),
                motionGated(ctx.animate(), () -> ProgressRing.indeterminate().size(ControlSize.M)));
    }

    /// Detail preview for determinate and indeterminate ProgressRing.
    static WidgetSpec progressRingDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var value = Signal.ofFloat(0.64f);
        var sliderVal = Signal.ofDouble(0.64);
        return col(
                caption("Determinate Value"),
                Slider.controlled(0.0, 1.0, 0.01, sliderVal, v -> {
                    sliderVal.set(v);
                    value.set((float) v);
                }).disabled(ctx.disabled()),
                wrapRow(
                        ProgressRing.controlled(value).size(ControlSize.S),
                        ProgressRing.controlled(value).size(ControlSize.M),
                        ProgressRing.controlled(value).size(ControlSize.L)),
                caption("Indeterminate"),
                motionGated(ctx.animate(), () -> ProgressRing.indeterminate().size(ControlSize.L)));
    }

    /// Card preview for BadgedBox.
    static WidgetSpec badgedBoxCard(CatalogPreviewContext ctx, StudioMessages m) {
        return wrapRow(
                BadgedBox.of(IconButton.of(StandardIcon.INFO, "Inbox", () -> {}), Badge.count(7)),
                BadgedBox.of(Avatar.of("Ada Lovelace").initials("AL"), Badge.dot(Tone.POSITIVE)));
    }

    /// Detail preview for BadgedBox anchoring numeric and dot badges.
    static WidgetSpec badgedBoxDetail(CatalogPreviewContext ctx, StudioMessages m) {
        return col(
                caption("Anchored Corner Badges"),
                wrapRow(
                        BadgedBox.of(IconButton.of(StandardIcon.SETTINGS, "Updates", () -> {}), Badge.count(12)),
                        BadgedBox.of(IconButton.of(StandardIcon.CLOCK, "Alerts", () -> {}), Badge.dot(Tone.WARNING)),
                        BadgedBox.of(ActionButton.of("Messages", () -> {}), Badge.of("NEW", Tone.ACCENT))));
    }

    /// Card preview for SwipeToDismiss.
    static WidgetSpec swipeToDismissCard(CatalogPreviewContext ctx, StudioMessages m) {
        return SwipeToDismiss.of(frame(envText("Swipe left or right to dismiss", 12f, 500f)))
                .startBackground(org.glavo.oruto.core.widgets.Box.of(envText("Archive", 11f, 600f)).padding(8f, 12f))
                .endBackground(org.glavo.oruto.core.widgets.Box.of(envText("Delete", 11f, 600f)).padding(8f, 12f))
                .onDismissed(dir -> ctx.onEvent().accept("Dismissed: " + dir));
    }

    /// Detail preview for SwipeToDismiss with reset trigger.
    static WidgetSpec swipeToDismissDetail(CatalogPreviewContext ctx, StudioMessages m) {
        var visible = Signal.ofBoolean(true);
        return col(
                Switch.of(Signal.computed(visible::get), shown -> shown
                        ? SwipeToDismiss.of(frame(col(
                                envText("Weekly Release Notes", 13f, 600f),
                                mutedText("Drag horizontally past 40% to archive or delete."))))
                                .directions(SwipeDirection.BOTH)
                                .onDismissed(dir -> {
                                    visible.set(false);
                                    ctx.onEvent().accept("Swiped " + dir);
                                })
                        : ActionButton.of("Restore item", () -> visible.set(true))
                                .controlStyle(ControlStyle.OUTLINE)));
    }
}
