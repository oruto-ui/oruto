package org.glavo.oruto.example.chat;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.ShowWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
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
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.example.chat.ChatModels.*;
import org.glavo.oruto.example.common.ExampleAppContext;
import org.glavo.oruto.example.common.ExampleImageRegistry;
import org.glavo.oruto.example.common.ExampleLocales;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.shortcut.GlobalShortcut;
import org.glavo.oruto.spi.shortcut.GlobalShortcutCapability;
import org.glavo.oruto.spi.shortcut.GlobalShortcutHandle;
import org.glavo.oruto.spi.shortcut.ShortcutKey;
import org.glavo.oruto.spi.surface.CursorShape;
import org.glavo.oruto.spi.surface.DropAction;
import org.glavo.oruto.spi.surface.DropEffect;
import org.glavo.oruto.spi.surface.HostDropEvent;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.AvatarWidget;
import org.glavo.oruto.widgets.AvatarStatus;
import org.glavo.oruto.widgets.ContextMenuWidget;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.SearchFieldWidget;
import org.glavo.oruto.widgets.SplitOrientation;
import org.glavo.oruto.widgets.SplitPaneWidget;
import org.glavo.oruto.widgets.SplitPaneItem;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.TitlebarWidget;
import org.glavo.oruto.widgets.ToastHostWidget;
import org.glavo.oruto.widgets.TooltipWidget;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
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

