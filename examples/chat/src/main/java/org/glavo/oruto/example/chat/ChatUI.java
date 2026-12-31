package org.glavo.oruto.example.chat;

import java.util.Objects;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.HoverBoundary;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.example.chat.ChatModels.ChatMessage;
import org.glavo.oruto.example.chat.ChatModels.Conversation;
import org.glavo.oruto.example.chat.ChatModels.ConversationKind;
import org.glavo.oruto.example.chat.ChatModels.Member;
import org.glavo.oruto.example.chat.ChatModels.MemberRole;
import org.glavo.oruto.example.chat.ChatModels.PresenceStatus;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.AvatarStatus;
import org.glavo.oruto.widgets.AvatarWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared declarative styling helpers, theme palettes, and compact leaf specs for Oruto Chat.
@NotNullByDefault
final class ChatUI {
    /// Placement policy for in-window anchored popovers.
    @NotNullByDefault
    enum PopoverPlacement {
        /// Placed directly above the anchor aligned to its inline start edge.
        ABOVE_START,
        /// Placed next to the bottom navigation rail aligned to the anchor bottom edge.
        BESIDE_RAIL_BOTTOM,
        /// Placed to the left of vertical Mongolian anchors aligned to the anchor top edge.
        LEFT_TOP
    }

    /// Snapshot describing the currently open in-window anchored popover.
    @NotNullByDefault
    record ActivePopover(
            String id,
            Rect anchorBounds,
            PopoverPlacement placement,
            boolean rtl,
            Supplier<WidgetSpec> contentFactory
    ) {}

    /// Utility holder only.
    private ChatUI() {}

