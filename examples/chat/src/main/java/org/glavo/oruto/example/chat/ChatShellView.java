package org.glavo.oruto.example.chat;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Show;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.example.chat.ChatModels.LightboxImage;
import org.glavo.oruto.example.chat.ChatModels.NavFilter;
import org.glavo.oruto.example.chat.ChatModels.PresenceStatus;
import org.glavo.oruto.example.common.ExampleAppContext;
import org.glavo.oruto.example.common.ExampleLocales;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.widgets.SplitOrientation;
import org.glavo.oruto.widgets.SplitPane;
import org.glavo.oruto.widgets.SplitPaneItem;
import org.glavo.oruto.widgets.Titlebar;
import org.glavo.oruto.widgets.ToastHost;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Root declarative view composing Oruto Chat's titlebar, navigation rail, adaptive LTR/RTL/vertical-LR shell, and overlays.
@NotNullByDefault
final class ChatShellView implements View {
    /// Callbacks bridging view events back to {@link ChatShell}.
    @NotNullByDefault
    record Callbacks(
            Runnable onDismissPopover,
            Consumer<Locale> onSyncLocale,
            Consumer<Widget> onToggleLanguagePopover,
            Consumer<ImageResourceId> onCopyImage,
            Consumer<LightboxImage> onPinImage,
            Consumer<LightboxImage> onSaveImage,
            MessageTimelineView.Callbacks timelineCallbacks,
            ComposerBarView.Callbacks horizontalComposerCallbacks,
            ComposerBarView.Callbacks verticalComposerCallbacks
    ) {}

    /// Shared example application context.
    private final ExampleAppContext ctx;
    /// Reactive chat state store.
    private final ChatStore store;
    /// Shared composer document retained across locale rebuilds.
    private final PieceTableDocument composerDoc;
    /// Active anchored popover signal.
    private final ReadableSignal<ChatUI.@Nullable ActivePopover> activePopover;
    /// Edit announcement dialog draft text.
    private final Signal<String> announcementDraft;
    /// Edit announcement dialog controller surviving locale switches.
    private final DialogController announcementDialog;
    /// Host callbacks.
    private final Callbacks callbacks;

    /// Constructs the root declarative chat shell view.
    ChatShellView(
            ExampleAppContext ctx,
            ChatStore store,
            PieceTableDocument composerDoc,
            ReadableSignal<ChatUI.@Nullable ActivePopover> activePopover,
            Signal<String> announcementDraft,
            DialogController announcementDialog,
            Callbacks callbacks
    ) {
        this.ctx = ctx;
        this.store = store;
        this.composerDoc = composerDoc;
        this.activePopover = activePopover;
        this.announcementDraft = announcementDraft;
        this.announcementDialog = announcementDialog;
        this.callbacks = callbacks;
    }

    @Override
    public WidgetSource build(BuildContext cx) {
        cx.scope().effect(() -> {
            var loc = ctx.locale().get();
            callbacks.onSyncLocale().accept(loc);
        });

        var switched = Switch.of(ctx.locale(), loc -> buildLocalizedShell(ChatMessages.forLocale(loc), loc));
        return ToastHost.of(store.toasts(), switched);
    }

    /// Builds the complete localized shell choosing horizontal (LTR/RTL) or vertical (Mongolian) chrome.
    private WidgetSpec buildLocalizedShell(ChatMessages m, Locale locale) {
        var theme = ctx.theme();
        boolean vertical = ExampleLocales.isVertical(locale);
        var dialog = ChatDialogsView.announcementDialog(
                announcementDialog, announcementDraft, m, vertical,
                () -> store.updateAnnouncement(announcementDraft.peek()));

        var layout = vertical ? buildVerticalShell(theme, m) : buildHorizontalShell(theme, m);
        var localized = EnvironmentScope.with(
                Environment.WRITING_MODE,
                ExampleLocales.writingModeFor(locale),
                EnvironmentScope.with(Environment.TEXT_DIRECTION, ExampleLocales.textDirectionFor(locale), layout));

        var canvas = Box.of(localized)
                .background(Signal.computed(() -> Brush.solid(ChatUI.chatCanvasBg(theme.get()))));

        return Stack.of(
                canvas,
                ChatDialogsView.popoverLayer(activePopover, callbacks.onDismissPopover()),
                ChatDialogsView.lightbox(theme, store, m,
                        callbacks.onCopyImage(), callbacks.onPinImage(), callbacks.onSaveImage()),
                dialog)
                .onKey(EventPhase.CAPTURING, kx -> {
                    if (kx.event().action() != KeyAction.DOWN) return;
                    if (kx.event().physicalKey() == PhysicalKey.ESCAPE) {
                        if (activePopover.peek() != null) {
                            callbacks.onDismissPopover().run();
                            kx.preventDefault();
                            kx.stopPropagation();
                            return;
                        }
                        if (store.lightboxImage().peek() != null) {
                            store.closeLightbox();
                            kx.preventDefault();
                            kx.stopPropagation();
                        }
                    }
                });
    }

