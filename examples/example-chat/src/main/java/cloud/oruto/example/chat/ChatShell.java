package cloud.oruto.example.chat;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.CornerRadii;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.component.BuildContext;
import cloud.oruto.core.component.Component;
import cloud.oruto.core.component.ContainerWidget;
import cloud.oruto.core.component.Show;
import cloud.oruto.core.component.Switch;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.focus.FocusOrigin;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.host.PopupSession;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.HitTestPolicy;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.PhysicalKey;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.widgets.AnchorGravity;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.ImageFit;
import cloud.oruto.core.widgets.ImageWidget;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.ScrollView;
import cloud.oruto.core.widgets.Stack;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.core.widgets.VirtualList;
import cloud.oruto.example.chat.ChatModels.*;
import cloud.oruto.example.common.ExampleAppContext;
import cloud.oruto.example.common.ExampleImageRegistry;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.scene.Shadow;
import cloud.oruto.spi.clipboard.ClipboardCapability;
import cloud.oruto.spi.clipboard.DataTransfer;
import cloud.oruto.spi.dialog.FileDialogRequest;
import cloud.oruto.spi.dialog.FileFilter;
import cloud.oruto.spi.shortcut.GlobalShortcut;
import cloud.oruto.spi.shortcut.GlobalShortcutCapability;
import cloud.oruto.spi.shortcut.GlobalShortcutHandle;
import cloud.oruto.spi.shortcut.ShortcutKey;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.spi.surface.DropAction;
import cloud.oruto.spi.surface.DropEffect;
import cloud.oruto.spi.surface.HostDropEvent;
import cloud.oruto.spi.surface.PopupAnchor;
import cloud.oruto.spi.surface.PopupFlipRule;
import cloud.oruto.spi.surface.TitlebarCapability;
import cloud.oruto.text.TextOverflow;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.ContextMenu;
import cloud.oruto.widgets.Dialog;
import cloud.oruto.widgets.MenuItem;
import cloud.oruto.widgets.SearchField;
import cloud.oruto.widgets.SplitOrientation;
import cloud.oruto.widgets.SplitPane;
import cloud.oruto.widgets.SplitPaneItem;
import cloud.oruto.widgets.TabItem;
import cloud.oruto.widgets.Tabs;
import cloud.oruto.widgets.TextField;
import cloud.oruto.widgets.Titlebar;
import cloud.oruto.widgets.ToastHost;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.editor.PieceTableDocument;
import cloud.oruto.widgets.editor.TextEditor;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.ThemeAppearance;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Main QQ/Telegram-inspired multi-pane desktop messenger shell for `examples/example-chat`.
@NotNullByDefault
final class ChatShell implements AutoCloseable {
    /// Curated emoji palette displayed inside the Emoji & Stickers popover.
    private static final @Unmodifiable List<String> EMOJIS = List.of(
            "😀", "😂", "🥹", "😍", "🤩", "😎",
            "🤔", "😅", "🙌", "👏", "👍", "🔥",
            "🎉", "🚀", "✨", "💡", "❤️", "💯",
            "☕", "🍕", "⚡", "🛠️", "📷", "🎨",
            "📌", "📎", "✅", "👀", "🤝", "🙏",
            "🎯", "🐛", "🧪", "📦", "🌟", "💬");

    /// Shared application context.
    private final ExampleAppContext ctx;
    /// Reactive conversation and message state store.
    private final ChatStore store;
    /// Pre-registered stickers and sample media assets.
    private final ChatAssets.Bundle assets;
    /// Fullscreen screenshot capture, annotation, and pin coordinator.
    private final ScreenshotOverlay screenshot;
    /// Scheduler driving simulated contact typing indicators and replies.
    private final ScheduledExecutorService replyTimer = Executors.newSingleThreadScheduledExecutor(r -> {
        var t = new Thread(r, "oruto-chat-replies");
        t.setDaemon(true);
        return t;
    });
    /// Composer text buffer retained across conversation switches.
    private final PieceTableDocument composerDoc = new PieceTableDocument("");
    /// Active composer editor control.
    private @Nullable TextEditor composerEditor;
    /// Active emoji/sticker popover session.
    private @Nullable PopupSession emojiPopup;
    /// Active OS global capture shortcut handle when toggled on.
    private @Nullable GlobalShortcutHandle hotkey;
    /// Draft text bound to the Edit Announcement dialog input.
    private final Signal<String> announcementDraft = Signal.of("");
    /// Edit Announcement dialog reference.
    private @Nullable Dialog announcementDialog;
    /// Whether this shell has started shutting down.
    private volatile boolean closed;

    /// Constructs the chat shell over initialized host services and seeded assets.
    ChatShell(ExampleAppContext ctx, ChatStore store, ChatAssets.Bundle assets) {
        this.ctx = ctx;
        this.store = store;
        this.assets = assets;
        this.screenshot = new ScreenshotOverlay(ctx, this::deliverScreenshot, store::notifySuccess);
    }

    /// Builds the complete root widget tree wrapped in `ToastHost` and modal overlays.
    Widget buildRoot() {
        ctx.session().setDropHandler(this::handleDrop);
        var announcementInput = TextField.controlled(announcementDraft, announcementDraft::set)
                .placeholder("Write a pinned notice for group members...");
        var dialog = Dialog.of("Edit Group Announcement",
                Box.create().width(420f).child(announcementInput))
                .actions("Save", "Cancel")
                .onConfirm(() -> store.updateAnnouncement(announcementDraft.peek()));
        announcementDialog = dialog;

        var titlebar = buildTitlebar();
        var body = Flex.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                buildNavRail(),
                divider(true),
                FlexItem.grow(1).applyTo(SplitPane.of(SplitOrientation.HORIZONTAL, List.of(
                        SplitPaneItem.of(buildConversationSidebar()).minExtent(236f).maxExtent(340f),
                        SplitPaneItem.of(buildWorkspaceAndDrawer()).minExtent(480f))).ratio(0.24f)));