/// QQ Desktop (QQNT) inspired messenger shell supporting LTR, Arabic RTL, and Mongolian vertical-LR layouts.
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

    /// Language selector option where a null locale represents automatic system matching.
    @NotNullByDefault
    private record LanguageOption(@Nullable Locale locale) {}

    /// Ordered options presented by the globe language popover.
    private static final @Unmodifiable List<LanguageOption> LANGUAGE_OPTIONS = buildLanguageOptions();

    /// Shared application context.
    private final ExampleAppContext ctx;
    /// Reactive conversation and message state store.
    private final ChatStore store;
    /// Pre-registered stickers and sample media assets.
    private final ChatAssets.Bundle assets;
    /// Fullscreen screenshot capture, annotation, and pin coordinator.
    private final ScreenshotOverlay screenshot;
    /// Scheduler created lazily on first simulated DM reply so idle apps spawn zero background threads.
    private @Nullable ScheduledExecutorService replyTimer;
    /// Composer text buffer retained across conversation and locale switches.
    private final PieceTableDocument composerDoc = new PieceTableDocument("");
    /// Placement policy for in-window anchored popovers.
    @NotNullByDefault
    private enum PopoverPlacement {
        /// Placed directly above the anchor aligned to its inline start edge.
        ABOVE_START,
        /// Placed next to the bottom navigation rail aligned to the anchor bottom edge.
        BESIDE_RAIL_BOTTOM,
        /// Placed to the left of vertical Mongolian anchors aligned to the anchor top edge.
        LEFT_TOP
    }

    /// Snapshot describing the currently open in-window anchored popover.
    @NotNullByDefault
    private record ActivePopover(String id, Rect anchorBounds, PopoverPlacement placement,
                                 boolean rtl, Supplier<Widget> contentFactory) {}

    /// Active composer editor control.
    private @Nullable TextEditorWidget composerEditor;
    /// Currently open in-window anchored popover, or null when closed.
    private final Signal<@Nullable ActivePopover> activePopover = Signal.of(null);
    /// Active OS global capture shortcut handle when toggled on.
    private @Nullable GlobalShortcutHandle hotkey;
    /// Guards against concurrent global-hotkey registration requests.
    private boolean registeringHotkey;
    /// Draft text bound to the Edit Announcement dialog input.
    private final Signal<String> announcementDraft = Signal.of("");
    /// Edit Announcement dialog controller surviving live locale shell rebuilds.
    private final DialogController announcementDialog = new DialogController();
    /// Tracks the last locale applied to `ChatStore` to keep store text synced outside reactive propagation.
    private @Nullable Locale appliedStoreLocale;
    /// Whether this shell has started shutting down.
    private volatile boolean closed;

    /// Constructs the chat shell over initialized host services and seeded assets.
    ChatShell(ExampleAppContext ctx, ChatStore store, ChatAssets.Bundle assets) {
        this.ctx = ctx;
        this.store = store;
        this.assets = assets;
        this.appliedStoreLocale = ctx.locale().peek();
        this.store.setImageReleaser(ctx.images()::release);
        this.screenshot = new ScreenshotOverlay(ctx, store::messages, this::deliverScreenshot, store::notifySuccess);
    }

    /// Builds the static language option list starting with Automatic (System).
    private static @Unmodifiable List<LanguageOption> buildLanguageOptions() {
        var list = new ArrayList<LanguageOption>(ExampleLocales.SUPPORTED.size() + 1);
        list.add(new LanguageOption(null));
        for (var loc : ExampleLocales.SUPPORTED) list.add(new LanguageOption(loc));
        return List.copyOf(list);
    }

    /// Builds the root widget tree wrapped in `ToastHost` and a reactive locale switcher.
    Widget buildRoot() {
        ctx.session().setDropHandler(this::handleDrop);
        var switched = SwitchWidget.of(ctx.locale(), loc -> buildLocalizedShell(ChatMessages.forLocale(loc), loc));
        return new LocaleSyncRoot(ToastHostWidget.of(store.toasts(), switched));
    }

    /// Builds the complete localized shell choosing horizontal (LTR/RTL) or vertical (Mongolian `VERTICAL_LR`) chrome.
    private Widget buildLocalizedShell(ChatMessages m, Locale locale) {
        boolean vertical = ExampleLocales.isVertical(locale);
        var dialog = Dialog.of(
                        announcementDialog,
                        m.dialogAnnouncementTitle(),
                        org.glavo.oruto.core.widgets.Box.of(WidgetSpec.fromFactory(() -> TextFieldWidget.controlled(announcementDraft, announcementDraft::set)
                                .placeholder(m.dialogAnnouncementPlaceholder())))
                                .width(vertical ? 340f : 400f))
                .actions(m.btnSave(), m.btnCancel())
                .onConfirm(() -> store.updateAnnouncement(announcementDraft.peek()));

        var content = new EnvironmentProvider(
                Environment.empty()
                        .with(Environment.WRITING_MODE, ExampleLocales.writingModeFor(locale))
                        .with(Environment.TEXT_DIRECTION, ExampleLocales.textDirectionFor(locale)),
                vertical ? buildVerticalShell(m) : buildHorizontalShell(m));
        var canvas = BoxWidget.create().child(content);
        canvas.style(s -> s.bind(StyleKey.BACKGROUND,
                () -> Brush.solid(chatCanvasBg(Theme.from(canvas.environment())))));

        var root = StackWidget.create().children(canvas, buildPopoverLayer(), buildLightbox(m), dialog);
        root.onKey(EventPhase.CAPTURING, cx -> {
            if (cx.event().action() != KeyAction.DOWN) return;
            if (cx.event().physicalKey() == PhysicalKey.ESCAPE) {
                if (activePopover.peek() != null) {
                    dismissPopover();
                    cx.preventDefault();
                    cx.stopPropagation();
                    return;
                }
                if (store.lightboxImage().peek() != null) {
                    store.closeLightbox();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            }
        });
        return root;
    }

    /// Builds the QQNT horizontal shell supporting LTR (`en`, `zh-CN`, `ja`) and RTL (`ar`).
    private Widget buildHorizontalShell(ChatMessages m) {
        var titlebar = buildTitlebar(m, false);
        var body = FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                buildNavRail(m, false),
                divider(true),
                FlexLayoutData.grow(1).applyTo(SplitPaneWidget.of(SplitOrientation.HORIZONTAL, List.of(
                        SplitPaneItem.of(buildConversationSidebar(m)).minExtent(228f).maxExtent(320f),
                        SplitPaneItem.of(buildWorkspaceAndDrawer(m)).minExtent(480f))).ratio(0.23f)));

        return ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                titlebar,
                FlexLayoutData.grow(1).applyTo(body));
    }

    /// Builds the compact vertical-LR shell tailored for Traditional Mongolian (`mn-Mong`).
    private Widget buildVerticalShell(ChatMessages m) {
        var topCaption = new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                buildTitlebar(m, true));
        var drawer = ShowWidget.when(() -> store.rightPanelOpen().get(), () ->
                FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(divider(true), buildVerticalInfoDrawer(m)));

        var body = FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                buildNavRail(m, true),
                divider(true),
                buildVerticalConversationSidebar(m),
                divider(true),
                FlexLayoutData.grow(1).applyTo(buildVerticalWorkspace(m)),
                drawer);

        return ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                topCaption,
                FlexLayoutData.grow(1).applyTo(body));
    }

    /// Builds a quiet merged window titlebar carrying only the brand emblem, title, and native caption controls.
    private Widget buildTitlebar(ChatMessages m, boolean compactHorizontalCaption) {
        var emblem = new VectorIconBox(ChatIcons.Icon.BRAND, 20f, Color.WHITE);
        var titleText = text(compactHorizontalCaption ? "Oruto" : m.appTitle(), 13f, 600, false).maxLines(1);
        var leading = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(emblem, titleText);

        @Nullable var cap = ctx.window().queryCapability(TitlebarCapability.class);
        if (cap != null) {
            return TitlebarWidget.of("").bind(cap).leading(leading)
                    .onClose(ctx.host().eventLoop()::requestExit);
        }
        var bar = BoxWidget.create();
        bar.style(s -> s.paddingInline(12f).paddingBlock(8f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(bar.environment()).palette().surface())));
        bar.child(FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(leading, FlexLayoutData.grow(1).applyTo(BoxWidget.create())));
        return ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(bar, divider(false));
    }

    /// Builds the slim QQNT left navigation rail (rightmost in Arabic RTL) with avatar, filter icons, globe, and theme toggle.
    private Widget buildNavRail(ChatMessages m, boolean verticalLocale) {
        var tipPlacement = verticalLocale ? TooltipPlacement.RIGHT
                : ctx.isRightToLeft() ? TooltipPlacement.LEFT : TooltipPlacement.RIGHT;
        var selfAvatar = chatAvatar(36f, ChatStore.SELF_INITIALS,
                Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), PresenceStatus.ONLINE, true);

        var allBtn = TooltipWidget.of(new BadgedIconButton(ChatIcons.Icon.MESSAGES,
                () -> store.navFilter().get() == NavFilter.ALL,
                store.totalUnreadCount(), m.navAll(), () -> store.navFilter().set(NavFilter.ALL)),
                m::navAll).placement(tipPlacement);
        var groupsBtn = TooltipWidget.of(railFilterButton(NavFilter.GROUPS, ChatIcons.Icon.GROUPS, m.navGroups()),
                m::navGroups).placement(tipPlacement);
        var directBtn = TooltipWidget.of(railFilterButton(NavFilter.DIRECT, ChatIcons.Icon.CONTACTS, m.navDirect()),
                m::navDirect).placement(tipPlacement);

        var langHolder = new Widget[1];
        var langIcon = new IconButton(() -> ChatIcons.Icon.GLOBE,
                () -> {
                    var p = activePopover.get();
                    return p != null && p.id().equals("language");
                }, m.tooltipLanguage(), () -> {
                    if (langHolder[0] != null) toggleLanguagePopover(langHolder[0], m);
                });
        langHolder[0] = langIcon;
        var langBtn = TooltipWidget.of(langIcon, m::tooltipLanguage).placement(tipPlacement);

        var themeBtn = TooltipWidget.of(new IconButton(() -> ctx.theme().get().appearance() == ThemeAppearance.DARK
                ? ChatIcons.Icon.SUN : ChatIcons.Icon.MOON,
                () -> false, m.tooltipToggleTheme(), ctx::toggleTheme),
                m::tooltipToggleTheme).placement(tipPlacement);

        var rail = BoxWidget.create().width(58f).child(
                ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        selfAvatar,
                        BoxWidget.create().height(4f),
                        allBtn,
                        groupsBtn,
                        directBtn,
                        FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                        langBtn,
                        themeBtn));
        rail.style(s -> s.paddingBlock(verticalLocale ? 6f : 14f).paddingInline(verticalLocale ? 14f : 6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(railBg(Theme.from(rail.environment())))));
        return rail;
    }

    /// Creates one filter icon button reflecting active navigation rail selection.
    private Widget railFilterButton(NavFilter filter, ChatIcons.Icon icon, String name) {
        return new IconButton(() -> icon, () -> store.navFilter().get() == filter,
                name, () -> store.navFilter().set(filter));
    }

    /// Toggles the anchored in-window language popover listing Automatic (System) and all 5 languages.
    private void toggleLanguagePopover(Widget anchorWidget, ChatMessages m) {
        togglePopover("language", anchorWidget, PopoverPlacement.BESIDE_RAIL_BOTTOM,
                () -> buildLanguagePopoverCard(m));
    }

    /// Builds the compact Spectrum-styled language selection card.
    private Widget buildLanguagePopoverCard(ChatMessages m) {
        var rows = new ArrayList<Widget>(LANGUAGE_OPTIONS.size());
        for (var opt : LANGUAGE_OPTIONS) {
            boolean active = opt.locale() == null
                    ? ctx.followSystemLocale().peek()
                    : !ctx.followSystemLocale().peek() && ctx.locale().peek().equals(opt.locale());
            String label = opt.locale() == null ? m.langAuto() : ExampleLocales.nativeLabel(opt.locale());
            var hovered = Signal.ofBoolean(false);
            var row = BoxWidget.create();
            row.style(s -> s.rounded(6f).paddingInline(10f).paddingBlock(6f)
                    .bind(StyleKey.BACKGROUND, () -> {
                        var p = Theme.from(row.environment()).palette();
                        return Brush.solid(active ? p.selectionFill()
                                : hovered.get() ? p.surfaceHover() : Color.TRANSPARENT);
                    }));
            row.child(RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                    FlexLayoutData.grow(1).applyTo(TextWidget.of(label).maxLines(1)
                            .style(s -> s.fontSize(12.5f).fontWeight(active ? 600 : 400)
                                    .bind(StyleKey.FOREGROUND, () -> active
                                            ? Theme.from(row.environment()).palette().accent()
                                            : Theme.from(row.environment()).palette().textPrimary()))),
                    active ? new VectorIconBox(ChatIcons.Icon.CHECK, 13f, null) : BoxWidget.create().size(13f, 13f)));
            rows.add(new ClickBox(row, hovered, () -> {
                dismissPopover();
                selectLanguage(opt.locale());
            }));
        }
        var card = BoxWidget.create().width(184f).child(new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(rows.toArray(Widget[]::new))));
        stylePopoverCard(card, 8f, 4f, 4f);
        return card;
    }

    /// Opens an in-window anchored popover, or closes it when toggling the same trigger ID.
    private void togglePopover(String id, Widget anchorWidget, PopoverPlacement placement,
                               Supplier<Widget> contentFactory) {
        @Nullable var current = activePopover.peek();
        if (current != null && current.id().equals(id)) {
            activePopover.set(null);
            return;
        }
        @Nullable var hits = ctx.session().runtime().lastHitTestSnapshot();
        @Nullable var entry = hits == null ? null : hits.entry(anchorWidget, null);
        var bounds = entry != null ? entry.worldBounds()
                : Objects.requireNonNull(anchorWidget.layoutGeometry()).snappedLogicalBounds();
        activePopover.set(new ActivePopover(id, bounds, placement, ctx.isRightToLeft(), contentFactory));
    }

    /// Builds the reactive in-window popover overlay slot.
    private Widget buildPopoverLayer() {
        return SwitchWidget.of(activePopover, popover ->
                popover == null ? BoxWidget.create() : new PopoverOverlay(popover, this::dismissPopover));
    }

    /// Closes any currently open in-window popover.
    private void dismissPopover() {
        if (activePopover.peek() != null) activePopover.set(null);
    }

    /// Updates locale on both the host context and the reactive chat store within the event batch.
    private void selectLanguage(@Nullable Locale choice) {
        dismissPopover();
        ctx.setLocale(choice);
        var resolved = ctx.locale().peek();
        appliedStoreLocale = resolved;
        store.applyLocale(ChatMessages.forLocale(resolved));
    }

    /// Builds the clean QQNT horizontal conversation sidebar starting directly with the search box.
    private Widget buildConversationSidebar(ChatMessages m) {
        var search = SearchFieldWidget.controlled(store.searchQuery(), store.searchQuery()::set)
                .placeholder(m.searchChats()).size(ControlSize.S);

        var list = new VirtualListWidget<>(store.filteredConversations(), Conversation::id,
                (item, index) -> buildConversationRow(item, m), 64f, 128f, 20, AnchorGravity.START);

        var top = BoxWidget.create().style(s -> s.paddingInline(12f).paddingBlock(10f)).child(search);
        var panel = BoxWidget.create().child(
                ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        top,
                        FlexLayoutData.grow(1).applyTo(BoxWidget.create().style(s -> s.paddingInline(6f).paddingBlock(2f)).child(list))));
        panel.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(panel.environment()).palette().surface())));
        return panel;
    }

    /// Builds the vertical conversation column sidebar flowing left-to-right for Mongolian.
    private Widget buildVerticalConversationSidebar(ChatMessages m) {
        var search = BoxWidget.create().width(34f).child(
                SearchFieldWidget.controlled(store.searchQuery(), store.searchQuery()::set)
                        .placeholder(m.searchChats()).size(ControlSize.S));

        var strip = SwitchWidget.of(store.filteredConversations(), list -> {
            var cards = new ArrayList<Widget>(list.size());
            for (var c : list) cards.add(buildVerticalConversationCard(c, m));
            return FlexWidget.create(FlexDirection.BLOCK).gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(cards.toArray(Widget[]::new));
        });
        var scroller = ScrollViewWidget.of(BoxWidget.create().style(s -> s.paddingInline(6f).paddingBlock(8f)).child(strip))
                .fitHeight(true);

        var panel = BoxWidget.create().width(236f).child(
                FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        BoxWidget.create().style(s -> s.paddingBlock(6f).paddingInline(10f)).child(search),
                        divider(true),
                        FlexLayoutData.grow(1).applyTo(scroller)));
        panel.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(panel.environment()).palette().surface())));
        return panel;
    }

    /// Builds one vertical Mongolian conversation card arranged top-to-bottom.
    private Widget buildVerticalConversationCard(Conversation c, ChatMessages m) {
        var avatar = chatAvatar(36f, c.initials(), c.avatarStart(), c.avatarEnd(),
                c.kind() == ConversationKind.DIRECT ? c.presence() : null, false);
        var title = TextWidget.of(c.title()).maxLines(1).overflow(TextOverflow.ELLIPSIS).selectable(false);
        title.style(s -> s.fontSize(12.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(title.environment()).palette().textPrimary()));
        var preview = TextWidget.bind(() -> store.typingByConversation().get().contains(c.id())
                ? m.statusTyping() : c.previewText(m))
                .maxLines(1).overflow(TextOverflow.ELLIPSIS).selectable(false);
        preview.style(s -> s.fontSize(11f)
                .bind(StyleKey.FOREGROUND, () -> {
                    var p = Theme.from(preview.environment()).palette();
                    return store.typingByConversation().get().contains(c.id()) ? p.accent() : p.textSecondary();
                }));
        var time = text(c.lastTime(), 10f, 400, true).maxLines(1);
        var unread = ShowWidget.when(() -> c.unreadCount() > 0, () ->
                BoxWidget.create().style(s -> s.rounded(999f).paddingInline(4f).paddingBlock(3f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(c.muted()
                                ? Theme.from(preview.environment()).palette().borderStrong()
                                : Color.argb8(0xfff74c30))))
                        .child(TextWidget.of(Integer.toString(c.unreadCount()))
                                .maxLines(1).style(s -> s.fontSize(10f).fontWeight(700).foreground(Color.WHITE))));

        var icons = FlexWidget.create(FlexDirection.INLINE).gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                c.pinned() ? new ThemeIconBox(ChatIcons.Icon.PIN, 11f, true) : BoxWidget.create(),
                c.muted() ? new ThemeIconBox(ChatIcons.Icon.BELL_OFF, 11f, true) : BoxWidget.create(),
                unread);

        var hovered = Signal.ofBoolean(false);
        var card = BoxWidget.create().width(58f).child(
                FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        avatar,
                        FlexLayoutData.grow(1).applyTo(FlexWidget.create(FlexDirection.BLOCK).gap(2f)
                                .crossAxisAlignment(CrossAxisAlignment.START).children(title, preview)),
                        time,
                        icons));
        card.style(s -> s.rounded(8f).paddingInline(8f).paddingBlock(6f)
                .bind(StyleKey.BACKGROUND, () -> {
                    var t = Theme.from(card.environment());
                    boolean active = store.selectedConversationId().get().equals(c.id());
                    return Brush.solid(active ? t.palette().selectionFill()
                            : hovered.get() ? t.palette().surfaceHover()
                            : c.pinned() ? pinnedFill(t) : Color.TRANSPARENT);
                }));
        return new ContextMenuWidget(new ClickBox(card, hovered, () -> store.selectConversation(c.id())),
                List.of(
                        MenuItem.of(m.menuPinToggle(), () -> store.togglePin(c.id())),
                        MenuItem.of(m.menuMuteToggle(), () -> store.toggleMute(c.id())),
                        MenuItem.of(m.menuMarkUnread(), () -> store.markUnread(c.id()))));
    }

    /// Builds one recyclable QQNT conversation row with vector pin/mute icons and unread pill.
    private Widget buildConversationRow(ReadableSignal<Conversation> item, ChatMessages m) {
        var avatar = conversationAvatar(item, 40f);
        var title = TextWidget.bind(() -> item.get().title())
                .maxLines(1).overflow(TextOverflow.ELLIPSIS).selectable(false);
        title.style(s -> s.fontSize(13.5f).fontWeight(500)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(title.environment()).palette().textPrimary()));
        var time = boundText(() -> item.get().lastTime(), 10.5f, 400, true).maxLines(1);

        var preview = TextWidget.bind(() -> {
            var c = item.get();
            return store.typingByConversation().get().contains(c.id()) ? m.statusTyping() : c.previewText(m);
        }).maxLines(1).overflow(TextOverflow.ELLIPSIS).selectable(false);
        preview.style(s -> s.fontSize(12f)
                .bind(StyleKey.FOREGROUND, () -> {
                    var p = Theme.from(preview.environment()).palette();
                    return store.typingByConversation().get().contains(item.get().id()) ? p.accent() : p.textSecondary();
                }));

        var pinIcon = ShowWidget.when(() -> item.get().pinned(), () -> new ThemeIconBox(ChatIcons.Icon.PIN, 11f, true));
        var muteIcon = ShowWidget.when(() -> item.get().muted(), () -> new ThemeIconBox(ChatIcons.Icon.BELL_OFF, 12f, true));
        var unread = ShowWidget.when(() -> item.get().unreadCount() > 0, () ->
                BoxWidget.create().style(s -> s.rounded(999f).paddingInline(6f).paddingBlock(1f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(item.get().muted()
                                ? Theme.from(preview.environment()).palette().borderStrong()
                                : Color.argb8(0xfff74c30))))
                        .child(TextWidget.bind(() -> Integer.toString(item.get().unreadCount()))
                                .maxLines(1).style(s -> s.fontSize(10f).fontWeight(700).foreground(Color.WHITE))));

        var rowContent = FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                avatar,
                FlexLayoutData.grow(1).applyTo(ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexLayoutData.grow(1).applyTo(title), time),
                        FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                FlexLayoutData.grow(1).applyTo(preview), pinIcon, muteIcon, unread))));

        var hovered = Signal.ofBoolean(false);
        var card = BoxWidget.create().child(rowContent);
        card.style(s -> s.rounded(8f).paddingInline(8f).paddingBlock(8f)
                .bind(StyleKey.BACKGROUND, () -> {
                    var t = Theme.from(card.environment());
                    boolean active = store.selectedConversationId().get().equals(item.get().id());
                    return Brush.solid(active ? t.palette().selectionFill()
                            : hovered.get() ? t.palette().surfaceHover()
                            : item.get().pinned() ? pinnedFill(t) : Color.TRANSPARENT);
                }));

        var clickable = new ClickBox(card, hovered, () -> store.selectConversation(item.peek().id()));
        var menuItems = List.of(
                MenuItem.of(m.menuPinToggle(), () -> store.togglePin(item.peek().id())),
                MenuItem.of(m.menuMuteToggle(), () -> store.toggleMute(item.peek().id())),
                MenuItem.of(m.menuMarkUnread(), () -> store.markUnread(item.peek().id())));
        return BoxWidget.create().style(s -> s.paddingBlock(1f)).child(new ContextMenuWidget(clickable, menuItems));
    }

    /// Builds the central horizontal chat workspace paired with the collapsible right panel.
    private Widget buildWorkspaceAndDrawer(ChatMessages m) {
        var workspace = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                buildChatHeader(m),
                divider(false),
                buildAnnouncementBanner(m),
                ShowWidget.when(() -> store.messageSearchOpen().get(), () -> buildMessageSearchBar(m)),
                FlexLayoutData.grow(1).applyTo(buildTimeline(m)),
                divider(false),
                buildComposerDock(m));

        var chatArea = BoxWidget.create().child(workspace);
        chatArea.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(chatCanvasBg(Theme.from(chatArea.environment())))));

        var drawer = ShowWidget.when(() -> store.rightPanelOpen().get(), () ->
                FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(divider(true), buildInfoDrawer(m)));

        return FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(FlexLayoutData.grow(1).applyTo(chatArea), drawer);
    }

    /// Builds the QQNT horizontal chat header without redundant avatars.
    private Widget buildChatHeader(ChatMessages m) {
        var title = boundText(() -> store.activeConversation().get().title(), 15f, 600, false).maxLines(1);
        var meta = ShowWidget.when(() -> store.activeConversation().get().kind() != ConversationKind.SAVED, () ->
                SwitchWidget.of(Signal.computed(() -> store.activeConversation().get().kind() == ConversationKind.GROUP), isGroup -> {
                    if (isGroup) {
                        return boundText(() -> "(" + store.activeConversation().get().members().size() + ")",
                                13f, 400, true).maxLines(1);
                    }
                    var dot = BoxWidget.create().size(7f, 7f).style(s -> s.rounded(999f)
                            .set(StyleKey.BACKGROUND, Brush.solid(Color.argb8(0xff28c76f))));
                    var status = boundText(() -> {
                        var c = store.activeConversation().get();
                        return store.typingByConversation().get().contains(c.id()) ? m.statusTyping() : c.subtitle();
                    }, 11.5f, 400, true).maxLines(1);
                    return FlexWidget.create(FlexDirection.INLINE).gap(5f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                            .children(dot, status);
                }));

        var searchToggle = TooltipWidget.of(new IconButton(() -> ChatIcons.Icon.SEARCH,
                () -> store.messageSearchOpen().get(), m.tooltipSearchMessages(), this::toggleMessageSearch),
                m::tooltipSearchMessages).placement(TooltipPlacement.BOTTOM);
        var drawerToggle = TooltipWidget.of(new IconButton(() -> ChatIcons.Icon.PANEL,
                () -> store.rightPanelOpen().get(), m.tooltipToggleDrawer(),
                () -> store.rightPanelOpen().set(!store.rightPanelOpen().peek())),
                m::tooltipToggleDrawer).placement(TooltipPlacement.BOTTOM);

        var header = BoxWidget.create().height(50f).child(
                FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        title, meta, FlexLayoutData.grow(1).applyTo(BoxWidget.create()), searchToggle, drawerToggle));
        header.style(s -> s.paddingInline(16f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(header.environment()).palette().surface())));
        return header;
    }

    /// Builds the sleek clickable group announcement bar without a redundant Edit button.
    private Widget buildAnnouncementBanner(ChatMessages m) {
        return ShowWidget.when(() -> {
            var c = store.activeConversation().get();
            return c.kind() == ConversationKind.GROUP && c.announcement() != null
                    && !store.dismissedAnnouncements().get().contains(c.id());
        }, () -> {
            var icon = new VectorIconBox(ChatIcons.Icon.ANNOUNCEMENT, 14f, null);
            var label = TextWidget.bind(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? "" : a.text();
            }).maxLines(1).overflow(TextOverflow.ELLIPSIS).selectable(false);
            label.style(s -> s.fontSize(12f).fontWeight(400)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(label.environment()).palette().textSecondary()));
            var openEdit = new ClickBox(label, this::openAnnouncementDialog);
            var dismissBtn = new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                    m.tooltipDismissAnnouncement(),
                    () -> store.dismissAnnouncement(store.activeConversation().peek().id()));

            var strip = BoxWidget.create().height(34f).child(
                    FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                            icon, FlexLayoutData.grow(1).applyTo(openEdit), dismissBtn));
            strip.style(s -> s.paddingInline(14f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(announcementBg(Theme.from(strip.environment())))));
            return ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(strip, divider(false));
        });
    }

    /// Builds the collapsible inline search strip filtering messages in the active conversation.
    private Widget buildMessageSearchBar(ChatMessages m) {
        var field = SearchFieldWidget.controlled(store.messageSearchQuery(), store.messageSearchQuery()::set)
                .placeholder(m.searchMessagesPlaceholder()).size(ControlSize.S);
        var closeBtn = new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                m.tooltipCloseSearch(), () -> {
                    store.messageSearchOpen().set(false);
                    store.messageSearchQuery().set("");
                });
        var bar = BoxWidget.create().child(FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexLayoutData.grow(1).applyTo(field), closeBtn));
        bar.style(s -> s.paddingInline(14f).paddingBlock(6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(bar.environment()).palette().surfaceSubtle())));
        return ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH).children(bar, divider(false));
    }

    /// Builds the bottom-anchored virtualized horizontal chat message timeline.
    private Widget buildTimeline(ChatMessages m) {
        var list = new VirtualListWidget<>(store.visibleMessages(), ChatMessage::id,
                (item, index) -> buildMessageRow(item, m), 74f, 220f, 24, AnchorGravity.END);
        return BoxWidget.create().style(s -> s.paddingInline(16f).paddingBlock(6f)).child(list);
    }

    /// Builds a single message slot switching cleanly across system notices, incoming bubbles, and outgoing bubbles.
    private Widget buildMessageRow(ReadableSignal<ChatMessage> item, ChatMessages m) {
        return SwitchWidget.of(Signal.computed(() -> item.get().kind() == MessageKind.SYSTEM), isSystem -> {
            if (isSystem) {
                var pill = BoxWidget.create().child(boundText(() -> item.get().text(), 11f, 400, true).maxLines(1));
                pill.style(s -> s.rounded(6f).paddingInline(10f).paddingBlock(3f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(systemPillBg(Theme.from(pill.environment())))));
                return BoxWidget.create().style(s -> s.paddingBlock(6f)).child(
                        RowWidget.create().mainAxisAlignment(MainAxisAlignment.CENTER).children(pill));
            }
            return buildChatBubbleRow(item, m);
        });
    }

    /// Builds an incoming or outgoing chat bubble; omits redundant sender headers in 1-on-1 direct chats.
    private Widget buildChatBubbleRow(ReadableSignal<ChatMessage> item, ChatMessages m) {
        return SwitchWidget.of(Signal.computed(() -> item.get().outgoing()), outgoing -> {
            var avatar = messageAvatar(item, 34f);

            var content = SwitchWidget.of(Signal.computed(() ->
                    !outgoing && store.activeConversation().get().kind() == ConversationKind.GROUP), showSender -> {
                var body = buildMessageBody(item, outgoing);
                if (!showSender) {
                    return ColumnWidget.create().gap(0f)
                            .crossAxisAlignment(outgoing ? CrossAxisAlignment.END : CrossAxisAlignment.START)
                            .children(body);
                }
                var senderName = boundText(() -> item.get().senderName(), 11.5f, 400, true).maxLines(1);
                var roleTag = ShowWidget.when(() -> item.get().senderRole() != MemberRole.MEMBER,
                        () -> roleBadge(() -> item.get().senderRole(), m));
                var headerLine = FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(senderName, roleTag);
                return ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.START)
                        .children(headerLine, body);
            });

            var row = outgoing
                    ? FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.START).children(
                            FlexLayoutData.grow(1).applyTo(BoxWidget.create()), content, avatar)
                    : FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.START).children(
                            avatar, content, FlexLayoutData.grow(1).applyTo(BoxWidget.create()));

            return BoxWidget.create().style(s -> s.paddingBlock(4f))
                    .child(new ContextMenuWidget(row, messageMenuItems(item, m)));
        });
    }

    /// Switches message bodies on kind and media ID so recycled VirtualList rows never show stale images or stickers.
    private Widget buildMessageBody(ReadableSignal<ChatMessage> item, boolean outgoing) {
        return SwitchWidget.of(Signal.computed(() -> {
            var msg = item.get();
            if (msg.kind() == MessageKind.IMAGE || msg.kind() == MessageKind.STICKER) {
                return msg.kind().name() + ":" + (msg.imageId() == null ? 0L : msg.imageId().value());
            }
            return msg.kind().name();
        }), ignored -> switch (item.peek().kind()) {
            case STICKER -> buildStickerBody(item);
            case IMAGE -> buildImageBody(item, outgoing);
            default -> buildTextBody(item, outgoing);
        });
    }

    /// Creates localized context-menu actions reading the live recycled message signal at click time.
    private List<MenuItem> messageMenuItems(ReadableSignal<ChatMessage> item, ChatMessages m) {
        var snapshot = item.peek();
        var actions = new ArrayList<MenuItem>();
        actions.add(MenuItem.of(m.menuReply(), () -> {
            store.setReplyTarget(item.peek());
            focusComposer();
        }));
        actions.add(MenuItem.of(m.menuCopyText(), () -> copyMessageText(item.peek(), m)));
        if (snapshot.kind() == MessageKind.IMAGE && snapshot.imageId() != null) {
            actions.add(MenuItem.of(m.menuPinDesktop(), () -> {
                var current = item.peek();
                if (current.imageId() != null) {
                    screenshot.pinImage(current.imageId(), current.imageWidth(), current.imageHeight(), current.imageLabel());
                }
            }));
        }
        if (snapshot.outgoing()) {
            actions.add(MenuItem.separator());
            actions.add(MenuItem.of(m.menuRecall(), () -> store.recallMessage(item.peek().id())));
        }
        return actions;
    }

    /// Renders a shrink-wrapped text bubble with symmetrical padding and zero phantom quote gaps.
    private Widget buildTextBody(ReadableSignal<ChatMessage> item, boolean outgoing) {
        var bodyContent = SwitchWidget.of(Signal.computed(() -> item.get().replyTo() != null), hasQuote -> {
            var textNode = TextWidget.bind(() -> item.get().text()).selectable(true);
            textNode.style(s -> s.fontSize(13.5f)
                    .bind(StyleKey.FOREGROUND, () -> outgoing
                            ? outgoingBubbleFg(Theme.from(textNode.environment()))
                            : Theme.from(textNode.environment()).palette().textPrimary()));
            if (!hasQuote) return textNode;

            var qBar = BoxWidget.create().size(2.5f, 26f).style(s -> s.rounded(2f)
                    .bind(StyleKey.BACKGROUND, () -> {
                        var t = Theme.from(textNode.environment());
                        return Brush.solid(outgoing
                                ? withAlpha(outgoingBubbleFg(t), 0.72f)
                                : t.palette().accent());
                    }));
            var qAuthor = TextWidget.bind(() -> {
                @Nullable var ref = item.get().replyTo();
                return ref == null ? "" : ref.senderName();
            }).maxLines(1).style(s -> s.fontSize(10.5f).fontWeight(600)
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
            var quoteBox = BoxWidget.create().style(s -> s.rounded(6f).paddingInline(8f).paddingBlock(4f)
                    .bind(StyleKey.BACKGROUND, () -> {
                        var t = Theme.from(textNode.environment());
                        if (!outgoing) return Brush.solid(t.palette().surfaceSubtle());
                        return Brush.solid(t.appearance() == ThemeAppearance.HIGH_CONTRAST
                                ? Color.argb8(0x22000000) : Color.argb8(0x2b0b1f4d));
                    }))
                    .child(FlexWidget.create(FlexDirection.INLINE).gap(7f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                            .children(qBar, ColumnWidget.create().gap(1f).children(qAuthor, qText)));

            return ColumnWidget.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.START)
                    .children(quoteBox, textNode);
        });

        var bubble = BoxWidget.create().child(new MaxExtentBox(396f, false, bodyContent));
        bubble.style(s -> s.rounded(10f).paddingInline(12f).paddingBlock(8f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(bubbleBg(Theme.from(bubble.environment()), outgoing)))
                .bind(StyleKey.BORDER_COLOR, () -> bubbleBorderColor(Theme.from(bubble.environment()), outgoing))
                .bind(StyleKey.BORDER_WIDTH, () -> outgoing || Theme.from(bubble.environment()).appearance() == ThemeAppearance.LIGHT ? 0f : 1f));
        return bubble;
    }

    /// Renders a clickable rounded image attachment with optional caption and zero empty header gaps.
    private Widget buildImageBody(ReadableSignal<ChatMessage> item, boolean outgoing) {
        var msg = item.peek();
        int srcW = Math.max(1, msg.imageWidth());
        int srcH = Math.max(1, msg.imageHeight());
        float maxW = 264f;
        float maxH = 166f;
        float ratio = Math.min(1f, Math.min(maxW / srcW, maxH / srcH));
        float w = Math.max(120f, Math.round(srcW * ratio));
        float h = Math.max(80f, Math.round(srcH * ratio));
        var body = SwitchWidget.of(Signal.computed(() -> !item.get().text().isBlank()), hasCaption -> {
            var clickable = buildClickableImageFrame(item, srcW, srcH, w, h);
            if (!hasCaption) return clickable;
            var caption = TextWidget.bind(() -> item.get().text());
            caption.style(s -> s.fontSize(13f)
                    .bind(StyleKey.FOREGROUND, () -> outgoing
                            ? outgoingBubbleFg(Theme.from(caption.environment()))
                            : Theme.from(caption.environment()).palette().textPrimary()));
            return ColumnWidget.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.START)
                    .children(new MaxExtentBox(w, false, caption), clickable);
        });

        var bubble = BoxWidget.create().child(body);
        bubble.style(s -> s.rounded(10f).paddingInline(8f).paddingBlock(8f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(bubbleBg(Theme.from(bubble.environment()), outgoing)))
                .bind(StyleKey.BORDER_COLOR, () -> bubbleBorderColor(Theme.from(bubble.environment()), outgoing))
                .bind(StyleKey.BORDER_WIDTH, () -> outgoing || Theme.from(bubble.environment()).appearance() == ThemeAppearance.LIGHT ? 0f : 1f));
        return bubble;
    }

    /// Creates a fresh clickable rounded image thumbnail inside lazy switcher branches.
    private Widget buildClickableImageFrame(ReadableSignal<ChatMessage> item, int srcW, int srcH, float w, float h) {
        var msg = item.peek();
        var image = ImageWidget.of(Objects.requireNonNull(msg.imageId()), new Size(srcW, srcH)).fit(ImageFit.CONTAIN);
        var imageFrame = BoxWidget.create().size(w, h).clipContent(true)
                .style(s -> s.rounded(8f).cursor(CursorShape.POINTER)).child(image);
        var clickable = new ClickBox(imageFrame, () -> store.openLightbox(item.peek()));
        clickable.style(s -> s.cursor(CursorShape.POINTER));
        return clickable;
    }

    /// Renders a frameless 104x104 procedural sticker.
    private Widget buildStickerBody(ReadableSignal<ChatMessage> item) {
        var msg = item.peek();
        int srcW = Math.max(1, msg.imageWidth());
        int srcH = Math.max(1, msg.imageHeight());
        return BoxWidget.create().size(104f, 104f).clipContent(true)
                .child(ImageWidget.of(Objects.requireNonNull(msg.imageId()), new Size(srcW, srcH)).fit(ImageFit.CONTAIN));
    }

    /// Builds the frameless QQNT composer dock with icon toolbar, screenshot split-chevron, chromeless editor, and Send button.
    private Widget buildComposerDock(ChatMessages m) {
        var toolbar = buildComposerToolbar(m, false);
        var editorBox = BoxWidget.create().height(76f).child(buildComposerEditor());
        var sendBtn = BoxWidget.create().width(76f).child(
                ActionButtonWidget.of(m.btnSend(), this::submitComposer)
                        .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL));
        var footer = FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexLayoutData.grow(1).applyTo(BoxWidget.create()), sendBtn);

        var dock = BoxWidget.create().child(
                ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(buildReplyBar(m), buildAttachmentStrip(m), toolbar, editorBox, footer));
        dock.style(s -> s.paddingInline(14f).paddingBlock(8f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(dock.environment()).palette().surface())));
        return dock;
    }

    /// Builds the icon-only composer toolbar shared between horizontal and vertical layouts.
    private Widget buildComposerToolbar(ChatMessages m, boolean vertical) {
        var placement = vertical ? TooltipPlacement.RIGHT : TooltipPlacement.TOP;

        var emojiHolder = new Widget[1];
        var emojiIcon = new IconButton(() -> ChatIcons.Icon.EMOJI,
                () -> {
                    var p = activePopover.get();
                    return p != null && p.id().equals("emoji");
                }, m.btnEmoji(), () -> {
                    if (emojiHolder[0] != null) toggleEmojiPopover(emojiHolder[0], m, vertical);
                });
        emojiHolder[0] = emojiIcon;

        var shotIcon = new IconButton(() -> ChatIcons.Icon.SCREENSHOT, () -> false, m.btnScreenshot(),
                () -> screenshot.startCapture(store.hideWindowOnCapture().peek()));
        var chevronHolder = new Widget[1];
        var chevronIcon = new SmallIconButton(ChatIcons.Icon.CHEVRON_DOWN, vertical ? 28f : 18f, vertical ? 18f : 28f,
                m.btnScreenshot(), () -> {
                    if (chevronHolder[0] != null) toggleCaptureOptionsPopover(chevronHolder[0], m, vertical);
                });
        chevronHolder[0] = chevronIcon;
        var splitShot = FlexWidget.create(FlexDirection.INLINE).gap(0f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(shotIcon, chevronIcon);

        var imageIcon = new IconButton(() -> ChatIcons.Icon.IMAGE, () -> false, m.btnImage(),
                () -> chooseImageFile(m));

        var strip = FlexWidget.create(FlexDirection.INLINE).gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                TooltipWidget.of(emojiIcon, m::btnEmoji).placement(placement),
                TooltipWidget.of(splitShot, m::btnScreenshot).placement(placement),
                TooltipWidget.of(imageIcon, m::btnImage).placement(placement));
        return vertical ? strip : BoxWidget.create().height(34f).child(strip);
    }

    /// Toggles the compact auto-sized popover exposing screenshot capture options.
    private void toggleCaptureOptionsPopover(Widget anchorWidget, ChatMessages m, boolean vertical) {
        togglePopover("capture-options", anchorWidget,
                vertical ? PopoverPlacement.LEFT_TOP : PopoverPlacement.ABOVE_START,
                () -> buildCaptureOptionsCard(m));
    }

    /// Builds the auto-sized Spectrum-styled screenshot options popover card.
    private Widget buildCaptureOptionsCard(ChatMessages m) {
        var hideRow = buildToggleMenuRow(m.menuHideOnCapture(),
                store.hideWindowOnCapture()::get,
                () -> store.hideWindowOnCapture().set(!store.hideWindowOnCapture().peek()));
        var hotkeyRow = buildToggleMenuRow(m.menuGlobalHotkey(),
                store.globalShortcutActive()::get,
                () -> {
                    dismissPopover();
                    toggleGlobalHotkey(m);
                });
        var card = BoxWidget.create().child(new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                ColumnWidget.create().gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(hideRow, hotkeyRow)));
        stylePopoverCard(card, 8f, 4f, 4f);
        return card;
    }

    /// Builds one compact checkable menu row with reliable hover highlighting.
    private Widget buildToggleMenuRow(String label, Supplier<Boolean> checked, Runnable onToggle) {
        var hovered = Signal.ofBoolean(false);
        var row = BoxWidget.create();
        row.style(s -> s.rounded(6f).paddingInline(10f).paddingBlock(6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(hovered.get()
                        ? Theme.from(row.environment()).palette().surfaceHover()
                        : Color.TRANSPARENT)));
        row.child(RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                SwitchWidget.of(Signal.computed(checked), on ->
                        on ? new VectorIconBox(ChatIcons.Icon.CHECK, 13f, null) : BoxWidget.create().size(13f, 13f)),
                TextWidget.of(label).maxLines(1).style(s -> s.fontSize(12.5f)
                        .bind(StyleKey.FOREGROUND, () -> Theme.from(row.environment()).palette().textPrimary()))));
        return new ClickBox(row, hovered, onToggle);
    }

    /// Creates and binds the frameless shared composer `TextEditor`.
    private TextEditorWidget buildComposerEditor() {
        var editor = new TextEditorWidget(composerDoc).showLineNumbers(false).chromeless(true);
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
        return editor;
    }

    /// Builds the optional reply preview bar above the composer.
    private Widget buildReplyBar(ChatMessages m) {
        return ShowWidget.when(() -> store.replyTarget().get() != null, () -> {
            var label = TextWidget.bind(() -> {
                @Nullable var ref = store.replyTarget().get();
                return ref == null ? "" : m.replyingTo(ref.senderName(), ref.preview());
            }).maxLines(1).overflow(TextOverflow.ELLIPSIS);
            label.style(s -> s.fontSize(11.5f)
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(label.environment()).palette().textSecondary()));
            var cancel = new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false, m.tooltipCancelReply(), store::cancelReply);
            return BoxWidget.create().style(s -> s.rounded(6f).paddingInline(8f).paddingBlock(4f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(barEnv(label)).palette().surfaceSubtle())))
                    .child(FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                            .children(FlexLayoutData.grow(1).applyTo(label), cancel));
        });
    }

    /// Builds the optional staged attachment thumbnail strip.
    private Widget buildAttachmentStrip(ChatMessages m) {
        return ShowWidget.when(() -> !store.pendingAttachments().get().isEmpty(), () ->
                SwitchWidget.of(store.pendingAttachments(), list -> {
                    var chips = new ArrayList<Widget>(list.size());
                    for (var att : list) {
                        var thumb = BoxWidget.create().size(40f, 40f).clipContent(true).style(s -> s.rounded(6f))
                                .child(ImageWidget.of(att.imageId(),
                                        new Size(Math.max(1, att.width()), Math.max(1, att.height()))).fit(ImageFit.COVER));
                        var name = text(att.label(), 11.5f, 500, false).maxLines(1);
                        var remove = new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                                m.tooltipRemoveAttachment(), () -> store.removeAttachment(att.id()));
                        var chip = BoxWidget.create().style(s -> s.rounded(8f).paddingInline(6f).paddingBlock(4f).borderWidth(1f)
                                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(name.environment()).palette().surfaceSubtle()))
                                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(name.environment()).palette().borderSubtle()))
                                .child(FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                        .children(thumb, name, remove));
                        chips.add(chip);
                    }
                    return ScrollViewWidget.of(FlexWidget.create(FlexDirection.INLINE).gap(8f)
                            .children(chips.toArray(Widget[]::new))).fitHeight(true);
                }));
    }

    /// Builds the compact QQNT right group drawer starting directly with announcement, media, and dense member rows.
    private Widget buildInfoDrawer(ChatMessages m) {
        var announcementSection = ShowWidget.when(() -> store.activeConversation().get().kind() == ConversationKind.GROUP, () -> {
            var body = boundText(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? m.announcementEmpty() : a.text();
            }, 12f, 400, true).maxLines(4);
            var meta = boundText(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? "" : a.authorName() + " · " + a.updatedAt();
            }, 10.5f, 400, true).maxLines(1);
            return ColumnWidget.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                    FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                            text(m.sectionAnnouncement(), 12f, 600, false),
                            FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                            ActionButtonWidget.of(m.btnEdit(), this::openAnnouncementDialog)
                                    .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.QUIET)),
                    body,
                    meta);
        });

        var mediaSection = ShowWidget.when(() -> !store.sharedMediaMessages().get().isEmpty(), () ->
                SwitchWidget.of(store.sharedMediaMessages(), media -> {
                    var thumbs = new ArrayList<Widget>();
                    int limit = Math.min(media.size(), 6);
                    for (int i = 0; i < limit; i++) {
                        var msg = media.get(media.size() - 1 - i);
                        var id = Objects.requireNonNull(msg.imageId());
                        var tile = BoxWidget.create().size(60f, 42f).clipContent(true)
                                .style(s -> s.rounded(6f).cursor(CursorShape.POINTER))
                                .child(ImageWidget.of(id,
                                        new Size(Math.max(1, msg.imageWidth()), Math.max(1, msg.imageHeight()))).fit(ImageFit.COVER));
                        var thumb = new ClickBox(tile, () -> store.openLightbox(msg));
                        thumb.style(s -> s.cursor(CursorShape.POINTER));
                        thumbs.add(thumb);
                    }
                    return ColumnWidget.create().gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                            text(m.sectionSharedMedia(media.size()), 12f, 600, false),
                            FlexWidget.create(FlexDirection.INLINE).gap(6f).children(thumbs.toArray(Widget[]::new)));
                }));

        var membersHeader = boundText(() -> m.sectionMembersCount(store.activeConversation().get().members().size()),
                12f, 600, false).maxLines(1);
        var memberSearch = SearchFieldWidget.controlled(store.memberSearchQuery(), store.memberSearchQuery()::set)
                .placeholder(m.searchMembers()).size(ControlSize.S);
        var memberList = new VirtualListWidget<>(store.filteredMembers(), Member::id,
                (item, index) -> buildMemberRow(item, m), 34f, 68f, 20, AnchorGravity.START);

        var drawer = BoxWidget.create().width(224f).child(
                ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        announcementSection,
                        ShowWidget.when(() -> store.activeConversation().get().kind() == ConversationKind.GROUP, () -> divider(false)),
                        mediaSection,
                        ShowWidget.when(() -> !store.sharedMediaMessages().get().isEmpty(), () -> divider(false)),
                        membersHeader,
                        memberSearch,
                        FlexLayoutData.grow(1).applyTo(memberList)));
        drawer.style(s -> s.paddingInline(12f).paddingBlock(12f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(drawer.environment()).palette().surface())));
        return drawer;
    }

    /// Builds one compact QQNT member row with 24px avatar, single-line name, and subtle role pill.
    private Widget buildMemberRow(ReadableSignal<Member> item, ChatMessages m) {
        var avatar = memberAvatar(item, 24f);
        var name = boundText(() -> item.get().name(), 12.5f, 400, false).maxLines(1).overflow(TextOverflow.ELLIPSIS);
        var role = ShowWidget.when(() -> item.get().role() != MemberRole.MEMBER,
                () -> roleBadge(() -> item.get().role(), m));
        var hovered = Signal.ofBoolean(false);
        var row = BoxWidget.create().height(34f);
        row.style(s -> s.rounded(6f).paddingInline(6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(hovered.get()
                        ? Theme.from(row.environment()).palette().surfaceHover()
                        : Color.TRANSPARENT)));
        row.child(FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                avatar, FlexLayoutData.grow(1).applyTo(name), role));
        var clickable = new ClickBox(row, hovered, () -> insertText("@" + item.peek().name() + " "));
        return new ContextMenuWidget(clickable, List.of(
                MenuItem.of(m.menuMention(), () -> insertText("@" + item.peek().name() + " ")),
                MenuItem.of(m.menuDirectMessage(), () -> {
                    String id = item.peek().id();
                    if (id.equals("maya") || id.equals("devon")) store.selectConversation(id);
                    else store.notifyInfo(m.toastThreadNote(item.peek().name()));
                })));
    }

    /// Builds the vertical-LR Mongolian chat workspace flowing left-to-right.
    private Widget buildVerticalWorkspace(ChatMessages m) {
        var header = BoxWidget.create().width(48f).child(
                FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        boundText(() -> store.activeConversation().get().title(), 14f, 600, false).maxLines(1),
                        ShowWidget.when(() -> store.activeConversation().get().kind() == ConversationKind.GROUP, () ->
                                boundText(() -> "(" + store.activeConversation().get().members().size() + ")",
                                        12f, 400, true).maxLines(1)),
                        FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                        new IconButton(() -> ChatIcons.Icon.SEARCH, () -> store.messageSearchOpen().get(),
                                m.tooltipSearchMessages(), this::toggleMessageSearch),
                        new IconButton(() -> ChatIcons.Icon.PANEL, () -> store.rightPanelOpen().get(),
                                m.tooltipToggleDrawer(), () -> store.rightPanelOpen().set(!store.rightPanelOpen().peek()))));
        header.style(s -> s.paddingBlock(6f).paddingInline(12f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(header.environment()).palette().surface())));

        var announcement = ShowWidget.when(() -> {
            var c = store.activeConversation().get();
            return c.kind() == ConversationKind.GROUP && c.announcement() != null
                    && !store.dismissedAnnouncements().get().contains(c.id());
        }, () -> {
            var label = TextWidget.bind(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? "" : a.text();
            }).maxLines(1).overflow(TextOverflow.ELLIPSIS).selectable(false)
                    .style(s -> s.fontSize(11.5f).fontWeight(400)
                            .bind(StyleKey.FOREGROUND, () -> Theme.from(header.environment()).palette().textSecondary()));
            var strip = BoxWidget.create().width(38f).child(
                    FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                            new VectorIconBox(ChatIcons.Icon.ANNOUNCEMENT, 14f, null),
                            FlexLayoutData.grow(1).applyTo(new ClickBox(label, this::openAnnouncementDialog)),
                            new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                                    m.tooltipDismissAnnouncement(),
                                    () -> store.dismissAnnouncement(store.activeConversation().peek().id()))));
            strip.style(s -> s.paddingBlock(4f).paddingInline(10f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(announcementBg(Theme.from(strip.environment())))));
            return FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(strip, divider(true));
        });

        var searchBar = ShowWidget.when(() -> store.messageSearchOpen().get(), () -> {
            var strip = BoxWidget.create().width(40f).child(
                    FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                            FlexLayoutData.grow(1).applyTo(SearchFieldWidget.controlled(store.messageSearchQuery(), store.messageSearchQuery()::set)
                                    .placeholder(m.searchMessagesPlaceholder()).size(ControlSize.S)),
                            new IconButton(() -> ChatIcons.Icon.CLOSE, () -> false, m.tooltipCloseSearch(),
                                    () -> {
                                        store.messageSearchOpen().set(false);
                                        store.messageSearchQuery().set("");
                                    })));
            strip.style(s -> s.paddingBlock(4f).paddingInline(10f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(strip.environment()).palette().surfaceSubtle())));
            return FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(strip, divider(true));
        });

        var workspace = FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                header,
                divider(true),
                announcement,
                searchBar,
                FlexLayoutData.grow(1).applyTo(buildVerticalTimeline(m)),
                divider(true),
                buildVerticalComposerDock(m));
        var box = BoxWidget.create().child(workspace);
        box.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(chatCanvasBg(Theme.from(box.environment())))));
        return box;
    }

    /// Builds the horizontally scrolling vertical-column message timeline for Mongolian.
    private Widget buildVerticalTimeline(ChatMessages m) {
        var columns = SwitchWidget.of(store.visibleMessages(), list -> {
            var nodes = new ArrayList<Widget>(list.size());
            for (var msg : list) nodes.add(buildVerticalMessageColumn(msg, m));
            return FlexWidget.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(nodes.toArray(Widget[]::new));
        });
        return ScrollViewWidget.of(BoxWidget.create().style(s -> s.paddingInline(12f).paddingBlock(12f)).child(columns))
                .fitHeight(true);
    }

    /// Renders one message column inside the vertical Mongolian timeline.
    private Widget buildVerticalMessageColumn(ChatMessage msg, ChatMessages m) {
        if (msg.kind() == MessageKind.SYSTEM) {
            var pill = BoxWidget.create().child(text(msg.text(), 11f, 400, true).maxLines(1));
            pill.style(s -> s.rounded(6f).paddingBlock(10f).paddingInline(5f)
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(systemPillBg(Theme.from(pill.environment())))));
            return FlexWidget.create(FlexDirection.INLINE).mainAxisAlignment(MainAxisAlignment.CENTER).children(pill);
        }
        boolean outgoing = msg.outgoing();
        var avatar = chatAvatar(32f, msg.senderInitials(), msg.senderColorStart(), msg.senderColorEnd(), null, true);

        Widget body = switch (msg.kind()) {
            case STICKER -> BoxWidget.create().size(92f, 92f).clipContent(true)
                    .child(ImageWidget.of(Objects.requireNonNull(msg.imageId()),
                            new Size(Math.max(1, msg.imageWidth()), Math.max(1, msg.imageHeight()))).fit(ImageFit.CONTAIN));
            case IMAGE -> buildVerticalImageBubble(msg, outgoing);
            default -> buildVerticalTextBubble(msg, outgoing);
        };
        boolean showSender = !outgoing && store.activeConversation().peek().kind() == ConversationKind.GROUP;
        Widget content = showSender
                ? FlexWidget.create(FlexDirection.BLOCK).gap(4f).crossAxisAlignment(CrossAxisAlignment.START)
                        .children(text(msg.senderName(), 11f, 400, true).maxLines(1), body)
                : body;
        var column = outgoing
                ? FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.START)
                        .children(FlexLayoutData.grow(1).applyTo(BoxWidget.create()), content, avatar)
                : FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.START)
                        .children(avatar, content, FlexLayoutData.grow(1).applyTo(BoxWidget.create()));
        return new ContextMenuWidget(column, messageMenuItems(Signal.of(msg), m));
    }

    /// Renders a shrink-wrapped vertical Mongolian text bubble wrapping across horizontal columns.
    private Widget buildVerticalTextBubble(ChatMessage msg, boolean outgoing) {
        var textNode = TextWidget.of(msg.text()).selectable(true);
        textNode.style(s -> s.fontSize(12.5f)
                .bind(StyleKey.FOREGROUND, () -> outgoing
                        ? outgoingBubbleFg(Theme.from(textNode.environment()))
                        : Theme.from(textNode.environment()).palette().textPrimary()));
        var bubble = BoxWidget.create().child(new MaxExtentBox(320f, true, textNode));
        bubble.style(s -> s.rounded(10f).paddingInline(10f).paddingBlock(9f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(bubbleBg(Theme.from(bubble.environment()), outgoing)))
                .bind(StyleKey.BORDER_COLOR, () -> bubbleBorderColor(Theme.from(bubble.environment()), outgoing))
                .bind(StyleKey.BORDER_WIDTH, () -> outgoing || Theme.from(bubble.environment()).appearance() == ThemeAppearance.LIGHT ? 0f : 1f));
        return bubble;
    }

    /// Renders an image attachment bubble in vertical Mongolian mode.
    private Widget buildVerticalImageBubble(ChatMessage msg, boolean outgoing) {
        int srcW = Math.max(1, msg.imageWidth());
        int srcH = Math.max(1, msg.imageHeight());
        float ratio = Math.min(1f, Math.min(200f / srcW, 136f / srcH));
        float w = Math.max(110f, Math.round(srcW * ratio));
        float h = Math.max(80f, Math.round(srcH * ratio));
        var frame = BoxWidget.create().size(w, h).clipContent(true)
                .style(s -> s.rounded(8f).cursor(CursorShape.POINTER))
                .child(ImageWidget.of(Objects.requireNonNull(msg.imageId()), new Size(srcW, srcH)).fit(ImageFit.CONTAIN));
        var clickable = new ClickBox(frame, () -> store.openLightbox(msg));
        clickable.style(s -> s.cursor(CursorShape.POINTER));
        Widget body = msg.text().isBlank() ? clickable
                : FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.START).children(
                        new MaxExtentBox(150f, true, TextWidget.of(msg.text()).style(s -> s.fontSize(12f)
                                .bind(StyleKey.FOREGROUND, () -> outgoing
                                        ? outgoingBubbleFg(Theme.from(frame.environment()))
                                        : Theme.from(frame.environment()).palette().textPrimary()))),
                        clickable);
        var bubble = BoxWidget.create().child(body);
        bubble.style(s -> s.rounded(10f).paddingInline(8f).paddingBlock(8f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(bubbleBg(Theme.from(bubble.environment()), outgoing)))
                .bind(StyleKey.BORDER_COLOR, () -> bubbleBorderColor(Theme.from(bubble.environment()), outgoing))
                .bind(StyleKey.BORDER_WIDTH, () -> outgoing || Theme.from(bubble.environment()).appearance() == ThemeAppearance.LIGHT ? 0f : 1f));
        return bubble;
    }

    /// Builds the frameless vertical Mongolian composer dock anchored along the trailing edge.
    private Widget buildVerticalComposerDock(ChatMessages m) {
        var toolbar = BoxWidget.create().width(34f).child(
                ScrollViewWidget.of(buildComposerToolbar(m, true)).fitWidth(true));
        var editorBox = BoxWidget.create().width(56f).child(buildComposerEditor());
        var sendBtn = ActionButtonWidget.of(m.btnSend(), this::submitComposer)
                .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL);
        var footer = BoxWidget.create().width(34f).child(
                FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexLayoutData.grow(1).applyTo(BoxWidget.create()), sendBtn));

        var replyCol = ShowWidget.when(() -> store.replyTarget().get() != null,
                () -> FlexWidget.create(FlexDirection.BLOCK).gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(BoxWidget.create().width(32f).child(buildReplyBar(m)), BoxWidget.create().width(4f)));
        var attachCol = ShowWidget.when(() -> !store.pendingAttachments().get().isEmpty(),
                () -> FlexWidget.create(FlexDirection.BLOCK).gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(BoxWidget.create().width(58f).child(buildAttachmentStrip(m)), BoxWidget.create().width(4f)));

        var dock = BoxWidget.create().child(
                FlexWidget.create(FlexDirection.BLOCK).gap(0f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(replyCol, attachCol, toolbar, BoxWidget.create().width(4f),
                                editorBox, BoxWidget.create().width(4f), footer));
        dock.style(s -> s.paddingInline(10f).paddingBlock(6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(dock.environment()).palette().surface())));
        return dock;
    }

    /// Builds the compact vertical-LR info drawer for Mongolian without redundant profile cards.
    private Widget buildVerticalInfoDrawer(ChatMessages m) {
        var announcementCard = ShowWidget.when(() -> store.activeConversation().get().kind() == ConversationKind.GROUP, () ->
                BoxWidget.create().style(s -> s.paddingInline(4f).paddingBlock(4f))
                        .child(FlexWidget.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                                FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                        text(m.sectionAnnouncement(), 11.5f, 600, false).maxLines(1),
                                        FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                                        ActionButtonWidget.of(m.btnEdit(), this::openAnnouncementDialog)
                                                .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.QUIET)),
                                boundText(() -> {
                                    @Nullable var a = store.activeConversation().get().announcement();
                                    return a == null ? m.announcementEmpty() : a.text();
                                }, 11f, 400, true).maxLines(6))));
        var memberColumns = SwitchWidget.of(store.filteredMembers(), members -> {
            var cols = new ArrayList<Widget>(members.size());
            for (var member : members) {
                var hovered = Signal.ofBoolean(false);
                var col = BoxWidget.create();
                col.style(s -> s.rounded(6f).paddingInline(4f).paddingBlock(5f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(hovered.get()
                                ? Theme.from(col.environment()).palette().surfaceHover()
                                : Color.TRANSPARENT)));
                col.child(FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        chatAvatar(24f, member.initials(), member.avatarStart(), member.avatarEnd(),
                                member.status(), false),
                        text(member.name(), 11.5f, 400, false).maxLines(1)));
                cols.add(new ClickBox(col, hovered, () -> insertText("@" + member.name() + " ")));
            }
            return FlexWidget.create(FlexDirection.BLOCK).gap(4f).children(cols.toArray(Widget[]::new));
        });
        var content = FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                announcementCard,
                divider(true),
                boundText(() -> m.sectionMembersCount(store.activeConversation().get().members().size()),
                        11.5f, 600, false).maxLines(1),
                memberColumns);
        var drawer = BoxWidget.create().width(220f).child(
                ScrollViewWidget.of(BoxWidget.create().style(s -> s.paddingInline(10f).paddingBlock(8f)).child(content))
                        .fitHeight(true));
        drawer.style(s -> s.bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(drawer.environment()).palette().surface())));
        return drawer;
    }

    /// Toggles the collapsible in-conversation message search strip.
    private void toggleMessageSearch() {
        boolean next = !store.messageSearchOpen().peek();
        store.messageSearchOpen().set(next);
        if (!next) store.messageSearchQuery().set("");
    }

    /// Builds the full-window image lightbox overlay with copy, pin, save, and close controls.
    private Widget buildLightbox(ChatMessages m) {
        return ShowWidget.when(() -> store.lightboxImage().get() != null, () -> {
            var img = Objects.requireNonNull(store.lightboxImage().peek());
            float maxW = 780f;
            float maxH = 520f;
            float ratio = Math.min(1f, Math.min(maxW / Math.max(1, img.width()), maxH / Math.max(1, img.height())));
            float w = Math.max(240f, Math.round(img.width() * ratio));
            float h = Math.max(180f, Math.round(img.height() * ratio));
            var preview = BoxWidget.create().size(w, h).clipContent(true).style(s -> s.rounded(10f))
                    .child(ImageWidget.of(img.imageId(),
                            new Size(Math.max(1, img.width()), Math.max(1, img.height()))).fit(ImageFit.CONTAIN));
            var header = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                    text(img.label(), 13f, 600, false),
                    FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                    ActionButtonWidget.of(m.btnCopy(), () -> copyImage(img.imageId(), m))
                            .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButtonWidget.of(m.btnPin(), () -> {
                        screenshot.pinImage(img.imageId(), img.width(), img.height(), img.label());
                        store.closeLightbox();
                    }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButtonWidget.of(m.btnSavePng(), () -> saveLightboxImage(img, m))
                            .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButtonWidget.of(m.btnClose(), store::closeLightbox)
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL));
            var card = BoxWidget.create().style(s -> s.rounded(14f).paddingInline(16f).paddingBlock(14f)
                    .set(StyleKey.SHADOW, Shadow.outer(0f, 16f, 40f, -4f, Color.argb8(0x66000000)))
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(preview.environment()).palette().surfaceElevated())))
                    .child(new EnvironmentProvider(
                            Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                            ColumnWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(header, preview)));
            return new FullViewportScrim(card, store::closeLightbox);
        });
    }

    /// Toggles the anchored Emoji & Stickers popover next to the Emoji button.
    private void toggleEmojiPopover(Widget anchorWidget, ChatMessages m, boolean vertical) {
        togglePopover("emoji", anchorWidget,
                vertical ? PopoverPlacement.LEFT_TOP : PopoverPlacement.ABOVE_START,
                () -> buildEmojiPopoverCard(m));
    }

    /// Builds the tabbed Emoji & Stickers popover card creating fresh grids on every tab activation.
    private Widget buildEmojiPopoverCard(ChatMessages m) {
        var tabs = TabsWidget.of(List.of(
                TabItem.of("emoji", m.tabEmoji(), () -> buildEmojiGrid()),
                TabItem.of("stickers", m.tabStickers(), () -> buildStickerGrid(m))), "emoji");
        var popupCard = BoxWidget.create().size(312f, 286f).clipContent(true)
                .child(new EnvironmentProvider(
                        Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), tabs));
        stylePopoverCard(popupCard, 12f, 0f, 0f);
        return popupCard;
    }

    /// Builds a fresh emoji grid with hover highlights for the Emoji tab.
    private Widget buildEmojiGrid() {
        var emojiRows = new ArrayList<Widget>();
        for (int r = 0; r < EMOJIS.size(); r += 6) {
            var cells = new ArrayList<Widget>();
            for (int c = 0; c < 6 && r + c < EMOJIS.size(); c++) {
                String glyph = EMOJIS.get(r + c);
                var hovered = Signal.ofBoolean(false);
                var btn = BoxWidget.create().size(44f, 40f);
                btn.style(s -> s.rounded(8f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(hovered.get()
                                ? Theme.from(btn.environment()).palette().surfaceHover()
                                : Color.TRANSPARENT)));
                btn.child(RowWidget.create().mainAxisAlignment(MainAxisAlignment.CENTER)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(TextWidget.of(glyph).style(s -> s.fontSize(20f))));
                cells.add(new ClickBox(btn, hovered, () -> {
                    insertText(glyph);
                    dismissPopover();
                }));
            }
            emojiRows.add(RowWidget.create().gap(4f).children(cells.toArray(Widget[]::new)));
        }
        return BoxWidget.create().style(s -> s.paddingInline(10f).paddingBlock(10f))
                .child(ColumnWidget.create().gap(4f).children(emojiRows.toArray(Widget[]::new)));
    }

    /// Builds a fresh sticker grid with hover highlights for the Stickers tab.
    private Widget buildStickerGrid(ChatMessages m) {
        var localizedStickers = assets.localizedStickers(m);
        var stickerRows = new ArrayList<Widget>();
        for (int r = 0; r < localizedStickers.size(); r += 4) {
            var cells = new ArrayList<Widget>();
            for (int c = 0; c < 4 && r + c < localizedStickers.size(); c++) {
                var st = localizedStickers.get(r + c);
                var hovered = Signal.ofBoolean(false);
                var tile = BoxWidget.create();
                tile.style(s -> s.rounded(8f).paddingInline(6f).paddingBlock(6f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(hovered.get()
                                ? Theme.from(tile.environment()).palette().surfaceHover()
                                : Color.TRANSPARENT)));
                tile.child(ColumnWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        BoxWidget.create().size(56f, 56f).clipContent(true).child(
                                ImageWidget.of(st.imageId(), new Size(ChatAssets.STICKER_SIZE, ChatAssets.STICKER_SIZE))
                                        .fit(ImageFit.CONTAIN)),
                        text(st.label(), 10.5f, 500, true).maxLines(1)));
                cells.add(new ClickBox(tile, hovered, () -> {
                    store.sendSticker(st, this::scheduleAutoReply);
                    dismissPopover();
                }));
            }
            stickerRows.add(RowWidget.create().gap(6f).children(cells.toArray(Widget[]::new)));
        }
        return BoxWidget.create().style(s -> s.paddingInline(10f).paddingBlock(10f))
                .child(ColumnWidget.create().gap(6f).children(stickerRows.toArray(Widget[]::new)));
    }

    /// Opens the Edit Group Announcement modal pre-populated with the active group notice.
    private void openAnnouncementDialog() {
        @Nullable var current = store.activeConversation().peek().announcement();
        announcementDraft.set(current == null ? "" : current.text());
        announcementDialog.open();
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
        int start = composerEditor == null ? composerDoc.snapshot().length() : composerEditor.selectionStartUTF16();
        int end = composerEditor == null ? start : composerEditor.selectionEndUTF16();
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

    /// Attaches a completed screenshot directly to the active chat conversation.
    private void deliverScreenshot(ExampleImageRegistry.RegisteredImage image) {
        store.addAttachment(image, "screenshot-" + image.width() + "x" + image.height() + ".png");
        store.sendMessage("", this::scheduleAutoReply);
        store.notifySuccess(store.messages().toastScreenshotSent(image.width(), image.height()));
    }

    /// Schedules a simulated typing indicator followed by a local contact reply.
    private void scheduleAutoReply(ChatStore.ReplyPlan plan) {
        if (!ctx.interactive() || closed) return;
        var scheduler = replyScheduler();
        scheduler.schedule(() -> ctx.host().eventLoop().post(() -> {
            if (!closed) ctx.session().runtime().runEventBatch(() -> store.setTyping(plan.conversationId(), true));
        }), 300L, TimeUnit.MILLISECONDS);
        scheduler.schedule(() -> ctx.host().eventLoop().post(() -> {
            if (!closed) ctx.session().runtime().runEventBatch(() -> store.deliverReply(plan));
        }), 1150L, TimeUnit.MILLISECONDS);
    }

    /// Lazily allocates the simulated-reply daemon scheduler.
    private ScheduledExecutorService replyScheduler() {
        var timer = replyTimer;
        if (timer == null) {
            timer = Executors.newSingleThreadScheduledExecutor(r -> {
                var t = new Thread(r, "oruto-chat-replies");
                t.setDaemon(true);
                return t;
            });
            replyTimer = timer;
        }
        return timer;
    }

    /// Opens an asynchronous OS file dialog to attach local images.
    private void chooseImageFile(ChatMessages m) {
        @Nullable var root = ctx.session().runtime().root();
        if (root == null) return;
        @Nullable var dialogs = root.environment().get(Environment.FILE_DIALOG);
        if (dialogs == null) {
            store.notifyWarning(m.toastFilePickerUnavailable());
            return;
        }
        var filter = new FileFilter(m.dlgFilterImages(), List.of("png", "jpg", "jpeg", "webp", "bmp", "qoi"));
        dialogs.showFileDialog(ctx.window(), FileDialogRequest.open(m.dlgAttachImage(), filter))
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
                        store.notifyInfo(store.messages().toastAttached(label));
                    });
                });
            } catch (IOException | RuntimeException failure) {
                ctx.host().eventLoop().post(() -> {
                    if (!closed) {
                        ctx.session().runtime().runEventBatch(() ->
                                store.notifyWarning(store.messages().toastReadImageFailed()));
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
                        if (closed) {
                            ctx.images().release(registered.id());
                            return;
                        }
                        ctx.session().runtime().runEventBatch(() -> {
                            store.addAttachment(registered, "clipboard-image.png");
                            store.notifyInfo(store.messages().toastClipboardPasted());
                        });
                    });
                } catch (RuntimeException ignored) {
                    // Ignore non-decodable clipboard payloads silently.
                }
            });
        });
        return false;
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
                @Nullable var fileName = path.getFileName();
                if (fileName == null) continue;
                String lower = fileName.toString().toLowerCase(Locale.ROOT);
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
    private void toggleGlobalHotkey(ChatMessages m) {
        if (registeringHotkey) return;
        if (hotkey != null && hotkey.isActive()) {
            hotkey.close();
            hotkey = null;
            store.globalShortcutActive().set(false);
            store.notifyInfo(m.toastHotkeyReleased());
            return;
        }
        @Nullable var service = ctx.host().queryCapability(GlobalShortcutCapability.class);
        if (service == null) {
            store.notifyWarning(m.toastHotkeyUnavailable());
            return;
        }
        registeringHotkey = true;
        service.registerShortcut(
                new GlobalShortcut("chat-capture", m.btnScreenshot(), GlobalShortcut.CTRL | GlobalShortcut.ALT, ShortcutKey.A),
                () -> ctx.host().eventLoop().post(() -> {
                    if (!closed) {
                        ctx.session().runtime().runEventBatch(
                                () -> screenshot.startCapture(store.hideWindowOnCapture().peek()));
                    }
                }))
                .whenComplete((handle, error) -> ctx.host().eventLoop().post(() -> {
                    registeringHotkey = false;
                    if (closed) {
                        if (handle != null) handle.close();
                        return;
                    }
                    ctx.session().runtime().runEventBatch(() -> {
                        if (error != null || handle == null) {
                            store.notifyWarning(store.messages().toastHotkeyFailed());
                            return;
                        }
                        if (hotkey != null) hotkey.close();
                        hotkey = handle;
                        store.globalShortcutActive().set(true);
                        store.notifySuccess(store.messages().toastHotkeyActive());
                    });
                }));
    }

    /// Copies message text or image label to the system clipboard.
    private void copyMessageText(ChatMessage message, ChatMessages m) {
        @Nullable var board = ctx.host().queryCapability(ClipboardCapability.class);
        if (board == null) return;
        String value = message.text().isEmpty() ? message.summary(m) : message.text();
        board.write(DataTransfer.ofText(value));
        store.notifySuccess(m.toastCopied());
    }

    /// Copies an image resource as PNG to the system clipboard.
    private void copyImage(org.glavo.oruto.base.resource.ImageResourceId id, ChatMessages m) {
        byte @Nullable [] png = ctx.images().pngBytes(id);
        @Nullable var board = ctx.host().queryCapability(ClipboardCapability.class);
        if (png == null || board == null) {
            store.notifyWarning(m.toastClipboardCopyUnavailable());
            return;
        }
        board.write(DataTransfer.builder().putBytes(DataTransfer.IMAGE_PNG, png).build());
        store.notifySuccess(m.toastImageCopied());
    }

    /// Exports the currently previewed lightbox image via OS save dialog.
    private void saveLightboxImage(LightboxImage img, ChatMessages m) {
        byte @Nullable [] png = ctx.images().pngBytes(img.imageId());
        @Nullable var root = ctx.session().runtime().root();
        if (png == null || root == null) return;
        @Nullable var dialogs = root.environment().get(Environment.FILE_DIALOG);
        if (dialogs == null) {
            store.notifyWarning(m.toastSaveUnavailable());
            return;
        }
        dialogs.showFileDialog(ctx.window(),
                FileDialogRequest.save(m.dlgSaveImage(), img.label().isBlank() ? "image.png" : img.label(),
                        new FileFilter(m.dlgFilterPng(), List.of("png"))))
                .whenComplete((files, error) -> {
                    if (error != null || files.isEmpty()) return;
                    Path path = files.getFirst();
                    ctx.jobs().execute(() -> {
                        try {
                            Files.write(path, png);
                            @Nullable var fileName = path.getFileName();
                            ctx.host().eventLoop().post(() -> ctx.session().runtime().runEventBatch(() ->
                                    store.notifySuccess(store.messages().toastSaved(
                                            fileName == null ? path.toString() : fileName.toString()))));
                        } catch (IOException ex) {
                            ctx.host().eventLoop().post(() -> ctx.session().runtime().runEventBatch(() ->
                                    store.notifyWarning(store.messages().toastSaveFailed())));
                        }
                    });
                });
    }

    /// Runs automated headless smoke interactions including conversation switches, popovers, and a 5-locale round trip.
    void runSmokeChecks() {
        store.selectConversation("maya");
        ctx.session().commit();
        store.sendMessage("Smoke message hello", ignored -> {});
        ctx.session().commit();
        store.selectConversation("saved");
        ctx.session().commit();
        store.selectConversation("design-studio");
        ctx.session().commit();
        store.selectConversation("core-eng");
        ctx.session().commit();
        store.updateAnnouncement("Smoke verified announcement.");
        store.sendSticker(assets.localizedStickers(store.messages()).getFirst(), ignored -> {});
        store.addAttachment(assets.frameGraph(), "smoke.png");
        store.sendMessage("Smoke image caption", ignored -> {});
        ctx.session().commit();

        var smokeAnchor = new Rect(360f, 660f, 24f, 24f);
        activePopover.set(new ActivePopover("capture-options", smokeAnchor, PopoverPlacement.ABOVE_START, false,
                () -> buildCaptureOptionsCard(store.messages())));
        ctx.session().commit();
        dismissPopover();
        ctx.session().commit();
        activePopover.set(new ActivePopover("emoji", smokeAnchor, PopoverPlacement.ABOVE_START, false,
                () -> buildEmojiPopoverCard(store.messages())));
        ctx.session().commit();
        dismissPopover();
        ctx.session().commit();
        activePopover.set(new ActivePopover("language", new Rect(12f, 700f, 32f, 32f),
                PopoverPlacement.BESIDE_RAIL_BOTTOM, false,
                () -> buildLanguagePopoverCard(store.messages())));
        ctx.session().commit();
        dismissPopover();
        ctx.session().commit();
        if (ctx.session().runtime().lastFailure() != null) {
            throw new AssertionError("Smoke check failed before locale switch", ctx.session().runtime().lastFailure());
        }

        for (String tag : List.of("en", "zh-CN", "ja", "ar", "mn-Mong", "en")) {
            var loc = Locale.forLanguageTag(tag);
            ctx.session().runtime().runEventBatch(() -> {
                ctx.setLocale(loc);
                appliedStoreLocale = loc;
                store.applyLocale(ChatMessages.forLocale(loc));
            });
            ctx.session().commit();
            ctx.session().commit();
            var root = Objects.requireNonNull(ctx.session().runtime().root());
            var expectedDir = tag.equals("ar") ? TextDirection.RTL : TextDirection.LTR;
            var expectedMode = tag.equals("mn-Mong") ? WritingMode.VERTICAL_LR : WritingMode.HORIZONTAL_TB;
            if (!root.environment().get(Environment.LOCALE).equals(loc)
                    || root.environment().get(Environment.TEXT_DIRECTION) != expectedDir
                    || root.environment().get(Environment.WRITING_MODE) != expectedMode
                    || ctx.session().runtime().lastFailure() != null) {
                throw new AssertionError("Locale check failed for " + tag, ctx.session().runtime().lastFailure());
            }
            boolean preservedUserMessage = store.activeConversation().peek().messages().stream()
                    .anyMatch(msg -> msg.text().equals("Smoke image caption"));
            if (!preservedUserMessage) {
                throw new AssertionError("User message lost across locale switch: " + tag);
            }
            System.out.println("Verified language " + tag + " " + expectedDir + " " + expectedMode);
        }
    }

    /// Releases popovers, global shortcuts, screenshot overlay, pin windows, and reply scheduler.
    @Override
    public void close() {
        closed = true;
        dismissPopover();
        if (hotkey != null) {
            hotkey.close();
            hotkey = null;
        }
        if (replyTimer != null) {
            replyTimer.shutdownNow();
            replyTimer = null;
        }
        screenshot.close();
    }

    /// Returns a safe environment snapshot for theme lookups inside lambdas.
    private static Environment barEnv(Widget node) {
        return node.isMounted() ? node.environment() : Environment.empty();
    }

    /// Applies shared Spectrum-style card chrome and stops interior clicks from dismissing enclosing popovers.
    private static void stylePopoverCard(BoxWidget card, float radius, float padInline, float padBlock) {
        card.hitTestPolicy(HitTestPolicy.OPAQUE);
        card.onPointer(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == PointerAction.DOWN) cx.stopPropagation();
        });
        card.style(s -> s.rounded(radius).paddingInline(padInline).paddingBlock(padBlock).borderWidth(1f)
                .bind(StyleKey.SHADOW, () -> Theme.from(card.environment()).metrics().elevationMd())
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(card.environment()).palette().surfaceElevated()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(card.environment()).palette().borderSubtle()));
    }

    /// Returns the QQNT neutral chat timeline backdrop.
    private static Color chatCanvasBg(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xfff2f3f5);
            case DARK -> Color.argb8(0xff16181d);
            case HIGH_CONTRAST -> theme.palette().canvas();
        };
    }

    /// Returns the subtle QQNT left navigation rail fill.
    private static Color railBg(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xffeaecef);
            case DARK -> Color.argb8(0xff1b1e24);
            case HIGH_CONTRAST -> theme.palette().surfaceSubtle();
        };
    }

    /// Returns a faint neutral tint for pinned conversation rows.
    private static Color pinnedFill(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xfff5f6f8);
            case DARK -> Color.argb8(0xff232730);
            case HIGH_CONTRAST -> theme.palette().surfaceSubtle();
        };
    }

    /// Returns a subtle announcement strip background.
    private static Color announcementBg(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xfff8faff);
            case DARK -> Color.argb8(0xff1d2432);
            case HIGH_CONTRAST -> theme.palette().selectionFill();
        };
    }

    /// Returns a subtle system notice pill fill.
    private static Color systemPillBg(Theme theme) {
        return switch (theme.appearance()) {
            case LIGHT -> Color.argb8(0xffe5e7eb);
            case DARK -> Color.argb8(0xff242832);
            case HIGH_CONTRAST -> theme.palette().surfaceSubtle();
        };
    }

    /// Returns incoming or outgoing chat bubble fill color.
    private static Color bubbleBg(Theme theme, boolean outgoing) {
        if (outgoing) return outgoingBubbleBg(theme);
        return switch (theme.appearance()) {
            case LIGHT -> Color.WHITE;
            case DARK -> Color.argb8(0xff242832);
            case HIGH_CONTRAST -> theme.palette().surface();
        };
    }

    /// Returns the outgoing chat bubble fill color matching QQ blue.
    private static Color outgoingBubbleBg(Theme theme) {
        return switch (theme.appearance()) {
            case HIGH_CONTRAST -> theme.palette().accent();
            case DARK -> Color.argb8(0xff1f6feb);
            case LIGHT -> Color.argb8(0xff1677ff);
        };
    }

    /// Returns the outgoing chat bubble text color paired with `outgoingBubbleBg`.
    private static Color outgoingBubbleFg(Theme theme) {
        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST ? theme.palette().onAccent() : Color.WHITE;
    }

    /// Returns bubble stroke color (borderless incoming white bubbles in light mode).
    private static Color bubbleBorderColor(Theme theme, boolean outgoing) {
        if (outgoing || theme.appearance() == ThemeAppearance.LIGHT) return Color.TRANSPARENT;
        return theme.palette().borderSubtle();
    }

    /// Returns a copy of `color` with its alpha channel scaled to `alpha`.
    private static Color withAlpha(Color color, float alpha) {
        return Color.srgb(color.c0(), color.c1(), color.c2(), alpha);
    }

    /// Creates a crisp hairline divider aligned to vertical or horizontal axis.
    private static Widget divider(boolean vertical) {
        var line = vertical ? BoxWidget.create().width(1f) : BoxWidget.create().height(1f);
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

    /// Creates a role badge using warm amber for owners, blue for admins, and neutral grey for bots.
    private static Widget roleBadge(Supplier<MemberRole> roleSupplier, ChatMessages m) {
        var node = TextWidget.bind(() -> switch (roleSupplier.get()) {
            case OWNER -> m.roleOwner();
            case ADMIN -> m.roleAdmin();
            case BOT -> m.roleBot();
            case MEMBER -> "";
        }).maxLines(1).selectable(false);
        node.style(s -> s.fontSize(10f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> {
                    var t = Theme.from(node.environment());
                    return switch (roleSupplier.get()) {
                        case OWNER -> t.appearance() == ThemeAppearance.DARK
                                ? Color.argb8(0xfffbbf24) : Color.argb8(0xffd97706);
                        case ADMIN -> t.palette().accent();
                        default -> t.palette().textSecondary();
                    };
                }));
        var pill = BoxWidget.create().child(node);
        pill.style(s -> s.rounded(4f).paddingInline(5f).paddingBlock(1f)
                .bind(StyleKey.BACKGROUND, () -> {
                    var t = Theme.from(pill.environment());
                    return Brush.solid(switch (roleSupplier.get()) {
                        case OWNER -> t.appearance() == ThemeAppearance.DARK
                                ? Color.argb8(0x33f59e0b) : Color.argb8(0x22f59e0b);
                        case ADMIN -> t.palette().selectionFill();
                        default -> t.palette().surfaceSubtle();
                    });
                }));
        return pill;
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

        /// Wraps `child` with a soft upper bound without forcing a minimum width or height.
        MaxExtentBox(float maxExtent, boolean verticalAxis, Widget child) {
            this.maxExtent = maxExtent;
            this.verticalAxis = verticalAxis;
            this.child = child;
            children(child);
        }

        /// Measures `child` with the capped upper bound and shrink-wraps to its actual extent.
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

    /// Root wrapper keeping `ChatStore` synchronized when `ctx.locale()` changes externally after mount.
    @NotNullByDefault
    private final class LocaleSyncRoot extends ContainerWidget {
        /// Wrapped application tree.
        private final Widget child;

        /// Wraps the root tree with a mount-scoped locale synchronization effect.
        LocaleSyncRoot(Widget child) {
            this.child = child;
            children(child);
        }

        /// Synchronizes `ChatStore` outside reactive propagation whenever the active locale changes.
        @Override
        protected void onMount() {
            mountScope().effect(() -> {
                var loc = ctx.locale().get();
                if (loc.equals(appliedStoreLocale)) return;
                appliedStoreLocale = loc;
                ctx.session().runtime().scheduleAfterCommit(() -> {
                    if (!closed) store.applyLocale(ChatMessages.forLocale(loc));
                });
            });
        }

        /// Measures the sole child to fill the viewport.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var measured = cx.layout(child, limits, false);
            cx.place(child, 0f, 0f);
            return measured;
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

        /// Reserves the exact icon square.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var constrained = limits.constrain(new Size(size, size));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }

        /// Draws the icon in theme-matched muted ink.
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

        /// Reserves the compact chevron dimensions.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(width, height));
            return LayoutMetrics.of(s.width(), s.height());
        }

        /// Draws hover fill and small centered glyph.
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
        /// Constructs a 38x38 icon button displaying an overlaid corner badge when `count > 0`.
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

        /// Repaints when active selection or unread total changes.
        @Override
        protected void onMount() {
            watchPaint(() -> {
                active.get();
                count.get();
            });
        }

        /// Reserves a 38x38 target so the corner badge has crisp clearance.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var s = limits.constrain(new Size(38f, 38f));
            return LayoutMetrics.of(s.width(), s.height());
        }

        /// Paints background pill, vector icon, and optional red unread counter pill.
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
        /// Optional reactive hover flag synced via `HoverBoundary.onHoverWithin`.
        private final @Nullable BooleanSignal hovered;

        /// Attaches click handlers invoking `onClick` without tracking hover state.
        ClickBox(Widget child, Runnable onClick) {
            this(child, null, onClick);
        }

        /// Attaches click handlers invoking `onClick` and optional hover-state updates.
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

        /// Updates the bound hover flag whenever the pointer enters or leaves this subtree.
        @Override
        public void onHoverWithin(boolean inside) {
            if (hovered != null) hovered.set(inside);
        }

        /// Clears retained hover state outside the commit walk when recycled or unmounted.
        @Override
        protected void onUnmount() {
            if (hovered != null && hovered.peek()) {
                var target = hovered;
                runtime().scheduleAfterCommit(() -> target.set(false));
            }
            super.onUnmount();
        }

        /// Measures the wrapped child tightly.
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

        /// Mounts `popover` and closes it when clicking outside the card bounds.
        PopoverOverlay(ActivePopover popover, Runnable onDismiss) {
            this.popover = popover;
            this.card = popover.contentFactory().get();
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

        /// Measures `card` to its natural content size and clamps it cleanly inside the viewport.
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

    /// Maps chat presence status to the shared widget avatar status.
    private static AvatarStatus toAvatarStatus(@Nullable PresenceStatus status) {
        if (status == null) return AvatarStatus.NONE;
        return switch (status) {
            case ONLINE -> AvatarStatus.ONLINE;
            case AWAY -> AvatarStatus.AWAY;
            case BUSY -> AvatarStatus.BUSY;
            case OFFLINE -> AvatarStatus.OFFLINE;
        };
    }

    /// Creates a static gradient avatar reusing `org.glavo.oruto.widgets.AvatarWidget`.
    private static AvatarWidget chatAvatar(float size, String initials, Color start, Color end,
                                     @Nullable PresenceStatus status, boolean subtleBg) {
        var avatar = AvatarWidget.gradient(initials, start, end).initials(initials).size(size)
                .status(toAvatarStatus(status));
        avatar.statusRingColor(() -> {
            var p = Theme.from(avatar.environment()).palette();
            return subtleBg ? p.surfaceSubtle() : p.surface();
        });
        return avatar;
    }

    /// Creates a reactive avatar bound directly to a conversation signal.
    private static AvatarWidget conversationAvatar(ReadableSignal<Conversation> source, float size) {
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
        avatar.statusRingColor(() -> Theme.from(avatar.environment()).palette().surface());
        return avatar;
    }

    /// Creates a reactive avatar bound directly to a message signal.
    private static AvatarWidget messageAvatar(ReadableSignal<ChatMessage> source, float size) {
        return AvatarWidget.reactive(
                Signal.computed(() -> source.get().senderName()),
                Signal.computed(() -> source.get().senderColorStart()),
                Signal.computed(() -> source.get().senderColorEnd()))
                .initials(Signal.computed(() -> source.get().senderInitials()))
                .size(size);
    }

    /// Creates a reactive avatar bound directly to a member signal.
    private static AvatarWidget memberAvatar(ReadableSignal<Member> source, float size) {
        var avatar = AvatarWidget.reactive(
                Signal.computed(() -> source.get().name()),
                Signal.computed(() -> source.get().avatarStart()),
                Signal.computed(() -> source.get().avatarEnd()))
                .initials(Signal.computed(() -> source.get().initials()))
                .size(size)
                .status(Signal.computed(() -> toAvatarStatus(source.get().status())));
        avatar.statusRingColor(() -> Theme.from(avatar.environment()).palette().surface());
        return avatar;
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