    /// Returns the QQNT neutral chat timeline backdrop.
    static Color chatCanvasBg(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xfff2f3f5);
            case DARK -> Color.argb8(0xff16181d);
            case HIGH_CONTRAST -> theme.palette().canvas();
        };
    }

    /// Returns the subtle QQNT left navigation rail fill.
    static Color railBg(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xffeaecef);
            case DARK -> Color.argb8(0xff1b1e24);
            case HIGH_CONTRAST -> theme.palette().surfaceSubtle();
        };
    }

    /// Returns a faint neutral tint for pinned conversation rows.
    static Color pinnedFill(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xfff5f6f8);
            case DARK -> Color.argb8(0xff232730);
            case HIGH_CONTRAST -> theme.palette().surfaceSubtle();
        };
    }

    /// Returns a subtle announcement strip background.
    static Color announcementBg(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xfff8faff);
            case DARK -> Color.argb8(0xff1d2432);
            case HIGH_CONTRAST -> theme.palette().selectionFill();
        };
    }

    /// Returns a subtle system notice pill fill.
    static Color systemPillBg(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xffe5e7eb);
            case DARK -> Color.argb8(0xff242832);
            case HIGH_CONTRAST -> theme.palette().surfaceSubtle();
        };
    }

    /// Returns incoming or outgoing chat bubble fill color.
    static Color bubbleBg(Theme theme, boolean outgoing) {
        if (outgoing) return outgoingBubbleBg(theme);
        return switch (theme.appearance()) {
            case LIGHT -> Color.WHITE;
            case DARK -> Color.argb8(0xff242832);
            case HIGH_CONTRAST -> theme.palette().surface();
        };
    }

    /// Returns the outgoing chat bubble fill color matching QQ blue.
    static Color outgoingBubbleBg(Theme theme) {
        return switch (theme.appearance()) {
            case HIGH_CONTRAST -> theme.palette().accent();
            case DARK -> Color.argb8(0xff1f6feb);
            case LIGHT -> Color.argb8(0xff1677ff);
        };
    }

    /// Returns the outgoing chat bubble text color paired with {@link #outgoingBubbleBg}.
    static Color outgoingBubbleFg(Theme theme) {
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? theme.palette().onAccent() : Color.WHITE;
    }

    /// Returns bubble stroke color (borderless incoming white bubbles in light mode).
    static Color bubbleBorderColor(Theme theme, boolean outgoing) {
        if (outgoing || theme.appearance() == ThemeAppearance.LIGHT) return Color.TRANSPARENT;
        return theme.palette().borderSubtle();
    }

    /// Returns a copy of {@code color} with its alpha channel scaled to {@code alpha}.
    static Color withAlpha(Color color, float alpha) {
        return Color.srgb(color.c0(), color.c1(), color.c2(), alpha);
    }

    /// Creates a crisp hairline divider aligned to vertical or horizontal axis.
    static Box divider(ReadableSignal<Theme> theme, boolean vertical) {
        var line = vertical ? Box.empty().width(1f) : Box.empty().height(1f);
        return line.background(Signal.computed(() -> Brush.solid(theme.get().palette().borderSubtle())));
    }

    /// Creates a static themed text spec.
    static Text text(ReadableSignal<Theme> theme, String value, float size, int weight, boolean secondary) {
        return Text.of(value)
                .fontSize(size)
                .fontWeight(weight)
                .color(Signal.computed(() -> {
                    var p = theme.get().palette();
                    return secondary ? p.textSecondary() : p.textPrimary();
                }));
    }

    /// Creates a reactively bound themed text spec.
    static Text boundText(ReadableSignal<Theme> theme, ReadableSignal<String> source,
                          float size, int weight, boolean secondary) {
        return Text.of(source)
                .fontSize(size)
                .fontWeight(weight)
                .color(Signal.computed(() -> {
                    var p = theme.get().palette();
                    return secondary ? p.textSecondary() : p.textPrimary();
                }));
    }

    /// Creates a role badge using warm amber for owners, blue for admins, and neutral grey for bots.
    static WidgetSpec roleBadge(ReadableSignal<Theme> theme, Supplier<MemberRole> roleSupplier, ChatMessages m) {
        var label = Signal.computed(() -> switch (roleSupplier.get()) {
            case OWNER -> m.roleOwner();
            case ADMIN -> m.roleAdmin();
            case BOT -> m.roleBot();
            case MEMBER -> "";
        });
        var node = Text.of(label)
                .maxLines(1)
                .selectable(false)
                .fontSize(10f)
                .fontWeight(600)
                .color(Signal.computed(() -> {
                    var t = theme.get();
                    return switch (roleSupplier.get()) {
                        case OWNER -> t.appearance() == ThemeAppearance.DARK
                                ? Color.argb8(0xfffbbf24) : Color.argb8(0xffd97706);
                        case ADMIN -> t.palette().accent();
                        default -> t.palette().textSecondary();
                    };
                }));
        return Box.of(node)
                .cornerRadius(4f)
                .padding(5f, 1f)
                .background(Signal.computed(() -> {
                    var t = theme.get();
                    return Brush.solid(switch (roleSupplier.get()) {
                        case OWNER -> t.appearance() == ThemeAppearance.DARK
                                ? Color.argb8(0x33f59e0b) : Color.argb8(0x22f59e0b);
                        case ADMIN -> t.palette().selectionFill();
                        default -> t.palette().surfaceSubtle();
                    });
                }));
    }

    /// Applies shared Spectrum-style card chrome and stops interior clicks from dismissing enclosing popovers.
    static WidgetSpec popoverCard(ReadableSignal<Theme> theme, WidgetSpec content,
                                  float radius, float padInline, float padBlock) {
        return new PopoverCardSpec(theme, content, radius, padInline, padBlock);
    }

    /// Maps chat presence status to the shared widget avatar status.
    static AvatarStatus toAvatarStatus(@Nullable PresenceStatus status) {
        if (status == null) return AvatarStatus.NONE;
        return switch (status) {
            case ONLINE -> AvatarStatus.ONLINE;
            case AWAY -> AvatarStatus.AWAY;
            case BUSY -> AvatarStatus.BUSY;
            case OFFLINE -> AvatarStatus.OFFLINE;
        };
    }

    /// Creates a static gradient avatar spec reusing {@link AvatarWidget}.
    static WidgetSpec chatAvatar(ReadableSignal<Theme> theme, float size, String initials,
                                 Color start, Color end, @Nullable PresenceStatus status, boolean subtleBg) {
        return new StaticAvatarSpec(theme, size, initials, start, end, status, subtleBg);
    }

    /// Creates a reactive avatar spec bound directly to a conversation signal.
    static WidgetSpec conversationAvatar(ReadableSignal<Theme> theme, ReadableSignal<Conversation> source, float size) {
        return new ConversationAvatarSpec(theme, source, size);
    }

    /// Creates a reactive avatar spec bound directly to a message signal.
    static WidgetSpec messageAvatar(ReadableSignal<ChatMessage> source, float size) {
        return new MessageAvatarSpec(source, size);
    }

    /// Creates a reactive avatar spec bound directly to a member signal.
    static WidgetSpec memberAvatar(ReadableSignal<Theme> theme, ReadableSignal<Member> source, float size) {
        return new MemberAvatarSpec(theme, source, size);
    }

    /// Creates a clickable container spec with optional hover tracking.
    static WidgetSpec clickBox(WidgetSpec child, @Nullable BooleanSignal hovered, Runnable onClick) {
        return new ClickBoxSpec(child, hovered, onClick);
    }

    /// Creates a clickable container spec without hover tracking.
    static WidgetSpec clickBox(WidgetSpec child, Runnable onClick) {
        return new ClickBoxSpec(child, null, onClick);
    }

    /// Creates a soft max-extent wrapper spec so bubbles shrink-wrap short content.
    static WidgetSpec maxExtentBox(float maxExtent, boolean verticalAxis, WidgetSpec child) {
        return new MaxExtentBoxSpec(maxExtent, verticalAxis, child);
    }

    /// Creates a fixed-size vector icon spec.
    static WidgetSpec vectorIcon(ChatIcons.Icon icon, float size, @Nullable Color color) {
        return new VectorIconSpec(icon, size, color);
    }

    /// Creates a theme-tinted subtle vector icon spec.
    static WidgetSpec themeIcon(ChatIcons.Icon icon, float size, boolean muted) {
        return new ThemeIconSpec(icon, size, muted);
    }

    /// Creates a square hoverable icon button spec.
    static WidgetSpec iconButton(Supplier<ChatIcons.Icon> icon, Supplier<Boolean> active,
                                 String semanticName, Runnable action) {
        return new IconButtonSpec(icon, active, semanticName, action, null);
    }

    /// Creates a square hoverable icon button spec exposing its materialized widget reference for anchor queries.
    static WidgetSpec iconButton(Supplier<ChatIcons.Icon> icon, Supplier<Boolean> active,
                                 String semanticName, Runnable action, @Nullable Widget[] holder) {
        return new IconButtonSpec(icon, active, semanticName, action, holder);
    }

    /// Creates a compact chevron icon button spec.
    static WidgetSpec smallIconButton(ChatIcons.Icon icon, float width, float height,
                                      String semanticName, Runnable action, @Nullable Widget[] holder) {
        return new SmallIconButtonSpec(icon, width, height, semanticName, action, holder);
    }

    /// Creates a navigation rail icon button spec with an overlaid red unread badge.
    static WidgetSpec badgedIconButton(ChatIcons.Icon icon, Supplier<Boolean> active,
                                       ReadableSignal<Integer> count, String semanticName, Runnable action) {
        return new BadgedIconButtonSpec(icon, active, count, semanticName, action);
    }

    /// Creates a full-viewport click-outside popover overlay spec.
    static WidgetSpec popoverOverlay(ActivePopover popover, Runnable onDismiss) {
        return new PopoverOverlaySpec(popover, onDismiss);
    }

    /// Creates a full-viewport modal scrim centering {@code card}.
    static WidgetSpec fullViewportScrim(WidgetSpec card, Runnable onDismiss) {
        return new FullViewportScrimSpec(card, onDismiss);
    }

    /// Leaf spec applying Spectrum-style card chrome and opaque pointer trapping for popovers.
    @NotNullByDefault
    private record PopoverCardSpec(
            ReadableSignal<Theme> theme,
            WidgetSpec content,
            float radius,
            float padInline,
            float padBlock
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var card = Box.of(content).materialize();
            card.hitTestPolicy(HitTestPolicy.OPAQUE);
            card.onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN) cx.stopPropagation();
            });
            card.style(s -> s.rounded(radius).paddingInline(padInline).paddingBlock(padBlock).borderWidth(1f)
                    .bind(StyleKey.SHADOW, () -> theme.get().metrics().elevationMd())
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(theme.get().palette().surfaceElevated()))
                    .bind(StyleKey.BORDER_COLOR, () -> theme.get().palette().borderSubtle()));
            return card;
        }
    }

    /// Leaf spec creating a static gradient {@link AvatarWidget}.
    @NotNullByDefault
    private record StaticAvatarSpec(
            ReadableSignal<Theme> theme,
            float size,
            String initials,
            Color start,
            Color end,
            @Nullable PresenceStatus status,
            boolean subtleBg
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var avatar = AvatarWidget.gradient(initials, start, end)
                    .initials(initials)
                    .size(size)
                    .status(toAvatarStatus(status));
            avatar.statusRingColor(() -> {
                var p = theme.get().palette();
                return subtleBg ? p.surfaceSubtle() : p.surface();
            });
            return avatar;
        }
    }

    /// Leaf spec creating a conversation-bound reactive {@link AvatarWidget}.
    @NotNullByDefault
    private record ConversationAvatarSpec(
            ReadableSignal<Theme> theme,
            ReadableSignal<Conversation> source,
            float size
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var avatar = AvatarWidget.reactive(
                    Signal.computed(() -> source.get().title()),
                    Signal.computed(() -> source.get().avatarStart()),
                    Signal.computed(() -> source.get().avatarEnd()))
                    .initials(Signal.computed(() -> source.get().initials()))
                    .size(size)
                    .status(Signal.computed(() -> {
                        var c = source.get();
                        return c.kind() == ConversationKind.DIRECT ? toAvatarStatus(c.presence()) : AvatarStatus.NONE;
                    }));
            avatar.statusRingColor(() -> theme.get().palette().surface());
            return avatar;
        }
    }

    /// Leaf spec creating a message-sender reactive {@link AvatarWidget}.
    @NotNullByDefault
    private record MessageAvatarSpec(ReadableSignal<ChatMessage> source, float size) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return AvatarWidget.reactive(
                    Signal.computed(() -> source.get().senderName()),
                    Signal.computed(() -> source.get().senderColorStart()),
                    Signal.computed(() -> source.get().senderColorEnd()))
                    .initials(Signal.computed(() -> source.get().senderInitials()))
                    .size(size);
        }
    }

    /// Leaf spec creating a member-bound reactive {@link AvatarWidget}.
    @NotNullByDefault
    private record MemberAvatarSpec(
            ReadableSignal<Theme> theme,
            ReadableSignal<Member> source,
            float size
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var avatar = AvatarWidget.reactive(
                    Signal.computed(() -> source.get().name()),
                    Signal.computed(() -> source.get().avatarStart()),
                    Signal.computed(() -> source.get().avatarEnd()))
                    .initials(Signal.computed(() -> source.get().initials()))
                    .size(size)
                    .status(Signal.computed(() -> toAvatarStatus(source.get().status())));
            avatar.statusRingColor(() -> theme.get().palette().surface());
            return avatar;
        }
    }

    /// Leaf spec wrapping {@link ClickBox}.
    @NotNullByDefault
    private record ClickBoxSpec(WidgetSpec child, @Nullable BooleanSignal hovered, Runnable onClick) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return new ClickBox(child.materialize(), hovered, onClick);
        }
    }

    /// Leaf spec wrapping {@link MaxExtentBox}.
    @NotNullByDefault
    private record MaxExtentBoxSpec(float maxExtent, boolean verticalAxis, WidgetSpec child) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return new MaxExtentBox(maxExtent, verticalAxis, child.materialize());
        }
    }

    /// Leaf spec wrapping {@link VectorIconBox}.
    @NotNullByDefault
    private record VectorIconSpec(ChatIcons.Icon icon, float size, @Nullable Color color) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return new VectorIconBox(icon, size, color);
        }
    }

    /// Leaf spec wrapping {@link ThemeIconBox}.
    @NotNullByDefault
    private record ThemeIconSpec(ChatIcons.Icon icon, float size, boolean muted) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return new ThemeIconBox(icon, size, muted);
        }
    }

    /// Leaf spec wrapping {@link IconButton}.
    @NotNullByDefault
    private record IconButtonSpec(
            Supplier<ChatIcons.Icon> icon,
            Supplier<Boolean> active,
            String semanticName,
            Runnable action,
            @Nullable Widget[] holder
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var btn = new IconButton(icon, active, semanticName, action);
            if (holder != null) holder[0] = btn;
            return btn;
        }
    }

    /// Leaf spec wrapping {@link SmallIconButton}.
    @NotNullByDefault
    private record SmallIconButtonSpec(
            ChatIcons.Icon icon,
            float width,
            float height,
            String semanticName,
            Runnable action,
            @Nullable Widget[] holder
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var btn = new SmallIconButton(icon, width, height, semanticName, action);
            if (holder != null) holder[0] = btn;
            return btn;
        }
    }

    /// Leaf spec wrapping {@link BadgedIconButton}.
    @NotNullByDefault
    private record BadgedIconButtonSpec(
            ChatIcons.Icon icon,
            Supplier<Boolean> active,
            ReadableSignal<Integer> count,
            String semanticName,
            Runnable action
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return new BadgedIconButton(icon, active, count, semanticName, action);
        }
    }

    /// Leaf spec wrapping {@link PopoverOverlay}.
    @NotNullByDefault
    private record PopoverOverlaySpec(ActivePopover popover, Runnable onDismiss) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return new PopoverOverlay(popover, onDismiss);
        }
    }

    /// Leaf spec wrapping {@link FullViewportScrim}.
    @NotNullByDefault
    private record FullViewportScrimSpec(WidgetSpec card, Runnable onDismiss) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return new FullViewportScrim(card.materialize(), onDismiss);
        }
    }

    /// Caps only the maximum extent on one axis so chat bubbles shrink-wrap short text cleanly.
    @NotNullByDefault
    private static final class MaxExtentBox extends ContainerWidget {
        /// Maximum logical extent along the constrained axis.
        private final float maxExtent;
        /// True to cap height (vertical bubbles); false to cap width (horizontal bubbles).
        private final boolean verticalAxis;
        /// Sole wrapped child.
        private final Widget child;

        /// Wraps {@code child} with a soft upper bound without forcing a minimum width or height.
        MaxExtentBox(float maxExtent, boolean verticalAxis, Widget child) {
            this.maxExtent = maxExtent;
            this.verticalAxis = verticalAxis;
            this.child = child;
            children(child);
        }

        /// Measures {@code child} with the capped upper bound and shrink-wraps to its actual extent.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            BoxConstraints capped = verticalAxis
                    ? new BoxConstraints(limits.minWidth(), limits.maxWidth(),
                            0f, Math.min(limits.maxHeight(), maxExtent))
                    : new BoxConstraints(0f, Math.min(limits.maxWidth(), maxExtent),
                            limits.minHeight(), limits.maxHeight());
            var m = cx.layout(child, capped, false);
            cx.place(child, 0f, 0f);
            return m;
        }
    }

    /// Minimal fixed-size vector icon box with fixed tint or theme accent fallback.
    @NotNullByDefault
    private static final class VectorIconBox extends Widget implements OverlayPainter {
        /// Icon glyph to paint.
        private final ChatIcons.Icon icon;
        /// Square logical edge length.
        private final float size;
        /// Fixed foreground ink color, or null to follow the active theme accent.
        private final @Nullable Color color;

        /// Constructs an icon box with a fixed tint color or theme accent when {@code color} is null.
        VectorIconBox(ChatIcons.Icon icon, float size, @Nullable Color color) {
            this.icon = icon;
            this.size = size;
            this.color = color;
            focusable(false);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var constrained = limits.constrain(new Size(size, size));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var ink = color != null ? color : Theme.from(environment()).palette().accent();
            ChatIcons.paint(canvas, icon, area, ink, 1.55f);
        }
    }

    /// Subtle theme-aware vector icon used for pin and mute row indicators.
    @NotNullByDefault
    private static final class ThemeIconBox extends Widget implements OverlayPainter {
        /// Icon glyph to paint.
        private final ChatIcons.Icon icon;
        /// Logical edge length.
        private final float size;
        /// Whether to use tertiary/muted text ink.
        private final boolean muted;

        /// Creates a theme-tinted icon box.
        ThemeIconBox(ChatIcons.Icon icon, float size, boolean muted) {
            this.icon = icon;
            this.size = size;
            this.muted = muted;
            focusable(false);
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var constrained = limits.constrain(new Size(size, size));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var p = Theme.from(environment()).palette();
            ChatIcons.paint(canvas, icon, area, muted ? withAlpha(p.textSecondary(), 0.72f) : p.textSecondary(), 1.4f);
        }
    }

    /// Interactive compact icon button used for the screenshot split chevron.
    @NotNullByDefault
    private static final class SmallIconButton extends Widget implements OverlayPainter {
        /// Icon glyph to paint.
        private final ChatIcons.Icon icon;
        /// Explicit width.
        private final float width;
        /// Explicit height.
        private final float height;

        /// Constructs a small hoverable icon trigger.
        SmallIconButton(ChatIcons.Icon icon, float width, float height, String semanticName, Runnable action) {
            this.icon = icon;
            this.width = width;
            this.height = height;
            semanticName(semanticName);
            focusable(true);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    action.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == KeyAction.DOWN
                        && (cx.event().physicalKey() == PhysicalKey.ENTER || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                    action.run();
                    cx.preventDefault();
                }
            });
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(width, height));
            return LayoutMetrics.of(s.width(), s.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (area.width() <= 0f || area.height() <= 0f) return;
            var p = Theme.from(environment()).palette();
            if ((pseudoStateMask() & PseudoState.HOVERED.mask()) != 0) {
                canvas.fillRoundedRect(RoundedRect.of(area.x(), area.y(), area.width(), area.height(), 6f),
                        Brush.solid(p.surfaceHover()));
            }
            float ix = Math.min(2f, area.width() * 0.2f);
            float iy = Math.min(6f, area.height() * 0.24f);
            ChatIcons.paint(canvas, icon, area.inset(ix, iy), p.textSecondary(), 1.5f);
        }
    }

    /// Navigation rail icon button with a QQ-style overlaid red unread counter pill.
    @NotNullByDefault
    private static final class BadgedIconButton extends Widget implements OverlayPainter {
        /// Glyph to render.
        private final ChatIcons.Icon icon;
        /// Reactive active state flag.
        private final Supplier<Boolean> active;
        /// Reactive unread count.
        private final ReadableSignal<Integer> count;
        /// Cached writing direction/layout engine for unread counter badges.
        private final TextLayoutEngine textEngine = new TextLayoutEngine();

        /// Constructs a 38x38 icon button displaying an overlaid corner badge when {@code count > 0}.
        BadgedIconButton(ChatIcons.Icon icon, Supplier<Boolean> active, ReadableSignal<Integer> count,
                         String semanticName, Runnable action) {
            this.icon = icon;
            this.active = active;
            this.count = count;
            semanticName(semanticName);
            focusable(true);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    action.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == KeyAction.DOWN
                        && (cx.event().physicalKey() == PhysicalKey.ENTER || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                    action.run();
                    cx.preventDefault();
                }
            });
        }

        @Override
        protected void onMount() {
            watchPaint(() -> {
                active.get();
                count.get();
            });
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(38f, 38f));
            return LayoutMetrics.of(s.width(), s.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (area.width() <= 0f || area.height() <= 0f) return;
            var env = environment();
            var p = Theme.from(env).palette();
            boolean isActive = active.get();
            boolean hover = (pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            if ((isActive || hover) && area.width() > 4f && area.height() > 4f) {
                canvas.fillRoundedRect(RoundedRect.of(area.x() + 2f, area.y() + 2f, area.width() - 4f, area.height() - 4f, 9f),
                        Brush.solid(isActive ? p.selectionFill() : p.surfaceHover()));
            }
            float iconInset = Math.min(9f, Math.min(area.width(), area.height()) * 0.24f);
            ChatIcons.paint(canvas, icon, area.inset(iconInset, iconInset), isActive ? p.accent() : p.textSecondary(), 1.6f);

            int unread = count.get();
            if (unread > 0) {
                String label = unread > 99 ? "99+" : Integer.toString(unread);
                var style = TextStyle.builder(env.get(TextWidget.FONTS), 9.5f).build().withWeight(700f);
                var layout = textEngine.layout(TextParagraph.of(label, style),
                        new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                                TextDirection.LTR, TextAlign.START, 0, 1));
                float pw = Math.max(15f, layout.extent().width() + 7f);
                float ph = 15f;
                boolean rtl = env.get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                float px = rtl ? area.x() + 1f : area.maxX() - pw - 1f;
                float py = area.y() + 1f;
                canvas.fillRoundedRect(RoundedRect.of(px, py, pw, ph, ph * 0.5f),
                        Brush.solid(Color.argb8(0xfff74c30)));
                canvas.drawGlyphRuns(layout.glyphRuns(),
                        px + (pw - layout.extent().width()) * 0.5f,
                        py + (ph - layout.extent().height()) * 0.5f,
                        Brush.solid(Color.WHITE));
            }
        }
    }

    /// Interactive square icon button with active highlight and hover feedback.
    @NotNullByDefault
    private static final class IconButton extends Widget implements OverlayPainter {
        /// Reactive icon selector.
        private final Supplier<ChatIcons.Icon> icon;
        /// Reactive active state flag.
        private final Supplier<Boolean> active;

        /// Constructs a clickable 32x32 themed icon button.
        IconButton(Supplier<ChatIcons.Icon> icon, Supplier<Boolean> active, String semanticName, Runnable action) {
            this.icon = icon;
            this.active = active;
            semanticName(semanticName);
            focusable(true);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    action.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
            onKey(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == KeyAction.DOWN
                        && (cx.event().physicalKey() == PhysicalKey.ENTER || cx.event().physicalKey() == PhysicalKey.SPACE)) {
                    action.run();
                    cx.preventDefault();
                }
            });
        }

        @Override
        protected void onMount() {
            watchPaint(() -> {
                icon.get();
                active.get();
            });
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(32f, 32f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (area.width() <= 0f || area.height() <= 0f) return;
            var p = Theme.from(environment()).palette();
            boolean isActive = active.get();
            boolean hover = (pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            if (isActive || hover) {
                var bg = isActive ? p.selectionFill() : p.surfaceHover();
                canvas.fillRoundedRect(RoundedRect.of(area.x(), area.y(), area.width(), area.height(), 8f), Brush.solid(bg));
            }
            float pad = Math.min(7f, Math.min(area.width(), area.height()) * 0.24f);
            ChatIcons.paint(canvas, icon.get(), area.inset(pad, pad), isActive ? p.accent() : p.textSecondary(), 1.55f);
        }
    }

    /// Clickable container handling primary pointer press and ancestor-propagating hover state.
    @NotNullByDefault
    private static final class ClickBox extends ContainerWidget implements HoverBoundary {
        /// Wrapped visual subtree.
        private final Widget child;
        /// Optional reactive hover flag synced via {@link HoverBoundary#onHoverWithin}.
        private final @Nullable BooleanSignal hovered;

        /// Attaches click handlers invoking {@code onClick} and optional hover-state updates.
        ClickBox(Widget child, @Nullable BooleanSignal hovered, Runnable onClick) {
            this.child = child;
            this.hovered = hovered;
            children(child);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    onClick.run();
                    cx.preventDefault();
                }
            });
            onPointer(EventPhase.BUBBLING, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    onClick.run();
                    cx.preventDefault();
                }
            });
        }

        @Override
        public void onHoverWithin(boolean inside) {
            if (hovered != null) hovered.set(inside);
        }

        @Override
        protected void onUnmount() {
            if (hovered != null && hovered.peek()) {
                var target = hovered;
                runtime().scheduleAfterCommit(() -> target.set(false));
            }
            super.onUnmount();
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var metrics = cx.layout(child, limits, false);
            cx.place(child, 0f, 0f);
            return metrics;
        }
    }

    /// Full-viewport transparent click-outside overlay positioning an anchored popover card.
    @NotNullByDefault
    private static final class PopoverOverlay extends ContainerWidget {
        /// Popover descriptor supplying anchor bounds and placement rules.
        private final ActivePopover popover;
        /// Popover card built once for this overlay instance.
        private final Widget card;

        /// Mounts {@code popover} and closes it when clicking outside the card bounds.
        PopoverOverlay(ActivePopover popover, Runnable onDismiss) {
            this.popover = popover;
            this.card = Objects.requireNonNull(popover.contentFactory().get()).materialize();
            children(card);
            hitTestPolicy(HitTestPolicy.OPAQUE);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN) {
                    onDismiss.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float vw = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 1280f;
            float vh = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 800f;
            var m = cx.layout(card, BoxConstraints.loose(new Size(Math.max(120f, vw - 16f), Math.max(80f, vh - 16f))), false);
            var anchor = popover.anchorBounds();
            float x = 8f;
            float y = 8f;
            switch (popover.placement()) {
                case ABOVE_START -> {
                    x = popover.rtl() ? anchor.maxX() - m.width() : anchor.x();
                    y = anchor.y() - m.height() - 6f;
                    if (y < 8f) y = anchor.maxY() + 6f;
                }
                case BESIDE_RAIL_BOTTOM -> {
                    x = popover.rtl() ? anchor.x() - m.width() - 8f : anchor.maxX() + 8f;
                    y = anchor.maxY() - m.height();
                }
                case LEFT_TOP -> {
                    x = anchor.x() - m.width() - 8f;
                    if (x < 8f) x = anchor.maxX() + 8f;
                    y = anchor.y();
                }
            }
            float clampedX = Math.clamp(x, 8f, Math.max(8f, vw - m.width() - 8f));
            float clampedY = Math.clamp(y, 8f, Math.max(8f, vh - m.height() - 8f));
            cx.place(card, clampedX, clampedY);
            return LayoutMetrics.of(vw, vh);
        }
    }

    /// Modal backdrop filling the entire Stack viewport and centering a floating card.
    @NotNullByDefault
    private static final class FullViewportScrim extends ContainerWidget {
        /// Centered modal card.
        private final Widget card;

        /// Wraps the modal card with a click-outside scrim.
        FullViewportScrim(Widget card, Runnable onDismiss) {
            this.card = card;
            children(card);
            hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            style(s -> s.set(StyleKey.BACKGROUND, Brush.solid(Color.argb8(0xb0070b14))));
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN) {
                    onDismiss.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
        }

        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 1024f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 720f;
            var measured = cx.layout(card, BoxConstraints.loose(new Size(w - 48f, h - 48f)), false);
            cx.place(card, (w - measured.width()) * 0.5f, (h - measured.height()) * 0.5f);
            return LayoutMetrics.of(w, h);
        }
    }

    /// Creates a clickable style sheet setting the pointer cursor.
    static StyleSheet pointerCursor() {
        return StyleSheet.of(s -> s.cursor(org.glavo.oruto.spi.surface.CursorShape.POINTER));
    }
}