        var mainLayout = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                titlebar,
                FlexItem.grow(1).applyTo(body));
        var canvas = Box.create().child(mainLayout);
        canvas.style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(canvas.environment()).palette().canvas())));

        var root = Stack.create().children(canvas, buildLightbox(), dialog);
        root.onKey(EventPhase.CAPTURING, cx -> {
            if (cx.event().action() != KeyAction.DOWN) return;
            if (cx.event().physicalKey() == PhysicalKey.ESCAPE && store.lightboxImage().peek() != null) {
                store.closeLightbox();
                cx.preventDefault();
                cx.stopPropagation();
            }
        });
        return ToastHost.of(store.toasts(), root);
    }

    /// Builds the merged window titlebar with brand emblem, quick screenshot button, theme toggle, and backend badge.
    private Widget buildTitlebar() {
        var emblem = new VectorIconBox(ChatIcons.Icon.BRAND, 22f, Color.WHITE);
        var title = text("Oruto Chat", 13.5f, 700, false).maxLines(1);
        var statusPill = positiveBadge(() -> "Online");
        var leading = Row.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(emblem, title, statusPill);

        var captureBtn = ActionButton.of("Screenshot", () -> screenshot.startCapture(store.hideWindowOnCapture().peek()))
                .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE);
        var themeBtn = new IconButton(() -> ctx.theme().get().appearance() == ThemeAppearance.DARK
                ? ChatIcons.Icon.SUN : ChatIcons.Icon.MOON,
                () -> false, "Toggle theme", ctx::toggleTheme);
        var backendPill = badge(ctx::activeBackendLabel, null, null);
        var trailing = Row.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(captureBtn, themeBtn, backendPill);

        @Nullable var cap = ctx.window().queryCapability(TitlebarCapability.class);
        if (cap != null) {
            return Titlebar.of("").bind(cap).leading(leading).trailing(trailing)
                    .onClose(ctx.host().eventLoop()::requestExit);
        }
        var bar = Box.create();
        bar.style(s -> s.paddingInline(12f).paddingBlock(8f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(bar.environment()).palette().surface())));
        bar.child(Row.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(leading, FlexItem.grow(1).applyTo(Box.create()), trailing));
        return Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(bar, divider(false));
    }

    /// Builds the compact 56px Telegram-style left navigation rail.
    private Widget buildNavRail() {
        var selfAvatar = new DynamicAvatar(34f, ChatStore.SELF_INITIALS,
                Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), PresenceStatus.ONLINE, true);
        var allBtn = railFilterButton(NavFilter.ALL, ChatIcons.Icon.MESSAGES, "All chats");
        var groupsBtn = railFilterButton(NavFilter.GROUPS, ChatIcons.Icon.GROUPS, "Groups");
        var directBtn = railFilterButton(NavFilter.DIRECT, ChatIcons.Icon.CONTACTS, "Direct messages");
        var unreadDot = Show.when(() -> store.totalUnreadCount().get() > 0, () -> {
            var pill = Box.create().style(s -> s.rounded(999f).paddingInline(5f).paddingBlock(1f)
                    .set(StyleKey.BACKGROUND, Brush.solid(Color.argb8(0xffe5484d))))
                    .child(TextWidget.bind(() -> Integer.toString(store.totalUnreadCount().get()))
                            .maxLines(1).style(s -> s.fontSize(10f).fontWeight(700).foreground(Color.WHITE)));
            return pill;
        });

        var shotBtn = new IconButton(() -> ChatIcons.Icon.SCREENSHOT, () -> false,
                "Take screenshot", () -> screenshot.startCapture(store.hideWindowOnCapture().peek()));
        var themeBtn = new IconButton(() -> ctx.theme().get().appearance() == ThemeAppearance.DARK
                ? ChatIcons.Icon.SUN : ChatIcons.Icon.MOON,
                () -> false, "Toggle theme", ctx::toggleTheme);

        var rail = Box.create().width(58f).child(
                Column.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        selfAvatar,
                        unreadDot,
                        divider(false),
                        allBtn,
                        groupsBtn,
                        directBtn,
                        divider(false),
                        shotBtn,
                        FlexItem.grow(1).applyTo(Box.create()),
                        themeBtn));
        rail.style(s -> s.paddingBlock(12f).paddingInline(6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(rail.environment()).palette().surfaceSubtle())));
        return rail;
    }

    /// Creates one filter icon button reflecting active navigation rail selection.
    private Widget railFilterButton(NavFilter filter, ChatIcons.Icon icon, String name) {
        return new IconButton(() -> icon, () -> store.navFilter().get() == filter,
                name, () -> store.navFilter().set(filter));
    }

    /// Builds the searchable conversation sidebar with pinned-first virtualized rows.
    private Widget buildConversationSidebar() {
        var filterLabel = badge(() -> switch (store.navFilter().get()) {
            case ALL -> "All";
            case GROUPS -> "Groups";
            case DIRECT -> "Direct";
        }, null, null);
        var header = Row.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                text("Chats", 15f, 700, false),
                FlexItem.grow(1).applyTo(Box.create()),
                filterLabel);

        var search = SearchField.controlled(store.searchQuery(), store.searchQuery()::set)
                .placeholder("Search chats...").size(ControlSize.S);

        var list = new VirtualList<>(store.filteredConversations(), Conversation::id,
                (item, index) -> buildConversationRow(item), 68f, 136f, 20, AnchorGravity.START);

        var top = Box.create().style(s -> s.paddingInline(12f).paddingBlock(12f)).child(
                Column.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(header, search));
        var panel = Box.create().child(
                Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        top,
                        divider(false),
                        FlexItem.grow(1).applyTo(Box.create().style(s -> s.paddingInline(6f).paddingBlock(6f)).child(list))));
        panel.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(panel.environment()).palette().surface())));
        return panel;
    }

    /// Builds one recyclable conversation list row with unread pill and context menu.
    private Widget buildConversationRow(ReadableSignal<Conversation> item) {
        var avatar = new BoundConversationAvatar(item, 40f);
        var title = TextWidget.bind(() -> item.get().title())
                .maxLines(1).overflow(TextOverflow.ELLIPSIS).selectable(false);
        title.style(s -> s.fontSize(13f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(title.environment()).palette().textPrimary()));
        var time = boundText(() -> item.get().lastTime(), 10.5f, 400, true).maxLines(1);
        var flags = boundText(() -> {
            var c = item.get();
            if (c.pinned() && c.muted()) return "PIN · MUTE";
            if (c.pinned()) return "PIN";
            if (c.muted()) return "MUTE";
            return "";
        }, 9.5f, 700, true).maxLines(1);

        var preview = TextWidget.bind(() -> {
            var c = item.get();
            return store.typingByConversation().get().contains(c.id()) ? "typing..." : c.previewText();
        }).maxLines(1).overflow(TextOverflow.ELLIPSIS).selectable(false);
        preview.style(s -> s.fontSize(11.5f)
                .bind(StyleKey.FOREGROUND, () -> {
                    var p = Theme.from(preview.environment()).palette();
                    return store.typingByConversation().get().contains(item.get().id()) ? p.accent() : p.textSecondary();
                }));

        var unread = Show.when(() -> item.get().unreadCount() > 0, () -> {
            var pill = Box.create().style(s -> s.rounded(999f).paddingInline(6f).paddingBlock(1f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(item.get().muted()
                            ? Theme.from(preview.environment()).palette().borderStrong()
                            : Color.argb8(0xffe5484d))))
                    .child(TextWidget.bind(() -> Integer.toString(item.get().unreadCount()))
                            .maxLines(1).style(s -> s.fontSize(10f).fontWeight(700).foreground(Color.WHITE)));
            return pill;
        });

        var rowContent = Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                avatar,
                FlexItem.grow(1).applyTo(Column.create().gap(3f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        Row.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexItem.grow(1).applyTo(title), time),
                        Row.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexItem.grow(1).applyTo(preview), flags, unread))));

        var card = Box.create().child(rowContent);
        card.style(s -> s.rounded(8f).paddingInline(8f).paddingBlock(8f).cursor(CursorShape.POINTER)
                .bind(StyleKey.BACKGROUND, () -> {
                    var p = Theme.from(card.environment()).palette();
                    boolean active = store.selectedConversationId().get().equals(item.get().id());
                    return Brush.solid(active ? p.selectionFill() : Color.TRANSPARENT);
                })
                .pseudo(PseudoState.HOVERED, h -> h.bind(StyleKey.BACKGROUND, () -> {
                    var p = Theme.from(card.environment()).palette();
                    boolean active = store.selectedConversationId().get().equals(item.get().id());
                    return Brush.solid(active ? p.selectionFill() : p.surfaceHover());
                })));

        var clickable = new ClickBox(card, () -> store.selectConversation(item.peek().id()));
        var menuItems = List.of(
                MenuItem.of("Pin / Unpin", () -> store.togglePin(item.peek().id())),
                MenuItem.of("Mute / Unmute", () -> store.toggleMute(item.peek().id())),
                MenuItem.of("Mark as Unread", () -> store.markUnread(item.peek().id())));
        return Box.create().style(s -> s.paddingBlock(2f)).child(new ContextMenu(clickable, menuItems));
    }

    /// Builds the central chat workspace paired with the collapsible right info drawer.
    private Widget buildWorkspaceAndDrawer() {
        var workspace = Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                buildChatHeader(),
                divider(false),
                buildAnnouncementBanner(),
                Show.when(() -> store.messageSearchOpen().get(), this::buildMessageSearchBar),
                FlexItem.grow(1).applyTo(buildTimeline()),
                divider(false),
                buildComposerDock());

        var chatArea = Box.create().child(workspace);
        chatArea.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(chatArea.environment()).palette().canvas())));

        var drawer = Show.when(() -> store.rightPanelOpen().get(), () ->
                Flex.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(divider(true), buildInfoDrawer()));

        return Flex.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(FlexItem.grow(1).applyTo(chatArea), drawer);
    }

    /// Builds the top header bar inside the active chat workspace.
    private Widget buildChatHeader() {
        var avatar = new BoundConversationAvatar(store.activeConversation(), 34f);
        var title = boundText(() -> store.activeConversation().get().title(), 14.5f, 700, false).maxLines(1);
        var subtitle = TextWidget.bind(() -> {
            var c = store.activeConversation().get();
            return store.typingByConversation().get().contains(c.id()) ? "typing..." : c.subtitle();
        }).maxLines(1).selectable(false);
        subtitle.style(s -> s.fontSize(11.5f)
                .bind(StyleKey.FOREGROUND, () -> {
                    var p = Theme.from(subtitle.environment()).palette();
                    return store.typingByConversation().get().contains(store.activeConversation().get().id())
                            ? p.accent() : p.textSecondary();
                }));

        var searchToggle = new IconButton(() -> ChatIcons.Icon.SEARCH,
                () -> store.messageSearchOpen().get(), "Search messages",
                () -> {
                    boolean next = !store.messageSearchOpen().peek();
                    store.messageSearchOpen().set(next);
                    if (!next) store.messageSearchQuery().set("");
                });
        var drawerToggle = new IconButton(() -> ChatIcons.Icon.PANEL,
                () -> store.rightPanelOpen().get(), "Toggle info drawer",
                () -> store.rightPanelOpen().set(!store.rightPanelOpen().peek()));

        var header = Box.create().child(
                Row.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        avatar,
                        FlexItem.grow(1).applyTo(Column.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                                .children(title, subtitle)),
                        searchToggle,
                        drawerToggle));
        header.style(s -> s.paddingInline(16f).paddingBlock(10f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(header.environment()).palette().surface())));
        return header;
    }

    /// Builds the dismissible pinned announcement banner displayed above group chat timelines.
    private Widget buildAnnouncementBanner() {
        return Show.when(() -> {
            var c = store.activeConversation().get();
            return c.kind() == ConversationKind.GROUP && c.announcement() != null
                    && !store.dismissedAnnouncements().get().contains(c.id());
        }, () -> {
            var icon = new VectorIconBox(ChatIcons.Icon.ANNOUNCEMENT, 15f, null);
            var label = TextWidget.bind(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? "" : a.text();
            }).maxLines(1).overflow(TextOverflow.ELLIPSIS).selectable(false);
            label.style(s -> s.fontSize(12f).fontWeight(500)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(label.environment()).palette().textPrimary()));

            var editBtn = ActionButton.of("Edit", this::openAnnouncementDialog)
                    .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.QUIET);
            var dismissBtn = new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                    "Dismiss announcement", () -> store.dismissAnnouncement(store.activeConversation().peek().id()));

            var strip = Box.create().child(
                    Row.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                            icon, FlexItem.grow(1).applyTo(label), editBtn, dismissBtn));
            strip.style(s -> s.paddingInline(14f).paddingBlock(6f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(strip.environment()).palette().selectionFill())));
            return Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(strip, divider(false));
        });
    }

    /// Builds the collapsible inline search strip filtering messages in the active conversation.
    private Widget buildMessageSearchBar() {
        var field = SearchField.controlled(store.messageSearchQuery(), store.messageSearchQuery()::set)
                .placeholder("Filter messages in this conversation...").size(ControlSize.S);
        var closeBtn = new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                "Close message search", () -> {
                    store.messageSearchOpen().set(false);
                    store.messageSearchQuery().set("");
                });
        var bar = Box.create().child(Row.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(field), closeBtn));
        bar.style(s -> s.paddingInline(14f).paddingBlock(6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(bar.environment()).palette().surfaceSubtle())));
        return Column.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(bar, divider(false));
    }

    /// Builds the bottom-anchored virtualized chat message timeline.
    private Widget buildTimeline() {
        var list = new VirtualList<>(store.visibleMessages(), ChatMessage::id,
                (item, index) -> buildMessageRow(item), 86f, 220f, 24, AnchorGravity.END);
        return Box.create().style(s -> s.paddingInline(14f).paddingBlock(6f)).child(list);
    }

    /// Builds a single message slot switching cleanly across system notices, incoming bubbles, and outgoing bubbles.
    private Widget buildMessageRow(ReadableSignal<ChatMessage> item) {
        return Switch.of(Signal.computed(() -> item.get().kind() == MessageKind.SYSTEM), isSystem -> {
            if (isSystem) {
                var pill = Box.create().child(boundText(() -> item.get().text(), 11f, 500, true).maxLines(1));
                pill.style(s -> s.rounded(999f).paddingInline(12f).paddingBlock(4f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(pill.environment()).palette().surfaceSubtle())));
                return Box.create().style(s -> s.paddingBlock(6f)).child(
                        Row.create().mainAxisAlignment(cloud.oruto.core.widgets.MainAxisAlignment.CENTER).children(pill));
            }
            return buildChatBubbleRow(item);
        });
    }

    /// Builds an incoming or outgoing chat bubble with optional quote, image preview, sticker, and context menu.
    private Widget buildChatBubbleRow(ReadableSignal<ChatMessage> item) {
        return Switch.of(Signal.computed(() -> item.get().outgoing()), outgoing -> {
            var avatar = new BoundMessageAvatar(item, 32f);
            var senderName = boundText(() -> item.get().senderName(), 11.5f, 600, true).maxLines(1);
            var roleTag = Show.when(() -> !outgoing && !item.get().senderRole().name().equals("MEMBER"), () ->
                    accentBadge(() -> switch (item.get().senderRole()) {
                        case OWNER -> "Owner";
                        case ADMIN -> "Admin";
                        case BOT -> "Bot";
                        case MEMBER -> "";
                    }));

            var headerLine = Row.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(outgoing ? boundText(() -> item.get().timestamp(), 10.5f, 400, true) : senderName,
                            roleTag,
                            outgoing ? text("You", 11.5f, 600, true) : boundText(() -> item.get().timestamp(), 10.5f, 400, true));

            var body = Switch.of(Signal.computed(() -> item.get().kind()), kind -> switch (kind) {
                case STICKER -> buildStickerBody(item);
                case IMAGE -> buildImageBody(item, outgoing);
                default -> buildTextBody(item, outgoing);
            });

            var content = Column.create().gap(4f)
                    .crossAxisAlignment(outgoing ? CrossAxisAlignment.END : CrossAxisAlignment.START)
                    .children(headerLine, body);

            var row = outgoing
                    ? Row.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.START).children(
                            FlexItem.grow(1).applyTo(Box.create()), content, avatar)
                    : Row.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.START).children(
                            avatar, content, FlexItem.grow(1).applyTo(Box.create()));

            var actions = new ArrayList<MenuItem>();
            actions.add(MenuItem.of("Reply", () -> {
                store.setReplyTarget(item.peek());
                focusComposer();
            }));
            actions.add(MenuItem.of("Copy Text", () -> copyMessageText(item.peek())));
            if (item.peek().kind() == MessageKind.IMAGE && item.peek().imageId() != null) {
                actions.add(MenuItem.of("Pin to Desktop", () -> {
                    var msg = item.peek();
                    if (msg.imageId() != null) {
                        screenshot.pinImage(msg.imageId(), msg.imageWidth(), msg.imageHeight(), msg.imageLabel());
                    }
                }));
            }
            if (outgoing) {
                actions.add(MenuItem.separator());
                actions.add(MenuItem.of("Recall", () -> store.recallMessage(item.peek().id())));
            }
            return Box.create().style(s -> s.paddingBlock(4f)).child(new ContextMenu(row, actions));
        });
    }

    /// Renders a text bubble with optional quoted reply block.
    private Widget buildTextBody(ReadableSignal<ChatMessage> item, boolean outgoing) {
        var textNode = TextWidget.bind(() -> item.get().text()).selectable(true);
        textNode.style(s -> s.fontSize(13f)
                .bind(StyleKey.FOREGROUND, () -> outgoing
                        ? outgoingBubbleFg(Theme.from(textNode.environment()))
                        : Theme.from(textNode.environment()).palette().textPrimary()));

        var quote = Show.when(() -> item.get().replyTo() != null, () -> {
            var qBar = Box.create().size(3f, 28f).style(s -> s.rounded(2f)
                    .bind(StyleKey.BACKGROUND, () -> {
                        var t = Theme.from(textNode.environment());
                        return Brush.solid(outgoing
                                ? withAlpha(outgoingBubbleFg(t), 0.72f)
                                : t.palette().accent());
                    }));
            var qAuthor = TextWidget.bind(() -> {
                @Nullable var ref = item.get().replyTo();
                return ref == null ? "" : ref.senderName();
            }).maxLines(1).style(s -> s.fontSize(10.5f).fontWeight(700)
                    .bind(StyleKey.FOREGROUND, () -> {
                        var t = Theme.from(textNode.environment());
                        return outgoing ? outgoingBubbleFg(t) : t.palette().accent();
                    }));
            var qText = TextWidget.bind(() -> {
                @Nullable var ref = item.get().replyTo();
                return ref == null ? "" : ref.preview();
            }).maxLines(1).overflow(TextOverflow.ELLIPSIS).style(s -> s.fontSize(11f)
                    .bind(StyleKey.FOREGROUND, () -> {
                        var t = Theme.from(textNode.environment());
                        return outgoing
                                ? withAlpha(outgoingBubbleFg(t), 0.88f)
                                : t.palette().textSecondary();
                    }));
            var qBox = Box.create().style(s -> s.rounded(6f).paddingInline(8f).paddingBlock(5f)
                    .bind(StyleKey.BACKGROUND, () -> {
                        var t = Theme.from(textNode.environment());
                        if (!outgoing) return Brush.solid(t.palette().surfaceSubtle());
                        return Brush.solid(t.appearance() == ThemeAppearance.HIGH_CONTRAST
                                ? Color.argb8(0x22000000) : Color.argb8(0x2e0b1f4d));
                    }))
                    .child(Row.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                            .children(qBar, Column.create().gap(1f).children(qAuthor, qText)));
            return qBox;
        });

        var bubble = Box.create().child(
                Box.create().width(420f).style(s -> s.paddingInline(12f).paddingBlock(9f))
                        .child(Column.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(quote, textNode)));
        bubble.style(s -> s.rounded(12f).borderWidth(outgoing ? 0f : 1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(outgoing
                        ? outgoingBubbleBg(Theme.from(bubble.environment()))
                        : Theme.from(bubble.environment()).palette().surface()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(bubble.environment()).palette().borderSubtle()));
        return bubble;
    }

    /// Renders a clickable rounded image attachment with optional caption.
    private Widget buildImageBody(ReadableSignal<ChatMessage> item, boolean outgoing) {
        var msg = item.peek();
        int srcW = Math.max(1, msg.imageWidth());
        int srcH = Math.max(1, msg.imageHeight());
        float maxW = 280f;
        float maxH = 170f;
        float ratio = Math.min(1f, Math.min(maxW / srcW, maxH / srcH));
        float w = Math.max(120f, Math.round(srcW * ratio));
        float h = Math.max(80f, Math.round(srcH * ratio));
        var image = ImageWidget.of(Objects.requireNonNull(msg.imageId()), new Size(srcW, srcH)).fit(ImageFit.CONTAIN);
        var imageFrame = Box.create().size(w, h).clipContent(true)
                .style(s -> s.rounded(10f).cursor(CursorShape.POINTER))
                .child(image);
        var clickable = new ClickBox(imageFrame, () -> store.openLightbox(item.peek()));

        var caption = Show.when(() -> !item.get().text().isBlank(), () ->
                TextWidget.bind(() -> item.get().text()).style(s -> s.fontSize(12.5f)
                        .bind(StyleKey.FOREGROUND, () -> outgoing
                                ? outgoingBubbleFg(Theme.from(imageFrame.environment()))
                                : Theme.from(imageFrame.environment()).palette().textPrimary())));

        var bubble = Box.create().child(
                Column.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.START).children(caption, clickable));
        bubble.style(s -> s.rounded(12f).paddingInline(8f).paddingBlock(8f).borderWidth(outgoing ? 0f : 1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(outgoing
                        ? outgoingBubbleBg(Theme.from(bubble.environment()))
                        : Theme.from(bubble.environment()).palette().surface()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(bubble.environment()).palette().borderSubtle()));
        return bubble;
    }

    /// Renders a frameless 108x108 procedural sticker.
    private Widget buildStickerBody(ReadableSignal<ChatMessage> item) {
        var msg = item.peek();
        int srcW = Math.max(1, msg.imageWidth());
        int srcH = Math.max(1, msg.imageHeight());
        return Box.create().size(108f, 108f).clipContent(true)
                .child(ImageWidget.of(Objects.requireNonNull(msg.imageId()), new Size(srcW, srcH)).fit(ImageFit.CONTAIN));
    }

    /// Builds the bottom composer dock with reply bar, attachment thumbnails, toolbar, editor, and send action.
    private Widget buildComposerDock() {
        var replyBar = Show.when(() -> store.replyTarget().get() != null, () -> {
            var label = TextWidget.bind(() -> {
                @Nullable var ref = store.replyTarget().get();
                return ref == null ? "" : "Replying to " + ref.senderName() + ": " + ref.preview();
            }).maxLines(1).overflow(TextOverflow.ELLIPSIS);
            label.style(s -> s.fontSize(11.5f)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(label.environment()).palette().textSecondary()));
            var cancel = new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false, "Cancel reply", store::cancelReply);
            var bar = Box.create().style(s -> s.rounded(8f).paddingInline(10f).paddingBlock(5f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(barEnv(label)).palette().surfaceSubtle())))
                    .child(Row.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                            .children(FlexItem.grow(1).applyTo(label), cancel));
            return bar;
        });

        var attachmentStrip = Show.when(() -> !store.pendingAttachments().get().isEmpty(), () ->
                Switch.of(store.pendingAttachments(), list -> {
                    var chips = new ArrayList<Widget>(list.size());
                    for (var att : list) {
                        var thumb = Box.create().size(42f, 42f).clipContent(true).style(s -> s.rounded(6f))
                                .child(ImageWidget.of(att.imageId(),
                                        new Size(Math.max(1, att.width()), Math.max(1, att.height()))).fit(ImageFit.COVER));
                        var name = text(att.label(), 11.5f, 500, false).maxLines(1);
                        var remove = new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                                "Remove attachment", () -> store.removeAttachment(att.id()));
                        var chip = Box.create().style(s -> s.rounded(8f).paddingInline(6f).paddingBlock(4f).borderWidth(1f)
                                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(name.environment()).palette().surfaceSubtle()))
                                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(name.environment()).palette().borderSubtle()))
                                .child(Row.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                        .children(thumb, name, remove));
                        chips.add(chip);
                    }
                    return ScrollView.of(Row.create().gap(8f).children(chips.toArray(Widget[]::new))).fitHeight(true);
                }));

        var emojiHolder = new Widget[1];
        var emojiBtn = ActionButton.of("Emoji", () -> {
            if (emojiHolder[0] != null) openEmojiPopup(emojiHolder[0]);
        }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET);
        emojiHolder[0] = emojiBtn;

        var imageBtn = ActionButton.of("Image", this::chooseImageFile)
                .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET);
        var pasteBtn = ActionButton.of("Paste Image", this::pasteImageFromClipboard)
                .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET);
        var shotBtn = ActionButton.of("Screenshot", () -> screenshot.startCapture(store.hideWindowOnCapture().peek()))
                .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE);
        var hideToggle = ToggleSwitch.controlled("Hide on capture", store.hideWindowOnCapture(), store.hideWindowOnCapture()::set);
        var hotkeyBtn = ActionButton.of("", this::toggleGlobalHotkey)
                .bindLabel(() -> store.globalShortcutActive().get() ? "Ctrl+Alt+A: On" : "Hotkey: Off")
                .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET);

        var toolbar = Row.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                emojiBtn, imageBtn, pasteBtn, shotBtn,
                FlexItem.grow(1).applyTo(Box.create()),
                hideToggle, hotkeyBtn);

        var editor = new TextEditor(composerDoc).showLineNumbers(false);
        composerEditor = editor;
        editor.onKey(EventPhase.CAPTURING, cx -> {
            var e = cx.event();
            if (e.action() != KeyAction.DOWN) return;
            int mods = e.modifiersMask();
            boolean shift = (mods & 1) != 0;
            boolean ctrlOrMeta = (mods & (2 | 8)) != 0;
            if (e.physicalKey() == PhysicalKey.ENTER && !shift && !ctrlOrMeta && !editor.hasPreedit()) {
                submitComposer();
                cx.preventDefault();
                cx.stopPropagation();
            } else if (e.physicalKey() == PhysicalKey.V && ctrlOrMeta && !editor.hasPreedit()) {
                if (tryAttachClipboardImage()) {
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            }
        });
        var editorBox = Box.create().height(56f).child(editor);
        editorBox.style(s -> s.rounded(8f).borderWidth(1f).paddingInline(6f).paddingBlock(4f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(editorBox.environment()).palette().canvas()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(editorBox.environment()).palette().border()));

        var hint = text("Enter to send · Shift+Enter for newline · Drop images anywhere", 11f, 400, true).maxLines(1);
        var sendBtn = ActionButton.of("Send", this::submitComposer)
                .size(ControlSize.M).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);
        var footer = Row.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                hint, FlexItem.grow(1).applyTo(Box.create()), sendBtn);

        var dock = Box.create().child(
                Column.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(replyBar, attachmentStrip, toolbar, editorBox, footer));
        dock.style(s -> s.paddingInline(14f).paddingBlock(10f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(dock.environment()).palette().surface())));
        return dock;
    }

    /// Builds the right-hand group/contact inspector drawer showing profile, announcement, shared media, and members.
    private Widget buildInfoDrawer() {
        var profile = Column.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                new BoundConversationAvatar(store.activeConversation(), 54f),
                boundText(() -> store.activeConversation().get().title(), 14f, 700, false).maxLines(1),
                boundText(() -> store.activeConversation().get().subtitle(), 11.5f, 400, true).maxLines(1));

        var announcementCard = Show.when(() -> store.activeConversation().get().kind() == ConversationKind.GROUP, () -> {
            var body = boundText(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? "No group announcement yet." : a.text();
            }, 12f, 400, false).maxLines(5);
            var meta = boundText(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? "" : a.authorName() + " · " + a.updatedAt();
            }, 10.5f, 400, true).maxLines(1);
            var card = Box.create().child(Column.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                    Row.create().crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                            text("Announcement", 12f, 700, false),
                            FlexItem.grow(1).applyTo(Box.create()),
                            ActionButton.of("Edit", this::openAnnouncementDialog)
                                    .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.QUIET)),
                    body,
                    meta));
            card.style(s -> s.rounded(10f).paddingInline(10f).paddingBlock(10f).borderWidth(1f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(card.environment()).palette().surfaceSubtle()))
                    .bind(StyleKey.BORDER_COLOR, () -> Theme.from(card.environment()).palette().borderSubtle()));
            return card;
        });

        var mediaSection = Show.when(() -> !store.sharedMediaMessages().get().isEmpty(), () ->
                Switch.of(store.sharedMediaMessages(), media -> {
                    var thumbs = new ArrayList<Widget>();
                    int limit = Math.min(media.size(), 6);
                    for (int i = 0; i < limit; i++) {
                        var msg = media.get(media.size() - 1 - i);
                        var id = Objects.requireNonNull(msg.imageId());
                        var tile = Box.create().size(68f, 48f).clipContent(true)
                                .style(s -> s.rounded(6f).cursor(CursorShape.POINTER))
                                .child(ImageWidget.of(id,
                                        new Size(Math.max(1, msg.imageWidth()), Math.max(1, msg.imageHeight()))).fit(ImageFit.COVER));
                        thumbs.add(new ClickBox(tile, () -> store.openLightbox(msg)));
                    }
                    return Column.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                            text("Shared Media (" + media.size() + ")", 12f, 700, false),
                            Row.create().gap(6f).children(thumbs.toArray(Widget[]::new)));
                }));

        var membersHeader = Row.create().crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                boundText(() -> {
                    var members = store.activeConversation().get().members();
                    long online = members.stream().filter(m -> m.status() == PresenceStatus.ONLINE).count();
                    return "Members (" + members.size() + " · " + online + " online)";
                }, 12f, 700, false).maxLines(1));
        var memberSearch = SearchField.controlled(store.memberSearchQuery(), store.memberSearchQuery()::set)
                .placeholder("Search members...").size(ControlSize.S);
        var memberList = new VirtualList<>(store.filteredMembers(), Member::id,
                (item, index) -> buildMemberRow(item), 46f, 92f, 20, AnchorGravity.START);

        var drawer = Box.create().width(256f).child(
                Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        profile,
                        divider(false),
                        announcementCard,
                        mediaSection,
                        divider(false),
                        membersHeader,
                        memberSearch,
                        FlexItem.grow(1).applyTo(memberList)));
        drawer.style(s -> s.paddingInline(12f).paddingBlock(14f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(drawer.environment()).palette().surface())));
        return drawer;
    }

    /// Builds one group member row supporting click-to-mention and right-click context actions.
    private Widget buildMemberRow(ReadableSignal<Member> item) {
        var avatar = new BoundMemberAvatar(item, 30f);
        var name = boundText(() -> item.get().name(), 12.5f, 600, false).maxLines(1);
        var title = boundText(() -> item.get().title(), 10.5f, 400, true).maxLines(1);
        var role = Show.when(() -> item.get().role() != MemberRole.MEMBER, () ->
                accentBadge(() -> item.get().roleBadge()));
        var row = Box.create().style(s -> s.rounded(7f).paddingInline(6f).paddingBlock(5f).cursor(CursorShape.POINTER)
                .pseudo(PseudoState.HOVERED, h -> h.bind(StyleKey.BACKGROUND,
                        () -> Brush.solid(Theme.from(name.environment()).palette().surfaceHover()))))
                .child(Row.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        avatar,
                        FlexItem.grow(1).applyTo(Column.create().gap(1f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                                .children(Row.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                        .children(FlexItem.grow(1).applyTo(name), role), title))));
        var clickable = new ClickBox(row, () -> insertText("@" + item.peek().name() + " "));
        return new ContextMenu(clickable, List.of(
                MenuItem.of("Mention", () -> insertText("@" + item.peek().name() + " ")),
                MenuItem.of("Direct Message", () -> {
                    String id = item.peek().id();
                    if (id.equals("maya") || id.equals("devon")) store.selectConversation(id);
                    else store.notifyInfo("Started local thread note for " + item.peek().name());
                })));
    }

    /// Builds the full-window image lightbox overlay with copy, pin, save, and close controls.
    private Widget buildLightbox() {
        return Show.when(() -> store.lightboxImage().get() != null, () -> {
            var img = Objects.requireNonNull(store.lightboxImage().peek());
            float maxW = 780f;
            float maxH = 520f;
            float ratio = Math.min(1f, Math.min(maxW / Math.max(1, img.width()), maxH / Math.max(1, img.height())));
            float w = Math.max(240f, Math.round(img.width() * ratio));
            float h = Math.max(180f, Math.round(img.height() * ratio));
            var preview = Box.create().size(w, h).clipContent(true).style(s -> s.rounded(10f))
                    .child(ImageWidget.of(img.imageId(),
                            new Size(Math.max(1, img.width()), Math.max(1, img.height()))).fit(ImageFit.CONTAIN));
            var header = Row.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                    text(img.label() + "  (" + img.width() + " × " + img.height() + ")", 13f, 600, false),
                    FlexItem.grow(1).applyTo(Box.create()),
                    ActionButton.of("Copy", () -> copyImage(img.imageId()))
                            .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of("Pin", () -> {
                        screenshot.pinImage(img.imageId(), img.width(), img.height(), img.label());
                        store.closeLightbox();
                    }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of("Save PNG", () -> saveLightboxImage(img))
                            .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of("Close", store::closeLightbox)
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL));
            var card = Box.create().style(s -> s.rounded(14f).paddingInline(16f).paddingBlock(14f)
                    .set(StyleKey.SHADOW, Shadow.outer(0f, 16f, 40f, -4f, Color.argb8(0x66000000)))
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(preview.environment()).palette().surfaceElevated())))
                    .child(Column.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(header, preview));
            return new FullViewportScrim(card, store::closeLightbox);
        });
    }

    /// Opens the Emoji & Stickers popover anchored above the Emoji button.
    private void openEmojiPopup(Widget anchorWidget) {
        dismissEmojiPopup();
        @Nullable var hits = ctx.session().runtime().lastHitTestSnapshot();
        @Nullable var entry = hits == null ? null : hits.entry(anchorWidget, null);
        var bounds = entry != null ? entry.worldBounds()
                : Objects.requireNonNull(anchorWidget.layoutGeometry()).snappedLogicalBounds();
        var anchor = new PopupAnchor(bounds, new Point(0, -6), PopupFlipRule.FLIP_BOTH);

        var emojiRows = new ArrayList<Widget>();
        for (int r = 0; r < EMOJIS.size(); r += 6) {
            var cells = new ArrayList<Widget>();
            for (int c = 0; c < 6 && r + c < EMOJIS.size(); c++) {
                String glyph = EMOJIS.get(r + c);
                var btn = Box.create().size(44f, 40f).style(s -> s.rounded(8f).cursor(CursorShape.POINTER)
                        .pseudo(PseudoState.HOVERED, h -> h.bind(StyleKey.BACKGROUND,
                                () -> Brush.solid(Theme.from(popupEnv(anchorWidget)).palette().surfaceHover()))))
                        .child(Row.create().mainAxisAlignment(cloud.oruto.core.widgets.MainAxisAlignment.CENTER)
                                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(TextWidget.of(glyph).style(s -> s.fontSize(20f))));
                cells.add(new ClickBox(btn, () -> {
                    insertText(glyph);
                    dismissEmojiPopup();
                }));
            }
            emojiRows.add(Row.create().gap(4f).children(cells.toArray(Widget[]::new)));
        }
        var emojiGrid = Box.create().style(s -> s.paddingInline(10f).paddingBlock(10f))
                .child(Column.create().gap(4f).children(emojiRows.toArray(Widget[]::new)));

        var stickerRows = new ArrayList<Widget>();
        for (int r = 0; r < assets.stickers().size(); r += 4) {
            var cells = new ArrayList<Widget>();
            for (int c = 0; c < 4 && r + c < assets.stickers().size(); c++) {
                var st = assets.stickers().get(r + c);
                var tile = Box.create().style(s -> s.rounded(8f).paddingInline(6f).paddingBlock(6f).cursor(CursorShape.POINTER)
                        .pseudo(PseudoState.HOVERED, h -> h.bind(StyleKey.BACKGROUND,
                                () -> Brush.solid(Theme.from(popupEnv(anchorWidget)).palette().surfaceHover()))))
                        .child(Column.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                Box.create().size(56f, 56f).clipContent(true).child(
                                        ImageWidget.of(st.imageId(), new Size(ChatAssets.STICKER_SIZE, ChatAssets.STICKER_SIZE))
                                                .fit(ImageFit.CONTAIN)),
                                text(st.label(), 10.5f, 500, true).maxLines(1)));
                cells.add(new ClickBox(tile, () -> {
                    store.sendSticker(st, this::scheduleAutoReply);
                    dismissEmojiPopup();
                }));
            }
            stickerRows.add(Row.create().gap(6f).children(cells.toArray(Widget[]::new)));
        }
        var stickerGrid = Box.create().style(s -> s.paddingInline(10f).paddingBlock(10f))
                .child(Column.create().gap(6f).children(stickerRows.toArray(Widget[]::new)));

        var tabs = Tabs.of(List.of(
                TabItem.of("emoji", "Emoji", () -> emojiGrid),
                TabItem.of("stickers", "Stickers", () -> stickerGrid)), "emoji");
        var popupCard = Box.create().clipContent(true).style(s -> s.rounded(12f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(popupEnv(anchorWidget)).palette().surfaceElevated()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(popupEnv(anchorWidget)).palette().border()))
                .child(tabs);
        emojiPopup = ctx.session().openPopup(anchor, new Size(312f, 290f), popupCard);
    }

    /// Closes the emoji/sticker popup if currently open.
    private void dismissEmojiPopup() {
        if (emojiPopup != null) {
            emojiPopup.close();
            emojiPopup = null;
        }
    }

    /// Opens the Edit Group Announcement modal pre-populated with the active group notice.
    private void openAnnouncementDialog() {
        @Nullable var current = store.activeConversation().peek().announcement();
        announcementDraft.set(current == null ? "" : current.text());
        if (announcementDialog != null) announcementDialog.open();
    }

    /// Submits the composer text and staged attachments, clearing the editor and scheduling offline replies.
    private void submitComposer() {
        String text = composerDoc.snapshot().fullText();
        if (!store.sendMessage(text, this::scheduleAutoReply)) return;
        int len = composerDoc.snapshot().length();
        if (len > 0) composerDoc.delete(0, len);
        if (composerEditor != null && composerEditor.isMounted()) composerEditor.select(0, 0);
        focusComposer();
    }

    /// Inserts text directly at the composer's active caret position.
    private void insertText(String snippet) {
        int start = composerEditor == null ? composerDoc.snapshot().length() : composerEditor.selectionStartUtf16();
        int end = composerEditor == null ? start : composerEditor.selectionEndUtf16();
        composerDoc.replace(start, end, snippet);
        if (composerEditor != null && composerEditor.isMounted()) {
            int pos = start + snippet.length();
            composerEditor.select(pos, pos);
            focusComposer();
        }
    }

    /// Requests keyboard focus back into the message composer.
    private void focusComposer() {
        if (composerEditor != null && composerEditor.isMounted()) {
            ctx.session().runtime().focusManager().requestFocus(new FocusTarget(composerEditor), FocusOrigin.PROGRAMMATIC);
        }
    }

    /// Attaches a completed screenshot directly to the active chat conversation and restores focus.
    private void deliverScreenshot(ExampleImageRegistry.RegisteredImage image) {
        store.addAttachment(image, "screenshot-" + image.width() + "x" + image.height() + ".png");
        store.sendMessage("", this::scheduleAutoReply);
        store.notifySuccess("Screenshot sent (" + image.width() + " × " + image.height() + ")");
    }

    /// Schedules a simulated typing indicator followed by a local contact reply.
    private void scheduleAutoReply(ChatStore.ReplyPlan plan) {
        if (!ctx.interactive() || closed) return;
        replyTimer.schedule(() -> ctx.host().eventLoop().post(() -> {
            if (!closed) ctx.session().runtime().runEventBatch(() -> store.setTyping(plan.conversationId(), true));
        }), 300L, TimeUnit.MILLISECONDS);
        replyTimer.schedule(() -> ctx.host().eventLoop().post(() -> {
            if (!closed) ctx.session().runtime().runEventBatch(() -> store.deliverReply(plan));
        }), 1150L, TimeUnit.MILLISECONDS);
    }

    /// Opens an asynchronous OS file dialog to attach local images.
    private void chooseImageFile() {
        @Nullable var root = ctx.session().runtime().root();
        if (root == null) return;
        @Nullable var dialogs = root.environment().get(Environment.FILE_DIALOG);
        if (dialogs == null) {
            store.notifyWarning("File picker unavailable on this host.");
            return;
        }
        var filter = new FileFilter("Images", List.of("png", "jpg", "jpeg", "webp", "bmp", "qoi"));
        dialogs.showFileDialog(ctx.window(), FileDialogRequest.open("Attach Image", filter))
                .whenComplete((files, error) -> {
                    if (error != null || files.isEmpty()) return;
                    decodeAndAttachFile(files.getFirst());
                });
    }

    /// Decodes a local image file on the background executor and queues it in the attachment dock.
    private void decodeAndAttachFile(Path path) {
        ctx.jobs().execute(() -> {
            try {
                byte[] bytes = Files.readAllBytes(path);
                var registered = ctx.images().registerEncodedImage(bytes);
                @Nullable var name = path.getFileName();
                String label = name == null ? "image.png" : name.toString();
                ctx.host().eventLoop().post(() -> {
                    if (closed) {
                        ctx.images().release(registered.id());
                        return;
                    }
                    ctx.session().runtime().runEventBatch(() -> {
                        store.addAttachment(registered, label);
                        store.notifyInfo("Attached " + label);
                    });
                });
            } catch (IOException | RuntimeException failure) {
                ctx.host().eventLoop().post(() -> {
                    if (!closed) {
                        ctx.session().runtime().runEventBatch(() -> store.notifyWarning("Could not read image file."));
                    }
                });
            }
        });
    }

    /// Checks clipboard asynchronously for PNG image bytes and attaches them if available.
    private boolean tryAttachClipboardImage() {
        @Nullable var board = ctx.host().queryCapability(ClipboardCapability.class);
        if (board == null) return false;
        board.readAsync().whenComplete((data, error) -> {
            if (error != null || data == null) return;
            byte @Nullable [] png = data.getBytes(DataTransfer.IMAGE_PNG);
            if (png == null || png.length == 0) return;
            ctx.jobs().execute(() -> {
                try {
                    var registered = ctx.images().registerEncodedImage(png);
                    ctx.host().eventLoop().post(() -> {
                        if (!closed) {
                            ctx.session().runtime().runEventBatch(() -> {
                                store.addAttachment(registered, "clipboard-image.png");
                                store.notifyInfo("Attached image from clipboard");
                            });
                        }
                    });
                } catch (RuntimeException ignored) {
                    // Ignore non-decodable clipboard payloads silently.
                }
            });
        });
        return false;
    }

    /// Explicitly pastes a clipboard image into the attachment strip with user feedback.
    private void pasteImageFromClipboard() {
        @Nullable var board = ctx.host().queryCapability(ClipboardCapability.class);
        if (board == null) {
            store.notifyWarning("Clipboard unavailable on this host.");
            return;
        }
        board.readAsync().whenComplete((data, error) -> {
            byte @Nullable [] png = error != null || data == null ? null : data.getBytes(DataTransfer.IMAGE_PNG);
            if (png == null || png.length == 0) {
                ctx.host().eventLoop().post(() -> {
                    if (!closed) {
                        ctx.session().runtime().runEventBatch(() -> store.notifyInfo("No image found in clipboard."));
                    }
                });
                return;
            }
            ctx.jobs().execute(() -> {
                try {
                    var registered = ctx.images().registerEncodedImage(png);
                    ctx.host().eventLoop().post(() -> {
                        if (!closed) {
                            ctx.session().runtime().runEventBatch(() -> {
                                store.addAttachment(registered, "clipboard-image.png");
                                store.notifySuccess("Pasted image from clipboard");
                            });
                        }
                    });
                } catch (RuntimeException failure) {
                    ctx.host().eventLoop().post(() -> {
                        if (!closed) {
                            ctx.session().runtime().runEventBatch(() -> store.notifyWarning("Invalid clipboard image."));
                        }
                    });
                }
            });
        });
    }

    /// Handles dropped image files across the entire chat window.
    private DropEffect handleDrop(HostDropEvent event) {
        if (event.action() == DropAction.LEAVE) return DropEffect.NONE;
        if (event.action() != DropAction.DROP) return DropEffect.COPY;
        byte @Nullable [] raw = event.data().getBytes(DataTransfer.TEXT_URI_LIST);
        if (raw == null) return DropEffect.NONE;
        var list = new String(raw, StandardCharsets.UTF_8).lines()
                .filter(line -> line.startsWith("file:///"))
                .toList();
        boolean accepted = false;
        for (String uri : list) {
            try {
                Path path = Path.of(URI.create(uri));
                String lower = path.getFileName().toString().toLowerCase(Locale.ROOT);
                if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                        || lower.endsWith(".webp") || lower.endsWith(".bmp") || lower.endsWith(".qoi")) {
                    decodeAndAttachFile(path);
                    accepted = true;
                }
            } catch (IllegalArgumentException ignored) {
                // Skip malformed file URIs.
            }
        }
        return accepted ? DropEffect.COPY : DropEffect.NONE;
    }

    /// Registers or unregisters the optional global Ctrl+Alt+A screenshot shortcut.
    private void toggleGlobalHotkey() {
        if (hotkey != null && hotkey.isActive()) {
            hotkey.close();
            hotkey = null;
            store.globalShortcutActive().set(false);
            store.notifyInfo("Global screenshot hotkey released.");
            return;
        }
        @Nullable var service = ctx.host().queryCapability(GlobalShortcutCapability.class);
        if (service == null) {
            store.notifyWarning("Global shortcuts unavailable on this host.");
            return;
        }
        service.registerShortcut(
                new GlobalShortcut("chat-capture", "Capture screenshot", GlobalShortcut.CTRL | GlobalShortcut.ALT, ShortcutKey.A),
                () -> ctx.host().eventLoop().post(() -> screenshot.startCapture(store.hideWindowOnCapture().peek())))
                .whenComplete((handle, error) -> ctx.host().eventLoop().post(() -> {
                    if (closed) {
                        if (handle != null) handle.close();
                        return;
                    }
                    if (error != null || handle == null) {
                        store.notifyWarning("Could not register Ctrl+Alt+A (already in use or denied).");
                        return;
                    }
                    hotkey = handle;
                    store.globalShortcutActive().set(true);
                    store.notifySuccess("Global hotkey Ctrl+Alt+A active.");
                }));
    }

    /// Copies message text or image label to the system clipboard.
    private void copyMessageText(ChatMessage message) {
        @Nullable var board = ctx.host().queryCapability(ClipboardCapability.class);
        if (board == null) return;
        String value = message.text().isEmpty() ? message.summary() : message.text();
        board.write(DataTransfer.ofText(value));
        store.notifySuccess("Copied to clipboard");
    }

    /// Copies an image resource as PNG to the system clipboard.
    private void copyImage(cloud.oruto.base.resource.ImageResourceId id) {
        byte @Nullable [] png = ctx.images().pngBytes(id);
        @Nullable var board = ctx.host().queryCapability(ClipboardCapability.class);
        if (png == null || board == null) {
            store.notifyWarning("Clipboard image copy unavailable.");
            return;
        }
        board.write(DataTransfer.builder().putBytes(DataTransfer.IMAGE_PNG, png).build());
        store.notifySuccess("Image copied to clipboard");
    }

    /// Exports the currently previewed lightbox image via OS save dialog.
    private void saveLightboxImage(LightboxImage img) {
        byte @Nullable [] png = ctx.images().pngBytes(img.imageId());
        @Nullable var root = ctx.session().runtime().root();
        if (png == null || root == null) return;
        @Nullable var dialogs = root.environment().get(Environment.FILE_DIALOG);
        if (dialogs == null) {
            store.notifyWarning("File save dialog unavailable.");
            return;
        }
        dialogs.showFileDialog(ctx.window(),
                FileDialogRequest.save("Save Image", img.label().isBlank() ? "image.png" : img.label(),
                        new FileFilter("PNG Image", List.of("png"))))
                .whenComplete((files, error) -> {
                    if (error != null || files.isEmpty()) return;
                    Path path = files.getFirst();
                    ctx.jobs().execute(() -> {
                        try {
                            Files.write(path, png);
                            ctx.host().eventLoop().post(() ->
                                    ctx.session().runtime().runEventBatch(() -> store.notifySuccess("Saved " + path.getFileName())));
                        } catch (IOException ex) {
                            ctx.host().eventLoop().post(() ->
                                    ctx.session().runtime().runEventBatch(() -> store.notifyWarning("Save failed.")));
                        }
                    });
                });
    }

    /// Runs automated headless smoke interactions verifying conversation switching, sending, and announcements.
    void runSmokeChecks() {
        store.selectConversation("maya");
        store.sendMessage("Smoke message hello", ignored -> {});
        store.selectConversation("core-eng");
        store.updateAnnouncement("Smoke verified announcement.");
        store.sendSticker(assets.stickers().getFirst(), ignored -> {});
        var testImg = assets.frameGraph();
        store.addAttachment(testImg, "smoke.png");
        store.sendMessage("Smoke image caption", ignored -> {});
    }

    /// Releases popups, global shortcuts, screenshot overlay, pin windows, and reply scheduler.
    @Override
    public void close() {
        closed = true;
        dismissEmojiPopup();
        if (hotkey != null) {
            hotkey.close();
            hotkey = null;
        }
        replyTimer.shutdownNow();
        screenshot.close();
    }

    /// Returns a safe environment snapshot for theme lookups inside lambdas.
    private static Environment barEnv(Widget node) {
        return node.isMounted() ? node.environment() : Environment.empty();
    }

    /// Returns a safe environment snapshot for popup cards.
    private Environment popupEnv(Widget anchor) {
        return anchor.isMounted() ? anchor.environment() : Environment.empty();
    }

    /// Creates a crisp hairline divider aligned to vertical or horizontal axis.
    private static Widget divider(boolean vertical) {
        var line = vertical ? Box.create().width(1f) : Box.create().height(1f);
        line.style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(line.environment()).palette().borderSubtle())));
        return line;
    }

    /// Creates a static themed text label.
    private static TextWidget text(String value, float size, int weight, boolean secondary) {
        var node = TextWidget.of(value);
        node.style(s -> s.fontSize(size).fontWeight(weight)
                .bind(StyleKey.FOREGROUND, () -> {
                    var p = Theme.from(node.environment()).palette();
                    return secondary ? p.textSecondary() : p.textPrimary();
                }));
        return node;
    }

    /// Creates a reactively bound themed text label.
    private static TextWidget boundText(Supplier<String> source, float size, int weight, boolean secondary) {
        var node = TextWidget.bind(source);
        node.style(s -> s.fontSize(size).fontWeight(weight)
                .bind(StyleKey.FOREGROUND, () -> {
                    var p = Theme.from(node.environment()).palette();
                    return secondary ? p.textSecondary() : p.textPrimary();
                }));
        return node;
    }

    /// Returns the outgoing chat bubble fill color with balanced contrast across themes.
    private static Color outgoingBubbleBg(Theme theme) {
        return switch (theme.appearance()) {
            case HIGH_CONTRAST -> theme.palette().accent();
            case DARK -> Color.argb8(0xff2563eb);
            case LIGHT -> Color.argb8(0xff1d64e6);
        };
    }

    /// Returns the outgoing chat bubble text color paired with `outgoingBubbleBg`.
    private static Color outgoingBubbleFg(Theme theme) {
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? theme.palette().onAccent() : Color.WHITE;
    }

    /// Returns a copy of `color` with its alpha channel scaled to `alpha`.
    private static Color withAlpha(Color color, float alpha) {
        return Color.srgb(color.c0(), color.c1(), color.c2(), alpha);
    }

    /// Creates a theme-aware accent pill badge used for member role labels.
    private static Widget accentBadge(Supplier<String> label) {
        var node = TextWidget.bind(label).maxLines(1).selectable(false);
        node.style(s -> s.fontSize(10.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(node.environment()).palette().accent()));
        var pill = Box.create().child(node);
        pill.style(s -> s.rounded(999f).paddingInline(7f).paddingBlock(2f)
                .bind(StyleKey.BACKGROUND, () -> {
                    var p = Theme.from(pill.environment()).palette();
                    return Brush.solid(p.selectionFill());
                }));
        return pill;
    }

    /// Creates a theme-aware positive status pill badge.
    private static Widget positiveBadge(Supplier<String> label) {
        var node = TextWidget.bind(label).maxLines(1).selectable(false);
        node.style(s -> s.fontSize(10.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(node.environment()).palette().positive()));
        var pill = Box.create().child(node);
        pill.style(s -> s.rounded(999f).paddingInline(7f).paddingBlock(2f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(
                        withAlpha(Theme.from(pill.environment()).palette().positive(), 0.15f))));
        return pill;
    }

    /// Creates a compact pill badge bound to the supplied text supplier.
    private static Widget badge(Supplier<String> label, @Nullable Color fg, @Nullable Color bg) {
        var node = TextWidget.bind(label).maxLines(1).selectable(false);
        node.style(s -> s.fontSize(10.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> fg != null ? fg : Theme.from(node.environment()).palette().textSecondary()));
        var pill = Box.create().child(node);
        pill.style(s -> s.rounded(999f).paddingInline(7f).paddingBlock(2f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(bg != null ? bg
                        : Theme.from(pill.environment()).palette().surfaceSubtle())));
        return pill;
    }

    /// Minimal fixed-size vector icon box.
    @NotNullByDefault
    private static final class VectorIconBox extends Widget implements OverlayPainter {
        /// Icon glyph to paint.
        private final ChatIcons.Icon icon;
        /// Square logical edge length.
        private final float size;
        /// Fixed foreground ink color, or null to follow the active theme accent.
        private final @Nullable Color color;

        /// Constructs an icon box with a fixed tint color or theme accent when `color` is null.
        VectorIconBox(ChatIcons.Icon icon, float size, @Nullable Color color) {
            this.icon = icon;
            this.size = size;
            this.color = color;
            focusable(false);
        }

        /// Reserves the exact icon square.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var constrained = limits.constrain(new Size(size, size));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        /// Draws the vector glyph centered inside the box.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var ink = color != null ? color : Theme.from(environment()).palette().accent();
            ChatIcons.paint(canvas, icon, area, ink, 1.55f);
        }
    }

    /// Interactive square icon button with active highlight and hover feedback.
    @NotNullByDefault
    private static final class IconButton extends Widget implements OverlayPainter {
        /// Reactive icon selector.
        private final Supplier<ChatIcons.Icon> icon;
        /// Reactive active state flag.
        private final Supplier<Boolean> active;
        /// Click callback.
        private final Runnable action;

        /// Constructs a clickable 34x34 themed icon button.
        IconButton(Supplier<ChatIcons.Icon> icon, Supplier<Boolean> active, String semanticName, Runnable action) {
            this.icon = icon;
            this.active = active;
            this.action = action;
            semanticName(semanticName);
            focusable(true);
            style(s -> s.cursor(CursorShape.POINTER));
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

        /// Subscribes paint invalidation to icon and active state changes.
        @Override
        protected void onMount() {
            watchPaint(() -> {
                icon.get();
                active.get();
            });
        }

        /// Reserves a compact square touch target.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(32f, 32f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws hover/active rounded fill and centered vector icon.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var p = Theme.from(environment()).palette();
            boolean isActive = active.get();
            boolean hover = (pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
            if (isActive || hover) {
                var bg = isActive ? p.selectionFill() : p.surfaceHover();
                canvas.fillRoundedRect(RoundedRect.of(area.x(), area.y(), area.width(), area.height(), 8f), Brush.solid(bg));
            }
            ChatIcons.paint(canvas, icon.get(), area.inset(7f, 7f), isActive ? p.accent() : p.textSecondary(), 1.55f);
        }
    }

    /// Clickable container handling primary pointer press across non-interactive child trees.
    @NotNullByDefault
    private static final class ClickBox extends ContainerWidget {
        /// Wrapped visual subtree.
        private final Widget child;

        /// Attaches click handlers invoking `onClick`.
        ClickBox(Widget child, Runnable onClick) {
            this.child = child;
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

        /// Measures the wrapped child tightly.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var metrics = cx.layout(child, limits, false);
            cx.place(child, 0f, 0f);
            return metrics;
        }
    }

    /// Static avatar reading its ring color from the active theme.
    @NotNullByDefault
    private static final class DynamicAvatar extends Component {
        private final float size;
        private final String initials;
        private final Color start;
        private final Color end;
        private final PresenceStatus status;
        private final boolean subtleBg;

        DynamicAvatar(float size, String initials, Color start, Color end, PresenceStatus status, boolean subtleBg) {
            this.size = size;
            this.initials = initials;
            this.start = start;
            this.end = end;
            this.status = status;
            this.subtleBg = subtleBg;
        }

        @Override
        protected Widget build(BuildContext cx) {
            var p = Theme.from(cx.environment()).palette();
            return new ChatIcons.AvatarWidget(size, initials, start, end, status,
                    subtleBg ? p.surfaceSubtle() : p.surface());
        }
    }

    /// Avatar widget bound directly to a conversation signal.
    @NotNullByDefault
    private static final class BoundConversationAvatar extends Widget implements OverlayPainter {
        private final ReadableSignal<Conversation> source;
        private final float size;

        BoundConversationAvatar(ReadableSignal<Conversation> source, float size) {
            this.source = source;
            this.size = size;
            focusable(false);
        }

        @Override protected void onMount() { watchPaint(source::get); }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(size, size));
            return LayoutMetrics.of(s.width(), s.height());
        }

        @Override public void paintOverlay(Canvas canvas, Rect area) {
            var c = source.peek();
            var env = environment();
            var ring = Theme.from(env).palette().surface();
            ChatIcons.paintAvatar(canvas, area, env, c.initials(), c.avatarStart(), c.avatarEnd(),
                    c.kind() == ConversationKind.DIRECT ? c.presence() : null, ring);
        }
    }

    /// Avatar widget bound directly to a message signal.
    @NotNullByDefault
    private static final class BoundMessageAvatar extends Widget implements OverlayPainter {
        private final ReadableSignal<ChatMessage> source;
        private final float size;

        BoundMessageAvatar(ReadableSignal<ChatMessage> source, float size) {
            this.source = source;
            this.size = size;
            focusable(false);
        }

        @Override protected void onMount() { watchPaint(source::get); }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(size, size));
            return LayoutMetrics.of(s.width(), s.height());
        }

        @Override public void paintOverlay(Canvas canvas, Rect area) {
            var m = source.peek();
            var env = environment();
            var ring = Theme.from(env).palette().canvas();
            ChatIcons.paintAvatar(canvas, area, env, m.senderInitials(),
                    m.senderColorStart(), m.senderColorEnd(), null, ring);
        }
    }

    /// Avatar widget bound directly to a member signal.
    @NotNullByDefault
    private static final class BoundMemberAvatar extends Widget implements OverlayPainter {
        private final ReadableSignal<Member> source;
        private final float size;

        BoundMemberAvatar(ReadableSignal<Member> source, float size) {
            this.source = source;
            this.size = size;
            focusable(false);
        }

        @Override protected void onMount() { watchPaint(source::get); }

        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(size, size));
            return LayoutMetrics.of(s.width(), s.height());
        }

        @Override public void paintOverlay(Canvas canvas, Rect area) {
            var m = source.peek();
            var env = environment();
            var ring = Theme.from(env).palette().surface();
            ChatIcons.paintAvatar(canvas, area, env, m.initials(),
                    m.avatarStart(), m.avatarEnd(), m.status(), ring);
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

        /// Stretches to the full viewport and centers `card`.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 1024f;
            float h = Float.isFinite(limits.maxHeight()) ? limits.maxHeight() : 720f;
            var measured = cx.layout(card, BoxConstraints.loose(new Size(w - 48f, h - 48f)), false);
            cx.place(card, (w - measured.width()) * 0.5f, (h - measured.height()) * 0.5f);
            return LayoutMetrics.of(w, h);
        }
    }
}