    /// Builds the QQNT horizontal shell supporting LTR (`en`, `zh-CN`, `ja`) and RTL (`ar`).
    private WidgetSpec buildHorizontalShell(ReadableSignal<Theme> theme, ChatMessages m) {
        var titlebar = buildTitlebar(theme, m, false);
        var sidebar = new ConversationSidebarView(theme, store, m);
        var composer = new ComposerBarView(theme, store, m, composerDoc, activePopover,
                false, callbacks.horizontalComposerCallbacks());
        var workspace = new MessageTimelineView(theme, store, m, composer, callbacks.timelineCallbacks());

        var split = SplitPane.of(SplitOrientation.HORIZONTAL, List.of(
                SplitPaneItem.of(sidebar).minExtent(228f).maxExtent(320f),
                SplitPaneItem.of(workspace).minExtent(480f)))
                .ratio(0.23f);

        var body = Flex.inline(buildNavRail(theme, m, false), ChatUI.divider(theme, true), Flex.grow(1f, split))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        return Flex.column(titlebar, Flex.grow(1f, body))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the compact vertical-LR shell tailored for Traditional Mongolian (`mn-Mong`).
    private WidgetSpec buildVerticalShell(ReadableSignal<Theme> theme, ChatMessages m) {
        var topCaption = EnvironmentScope.with(
                Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB,
                buildTitlebar(theme, m, true));
        var drawer = Show.when(() -> store.rightPanelOpen().get(), () ->
                Flex.block(
                        ChatUI.divider(theme, true),
                        new MessageTimelineView.VerticalInfoDrawer(
                                theme, store, m,
                                callbacks.timelineCallbacks().onOpenAnnouncement(),
                                callbacks.timelineCallbacks().onInsertText()))
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        var composer = new ComposerBarView(theme, store, m, composerDoc, activePopover,
                true, callbacks.verticalComposerCallbacks());
        var workspace = new MessageTimelineView.Vertical(
                theme, store, m, composer, callbacks.timelineCallbacks());

        var body = Flex.block(
                buildNavRail(theme, m, true),
                ChatUI.divider(theme, true),
                new ConversationSidebarView.Vertical(theme, store, m),
                ChatUI.divider(theme, true),
                Flex.grow(1f, workspace),
                drawer)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        return Flex.column(topCaption, Flex.grow(1f, body))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds a quiet merged window titlebar carrying only the brand emblem, title, and native caption controls.
    private WidgetSpec buildTitlebar(ReadableSignal<Theme> theme, ChatMessages m, boolean compactHorizontalCaption) {
        var emblem = ChatUI.vectorIcon(ChatIcons.Icon.BRAND, 20f, Color.WHITE);
        var titleText = ChatUI.text(theme, compactHorizontalCaption ? "Oruto" : m.appTitle(), 13f, 600, false)
                .maxLines(1);
        var leading = Flex.inline(emblem, titleText).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);

        @Nullable var cap = ctx.window().queryCapability(TitlebarCapability.class);
        if (cap != null) {
            return Titlebar.of("")
                    .bind(cap)
                    .leading(leading)
                    .onClose(ctx.host().eventLoop()::requestExit);
        }
        var bar = Box.of(Flex.inline(leading, Flex.grow(1f, Box.empty()))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER))
                .padding(12f, 8f)
                .background(Signal.computed(() -> Brush.solid(theme.get().palette().surface())));
        return Flex.column(bar, ChatUI.divider(theme, false))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the slim QQNT left navigation rail with avatar, filter icons, globe, and theme toggle.
    private WidgetSpec buildNavRail(ReadableSignal<Theme> theme, ChatMessages m, boolean verticalLocale) {
        var tipPlacement = verticalLocale ? TooltipPlacement.RIGHT
                : ctx.isRightToLeft() ? TooltipPlacement.LEFT : TooltipPlacement.RIGHT;
        var selfAvatar = ChatUI.chatAvatar(theme, 36f, ChatStore.SELF_INITIALS,
                Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), PresenceStatus.ONLINE, true);

        var allBtn = Tooltip.of(ChatUI.badgedIconButton(ChatIcons.Icon.MESSAGES,
                () -> store.navFilter().get() == NavFilter.ALL,
                store.totalUnreadCount(), m.navAll(), () -> store.navFilter().set(NavFilter.ALL)),
                m.navAll()).placement(tipPlacement);
        var groupsBtn = Tooltip.of(railFilterButton(NavFilter.GROUPS, ChatIcons.Icon.GROUPS, m.navGroups()),
                m.navGroups()).placement(tipPlacement);
        var directBtn = Tooltip.of(railFilterButton(NavFilter.DIRECT, ChatIcons.Icon.CONTACTS, m.navDirect()),
                m.navDirect()).placement(tipPlacement);

        var langHolder = new @Nullable Widget[1];
        var langIcon = ChatUI.iconButton(() -> ChatIcons.Icon.GLOBE,
                () -> {
                    var p = activePopover.get();
                    return p != null && p.id().equals("language");
                }, m.tooltipLanguage(), () -> {
                    if (langHolder[0] != null) callbacks.onToggleLanguagePopover().accept(langHolder[0]);
                }, langHolder);
        var langBtn = Tooltip.of(langIcon, m.tooltipLanguage()).placement(tipPlacement);

        var themeBtn = Tooltip.of(ChatUI.iconButton(
                () -> theme.get().appearance() == ThemeAppearance.DARK ? ChatIcons.Icon.SUN : ChatIcons.Icon.MOON,
                () -> false, m.tooltipToggleTheme(), ctx::toggleTheme),
                m.tooltipToggleTheme()).placement(tipPlacement);

        var column = Flex.column(
                selfAvatar,
                Box.empty().height(4f),
                allBtn,
                groupsBtn,
                directBtn,
                Flex.grow(1f, Box.empty()),
                langBtn,
                themeBtn)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        return Box.of(column)
                .width(58f)
                .padding(verticalLocale ? 14f : 6f, verticalLocale ? 6f : 14f)
                .background(Signal.computed(() -> Brush.solid(ChatUI.railBg(theme.get()))));
    }

    /// Creates one filter icon button reflecting active navigation rail selection.
    private WidgetSpec railFilterButton(NavFilter filter, ChatIcons.Icon icon, String name) {
        return ChatUI.iconButton(() -> icon, () -> store.navFilter().get() == filter,
                name, () -> store.navFilter().set(filter));
    }
}
