package org.glavo.oruto.example.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Image;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Show;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.VirtualList;
import org.glavo.oruto.example.chat.ChatModels.ChatMessage;
import org.glavo.oruto.example.chat.ChatModels.ConversationKind;
import org.glavo.oruto.example.chat.ChatModels.Member;
import org.glavo.oruto.example.chat.ChatModels.MemberRole;
import org.glavo.oruto.example.chat.ChatModels.MessageKind;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ContextMenu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.SearchField;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative message timeline, chat header, announcement strip, inline search, and info drawer views.
@NotNullByDefault
final class MessageTimelineView implements View {
    /// Host callbacks supplied by {@link ChatShell}.
    @NotNullByDefault
    record Callbacks(
            Runnable onOpenAnnouncement,
            Runnable onFocusComposer,
            Runnable onToggleSearch,
            java.util.function.Consumer<ChatMessage> onCopyMessage,
            java.util.function.Consumer<ChatMessage> onPinImage,
            java.util.function.Consumer<String> onInsertText
    ) {}

    /// Reactive theme signal.
    private final ReadableSignal<Theme> theme;
    /// Reactive chat store.
    private final ChatStore store;
    /// Localized message bundle.
    private final ChatMessages messages;
    /// Bottom composer bar spec.
    private final WidgetSpec composer;
    /// Shell callbacks.
    private final Callbacks callbacks;

    /// Constructs the horizontal workspace and collapsible right info drawer view.
    MessageTimelineView(ReadableSignal<Theme> theme, ChatStore store, ChatMessages messages,
                        WidgetSpec composer, Callbacks callbacks) {
        this.theme = theme;
        this.store = store;
        this.messages = messages;
        this.composer = composer;
        this.callbacks = callbacks;
    }

    @Override
    public WidgetSource build(BuildContext cx) {
        var workspace = Flex.column(
                buildChatHeader(),
                ChatUI.divider(theme, false),
                buildAnnouncementBanner(),
                Show.when(() -> store.messageSearchOpen().get(), this::buildMessageSearchBar),
                Flex.grow(1f, buildTimeline()),
                ChatUI.divider(theme, false),
                composer)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        var chatArea = Box.of(workspace)
                .background(Signal.computed(() -> Brush.solid(ChatUI.chatCanvasBg(theme.get()))));

        var drawer = Show.when(() -> store.rightPanelOpen().get(), () ->
                Flex.inline(ChatUI.divider(theme, true), buildInfoDrawer())
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        return Flex.inline(Flex.grow(1f, chatArea), drawer)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the QQNT horizontal chat header without redundant avatars.
    private WidgetSpec buildChatHeader() {
        var title = ChatUI.boundText(theme, Signal.computed(() -> store.activeConversation().get().title()),
                15f, 600, false).maxLines(1);
        var meta = Show.when(() -> store.activeConversation().get().kind() != ConversationKind.SAVED, () ->
                Switch.of(Signal.computed(() -> store.activeConversation().get().kind() == ConversationKind.GROUP), isGroup -> {
                    if (isGroup) {
                        return ChatUI.boundText(theme,
                                Signal.computed(() -> "(" + store.activeConversation().get().members().size() + ")"),
                                13f, 400, true).maxLines(1);
                    }
                    var dot = Box.empty().size(7f, 7f).cornerRadius(999f)
                            .background(Color.argb8(0xff28c76f));
                    var status = ChatUI.boundText(theme, Signal.computed(() -> {
                        var c = store.activeConversation().get();
                        return store.typingByConversation().get().contains(c.id()) ? messages.statusTyping() : c.subtitle();
                    }), 11.5f, 400, true).maxLines(1);
                    return Flex.inline(dot, status).gap(5f).crossAxisAlignment(CrossAxisAlignment.CENTER);
                }));

        var searchToggle = Tooltip.of(ChatUI.iconButton(() -> ChatIcons.Icon.SEARCH,
                () -> store.messageSearchOpen().get(), messages.tooltipSearchMessages(), callbacks.onToggleSearch()),
                messages.tooltipSearchMessages()).placement(TooltipPlacement.BOTTOM);
        var drawerToggle = Tooltip.of(ChatUI.iconButton(() -> ChatIcons.Icon.PANEL,
                () -> store.rightPanelOpen().get(), messages.tooltipToggleDrawer(),
                () -> store.rightPanelOpen().set(!store.rightPanelOpen().peek())),
                messages.tooltipToggleDrawer()).placement(TooltipPlacement.BOTTOM);

        return Box.of(Flex.inline(title, meta, Flex.grow(1f, Box.empty()), searchToggle, drawerToggle)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER))
                .height(50f)
                .paddingInline(16f)
                .background(Signal.computed(() -> Brush.solid(theme.get().palette().surface())));
    }

    /// Builds the sleek clickable group announcement bar without a redundant Edit button.
    private WidgetSpec buildAnnouncementBanner() {
        return Show.when(() -> {
            var c = store.activeConversation().get();
            return c.kind() == ConversationKind.GROUP && c.announcement() != null
                    && !store.dismissedAnnouncements().get().contains(c.id());
        }, () -> {
            var icon = ChatUI.vectorIcon(ChatIcons.Icon.ANNOUNCEMENT, 14f, null);
            var label = Text.of(Signal.computed(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? "" : a.text();
            }))
                    .maxLines(1)
                    .overflow(TextOverflow.ELLIPSIS)
                    .selectable(false)
                    .fontSize(12f)
                    .fontWeight(400)
                    .color(Signal.computed(() -> theme.get().palette().textSecondary()));
            var openEdit = ChatUI.clickBox(label, callbacks.onOpenAnnouncement());
            var dismissBtn = ChatUI.iconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                    messages.tooltipDismissAnnouncement(),
                    () -> store.dismissAnnouncement(store.activeConversation().peek().id()));

            var strip = Box.of(Flex.inline(icon, Flex.grow(1f, openEdit), dismissBtn)
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .height(34f)
                    .paddingInline(14f)
                    .background(Signal.computed(() -> Brush.solid(ChatUI.announcementBg(theme.get()))));
            return Flex.column(strip, ChatUI.divider(theme, false))
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        });
    }

    /// Builds the collapsible inline search strip filtering messages in the active conversation.
    private WidgetSpec buildMessageSearchBar() {
        var field = SearchField.controlled(store.messageSearchQuery(), store.messageSearchQuery()::set)
                .placeholder(messages.searchMessagesPlaceholder())
                .size(ControlSize.S);
        var closeBtn = ChatUI.iconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                messages.tooltipCloseSearch(), () -> {
                    store.messageSearchOpen().set(false);
                    store.messageSearchQuery().set("");
                });
        var bar = Box.of(Flex.inline(Flex.grow(1f, field), closeBtn)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER))
                .padding(14f, 6f)
                .background(Signal.computed(() -> Brush.solid(theme.get().palette().surfaceSubtle())));
        return Flex.column(bar, ChatUI.divider(theme, false))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the bottom-anchored virtualized horizontal chat message timeline.
    private WidgetSpec buildTimeline() {
        var list = VirtualList.of(store.visibleMessages(), ChatMessage::id,
                (item, _) -> buildMessageRow(item))
                .estimatedItemExtent(74f)
                .extentRange(74f, 220f)
                .overscan(24)
                .anchorGravity(AnchorGravity.END);
        return Box.of(list).padding(16f, 6f);
    }

    /// Builds a single message slot switching cleanly across system notices, incoming bubbles, and outgoing bubbles.
    private WidgetSpec buildMessageRow(ReadableSignal<ChatMessage> item) {
        return Switch.of(Signal.computed(() -> item.get().kind() == MessageKind.SYSTEM), isSystem -> {
            if (isSystem) {
                var pill = Box.of(ChatUI.boundText(theme, Signal.computed(() -> item.get().text()),
                        11f, 400, true).maxLines(1))
                        .cornerRadius(6f)
                        .padding(10f, 3f)
                        .background(Signal.computed(() -> Brush.solid(ChatUI.systemPillBg(theme.get()))));
                return Box.of(Flex.row(pill).mainAxisAlignment(MainAxisAlignment.CENTER)).paddingBlock(6f);
            }
            return buildChatBubbleRow(item);
        });
    }

    /// Builds an incoming or outgoing chat bubble; omits redundant sender headers in 1-on-1 direct chats.
    private WidgetSpec buildChatBubbleRow(ReadableSignal<ChatMessage> item) {
        return Switch.of(Signal.computed(() -> item.get().outgoing()), outgoing -> {
            var avatar = ChatUI.messageAvatar(item, 34f);

            var content = Switch.of(Signal.computed(() ->
                    !outgoing && store.activeConversation().get().kind() == ConversationKind.GROUP), showSender -> {
                var body = buildMessageBody(item, outgoing);
                if (!showSender) {
                    return Flex.column(body)
                            .gap(0f)
                            .crossAxisAlignment(outgoing ? CrossAxisAlignment.END : CrossAxisAlignment.START);
                }
                var senderName = ChatUI.boundText(theme, Signal.computed(() -> item.get().senderName()),
                        11.5f, 400, true).maxLines(1);
                var roleTag = Show.when(() -> item.get().senderRole() != MemberRole.MEMBER,
                        () -> ChatUI.roleBadge(theme, () -> item.get().senderRole(), messages));
                var headerLine = Flex.inline(senderName, roleTag)
                        .gap(6f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER);
                return Flex.column(headerLine, body)
                        .gap(4f)
                        .crossAxisAlignment(CrossAxisAlignment.START);
            });

            var row = outgoing
                    ? Flex.inline(Flex.grow(1f, Box.empty()), content, avatar)
                            .gap(10f)
                            .crossAxisAlignment(CrossAxisAlignment.START)
                    : Flex.inline(avatar, content, Flex.grow(1f, Box.empty()))
                            .gap(10f)
                            .crossAxisAlignment(CrossAxisAlignment.START);

            return Box.of(ContextMenu.of(row, messageMenuItems(store, item, messages, callbacks)))
                    .paddingBlock(4f);
        });
    }

    /// Switches message bodies on kind and media ID so recycled VirtualList rows never show stale media.
    private WidgetSpec buildMessageBody(ReadableSignal<ChatMessage> item, boolean outgoing) {
        return Switch.of(Signal.computed(() -> {
            var msg = item.get();
            if (msg.kind() == MessageKind.IMAGE || msg.kind() == MessageKind.STICKER) {
                return msg.kind().name() + ":" + (msg.imageId() == null ? 0L : msg.imageId().value());
            }
            return msg.kind().name();
        }), _ -> switch (item.peek().kind()) {
            case STICKER -> buildStickerBody(item);
            case IMAGE -> buildImageBody(item, outgoing);
            default -> buildTextBody(item, outgoing);
        });
    }

    /// Renders a shrink-wrapped text bubble with symmetrical padding and zero phantom quote gaps.
    private WidgetSpec buildTextBody(ReadableSignal<ChatMessage> item, boolean outgoing) {
        var bodyContent = Switch.of(Signal.computed(() -> item.get().replyTo() != null), hasQuote -> {
            var textNode = Text.of(Signal.computed(() -> item.get().text()))
                    .selectable(true)
                    .fontSize(13.5f)
                    .color(Signal.computed(() -> outgoing
                            ? ChatUI.outgoingBubbleFg(theme.get())
                            : theme.get().palette().textPrimary()));
            if (!hasQuote) return textNode;

            var qBar = Box.empty().size(2.5f, 26f).cornerRadius(2f)
                    .background(Signal.computed(() -> {
                        var t = theme.get();
                        return Brush.solid(outgoing
                                ? ChatUI.withAlpha(ChatUI.outgoingBubbleFg(t), 0.72f)
                                : t.palette().accent());
                    }));
            var qAuthor = Text.of(Signal.computed(() -> {
                @Nullable var ref = item.get().replyTo();
                return ref == null ? "" : ref.senderName();
            }))
                    .maxLines(1)
                    .fontSize(10.5f)
                    .fontWeight(600)
                    .color(Signal.computed(() -> {
                        var t = theme.get();
                        return outgoing ? ChatUI.outgoingBubbleFg(t) : t.palette().accent();
                    }));
            var qText = Text.of(Signal.computed(() -> {
                @Nullable var ref = item.get().replyTo();
                return ref == null ? "" : ref.preview();
            }))
                    .maxLines(1)
                    .overflow(TextOverflow.ELLIPSIS)
                    .fontSize(11f)
                    .color(Signal.computed(() -> {
                        var t = theme.get();
                        return outgoing
                                ? ChatUI.withAlpha(ChatUI.outgoingBubbleFg(t), 0.88f)
                                : t.palette().textSecondary();
                    }));
            var quoteBox = Box.of(Flex.inline(qBar, Flex.column(qAuthor, qText).gap(1f))
                    .gap(7f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .cornerRadius(6f)
                    .padding(8f, 4f)
                    .background(Signal.computed(() -> {
                        var t = theme.get();
                        if (!outgoing) return Brush.solid(t.palette().surfaceSubtle());
                        return Brush.solid(t.appearance() == ThemeAppearance.HIGH_CONTRAST
                                ? Color.argb8(0x22000000) : Color.argb8(0x2b0b1f4d));
                    }));

            return Flex.column(quoteBox, textNode)
                    .gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.START);
        });

        return Box.of(ChatUI.maxExtentBox(396f, false, bodyContent))
                .cornerRadius(10f)
                .padding(12f, 8f)
                .background(Signal.computed(() -> Brush.solid(ChatUI.bubbleBg(theme.get(), outgoing))))
                .borderColor(Signal.computed(() -> ChatUI.bubbleBorderColor(theme.get(), outgoing)))
                .borderWidth(Signal.computed(() -> outgoing || theme.get().appearance() == ThemeAppearance.LIGHT
                        ? BorderWidth.dp(0f) : BorderWidth.dp(1f)));
    }

    /// Renders a clickable rounded image attachment with optional caption.
    private WidgetSpec buildImageBody(ReadableSignal<ChatMessage> item, boolean outgoing) {
        var msg = item.peek();
        int srcW = Math.max(1, msg.imageWidth());
        int srcH = Math.max(1, msg.imageHeight());
        float maxW = 264f;
        float maxH = 166f;
        float ratio = Math.min(1f, Math.min(maxW / srcW, maxH / srcH));
        float w = Math.max(120f, Math.round(srcW * ratio));
        float h = Math.max(80f, Math.round(srcH * ratio));
        var body = Switch.of(Signal.computed(() -> !item.get().text().isBlank()), hasCaption -> {
            var image = Image.of(Objects.requireNonNull(msg.imageId()), new Size(srcW, srcH))
                    .fit(ImageFit.CONTAIN);
            var frame = Box.of(image)
                    .size(w, h)
                    .clipContent(true)
                    .cornerRadius(8f)
                    .style(ChatUI.pointerCursor());
            var clickable = ChatUI.clickBox(frame, () -> store.openLightbox(item.peek()));
            if (!hasCaption) return clickable;
            var caption = Text.of(Signal.computed(() -> item.get().text()))
                    .fontSize(13f)
                    .color(Signal.computed(() -> outgoing
                            ? ChatUI.outgoingBubbleFg(theme.get())
                            : theme.get().palette().textPrimary()));
            return Flex.column(ChatUI.maxExtentBox(w, false, caption), clickable)
                    .gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.START);
        });

        return Box.of(body)
                .cornerRadius(10f)
                .padding(8f, 8f)
                .background(Signal.computed(() -> Brush.solid(ChatUI.bubbleBg(theme.get(), outgoing))))
                .borderColor(Signal.computed(() -> ChatUI.bubbleBorderColor(theme.get(), outgoing)))
                .borderWidth(Signal.computed(() -> outgoing || theme.get().appearance() == ThemeAppearance.LIGHT
                        ? BorderWidth.dp(0f) : BorderWidth.dp(1f)));
    }

    /// Renders a frameless 104x104 procedural sticker.
    private static WidgetSpec buildStickerBody(ReadableSignal<ChatMessage> item) {
        var msg = item.peek();
        int srcW = Math.max(1, msg.imageWidth());
        int srcH = Math.max(1, msg.imageHeight());
        return Box.of(Image.of(Objects.requireNonNull(msg.imageId()), new Size(srcW, srcH))
                .fit(ImageFit.CONTAIN))
                .size(104f, 104f)
                .clipContent(true);
    }

    /// Builds the compact QQNT right group drawer with announcement, media, and dense member rows.
    private WidgetSpec buildInfoDrawer() {
        var announcementSection = Show.when(() -> store.activeConversation().get().kind() == ConversationKind.GROUP, () -> {
            var body = ChatUI.boundText(theme, Signal.computed(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? messages.announcementEmpty() : a.text();
            }), 12f, 400, true).maxLines(4);
            var meta = ChatUI.boundText(theme, Signal.computed(() -> {
                @Nullable var a = store.activeConversation().get().announcement();
                return a == null ? "" : a.authorName() + " · " + a.updatedAt();
            }), 10.5f, 400, true).maxLines(1);
            return Flex.column(
                    Flex.inline(
                            ChatUI.text(theme, messages.sectionAnnouncement(), 12f, 600, false),
                            Flex.grow(1f, Box.empty()),
                            ActionButton.of(messages.btnEdit(), callbacks.onOpenAnnouncement())
                                    .size(ControlSize.S)
                                    .variant(ControlVariant.ACCENT)
                                    .controlStyle(ControlStyle.QUIET))
                            .crossAxisAlignment(CrossAxisAlignment.CENTER),
                    body,
                    meta)
                    .gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        });

        var mediaSection = Show.when(() -> !store.sharedMediaMessages().get().isEmpty(), () ->
                Switch.of(store.sharedMediaMessages(), media -> {
                    var thumbs = new ArrayList<WidgetSpec>();
                    int limit = Math.min(media.size(), 6);
                    for (int i = 0; i < limit; i++) {
                        var msg = media.get(media.size() - 1 - i);
                        var id = Objects.requireNonNull(msg.imageId());
                        var tile = Box.of(Image.of(id,
                                new Size(Math.max(1, msg.imageWidth()), Math.max(1, msg.imageHeight())))
                                .fit(ImageFit.COVER))
                                .size(60f, 42f)
                                .clipContent(true)
                                .cornerRadius(6f)
                                .style(ChatUI.pointerCursor());
                        thumbs.add(ChatUI.clickBox(tile, () -> store.openLightbox(msg)));
                    }
                    return Flex.column(
                            ChatUI.text(theme, messages.sectionSharedMedia(media.size()), 12f, 600, false),
                            Flex.inline(thumbs).gap(6f))
                            .gap(6f)
                            .crossAxisAlignment(CrossAxisAlignment.STRETCH);
                }));

        var membersHeader = ChatUI.boundText(theme,
                Signal.computed(() -> messages.sectionMembersCount(store.activeConversation().get().members().size())),
                12f, 600, false).maxLines(1);
        var memberSearch = SearchField.controlled(store.memberSearchQuery(), store.memberSearchQuery()::set)
                .placeholder(messages.searchMembers())
                .size(ControlSize.S);
        var memberList = VirtualList.of(store.filteredMembers(), Member::id,
                (item, _) -> buildMemberRow(item))
                .estimatedItemExtent(34f)
                .extentRange(34f, 68f)
                .overscan(20)
                .anchorGravity(AnchorGravity.START);

        var drawer = Flex.column(
                announcementSection,
                Show.when(() -> store.activeConversation().get().kind() == ConversationKind.GROUP,
                        () -> ChatUI.divider(theme, false)),
                mediaSection,
                Show.when(() -> !store.sharedMediaMessages().get().isEmpty(),
                        () -> ChatUI.divider(theme, false)),
                membersHeader,
                memberSearch,
                Flex.grow(1f, memberList))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        return Box.of(drawer)
                .width(224f)
                .padding(12f, 12f)
                .background(Signal.computed(() -> Brush.solid(theme.get().palette().surface())));
    }

    /// Builds one compact QQNT member row with 24px avatar, single-line name, and subtle role pill.
    private WidgetSpec buildMemberRow(ReadableSignal<Member> item) {
        var avatar = ChatUI.memberAvatar(theme, item, 24f);
        var name = ChatUI.boundText(theme, Signal.computed(() -> item.get().name()), 12.5f, 400, false)
                .maxLines(1)
                .overflow(TextOverflow.ELLIPSIS);
        var role = Show.when(() -> item.get().role() != MemberRole.MEMBER,
                () -> ChatUI.roleBadge(theme, () -> item.get().role(), messages));
        var hovered = Signal.ofBoolean(false);
        var row = Box.of(Flex.inline(avatar, Flex.grow(1f, name), role)
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER))
                .height(34f)
                .cornerRadius(6f)
                .paddingInline(6f)
                .background(Signal.computed(() -> Brush.solid(hovered.get()
                        ? theme.get().palette().surfaceHover()
                        : Color.TRANSPARENT)));
        var clickable = ChatUI.clickBox(row, hovered,
                () -> callbacks.onInsertText().accept("@" + item.peek().name() + " "));
        return ContextMenu.of(clickable, List.of(
                MenuItem.of(messages.menuMention(), () -> callbacks.onInsertText().accept("@" + item.peek().name() + " ")),
                MenuItem.of(messages.menuDirectMessage(), () -> {
                    String id = item.peek().id();
                    if (id.equals("maya") || id.equals("devon")) store.selectConversation(id);
                    else store.notifyInfo(messages.toastThreadNote(item.peek().name()));
                })));
    }

    /// Creates localized context-menu actions reading the live recycled message signal at click time.
    static List<MenuItem> messageMenuItems(ChatStore store, ReadableSignal<ChatMessage> item,
                                           ChatMessages m, Callbacks callbacks) {
        var snapshot = item.peek();
        var actions = new ArrayList<MenuItem>();
        actions.add(MenuItem.of(m.menuReply(), () -> {
            store.setReplyTarget(item.peek());
            callbacks.onFocusComposer().run();
        }));
        actions.add(MenuItem.of(m.menuCopyText(), () -> callbacks.onCopyMessage().accept(item.peek())));
        if (snapshot.kind() == MessageKind.IMAGE && snapshot.imageId() != null) {
            actions.add(MenuItem.of(m.menuPinDesktop(), () -> callbacks.onPinImage().accept(item.peek())));
        }
        if (snapshot.outgoing()) {
            actions.add(MenuItem.separator());
            actions.add(MenuItem.of(m.menuRecall(), () -> store.recallMessage(item.peek().id())));
        }
        return actions;
    }

    /// Vertical-LR Mongolian chat workspace flowing left-to-right.
    @NotNullByDefault
    record Vertical(
            ReadableSignal<Theme> theme,
            ChatStore store,
            ChatMessages messages,
            WidgetSpec composer,
            Callbacks callbacks
    ) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var header = Box.of(Flex.inline(
                    ChatUI.boundText(theme, Signal.computed(() -> store.activeConversation().get().title()),
                            14f, 600, false).maxLines(1),
                    Show.when(() -> store.activeConversation().get().kind() == ConversationKind.GROUP, () ->
                            ChatUI.boundText(theme,
                                    Signal.computed(() -> "(" + store.activeConversation().get().members().size() + ")"),
                                    12f, 400, true).maxLines(1)),
                    Flex.grow(1f, Box.empty()),
                    ChatUI.iconButton(() -> ChatIcons.Icon.SEARCH, () -> store.messageSearchOpen().get(),
                            messages.tooltipSearchMessages(), callbacks.onToggleSearch()),
                    ChatUI.iconButton(() -> ChatIcons.Icon.PANEL, () -> store.rightPanelOpen().get(),
                            messages.tooltipToggleDrawer(),
                            () -> store.rightPanelOpen().set(!store.rightPanelOpen().peek())))
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .width(48f)
                    .padding(12f, 6f)
                    .background(Signal.computed(() -> Brush.solid(theme.get().palette().surface())));

            var announcement = Show.when(() -> {
                var c = store.activeConversation().get();
                return c.kind() == ConversationKind.GROUP && c.announcement() != null
                        && !store.dismissedAnnouncements().get().contains(c.id());
            }, () -> {
                var label = Text.of(Signal.computed(() -> {
                    @Nullable var a = store.activeConversation().get().announcement();
                    return a == null ? "" : a.text();
                }))
                        .maxLines(1)
                        .overflow(TextOverflow.ELLIPSIS)
                        .selectable(false)
                        .fontSize(11.5f)
                        .fontWeight(400)
                        .color(Signal.computed(() -> theme.get().palette().textSecondary()));
                var strip = Box.of(Flex.inline(
                        ChatUI.vectorIcon(ChatIcons.Icon.ANNOUNCEMENT, 14f, null),
                        Flex.grow(1f, ChatUI.clickBox(label, callbacks.onOpenAnnouncement())),
                        ChatUI.iconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                                messages.tooltipDismissAnnouncement(),
                                () -> store.dismissAnnouncement(store.activeConversation().peek().id())))
                        .gap(6f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER))
                        .width(38f)
                        .padding(10f, 4f)
                        .background(Signal.computed(() -> Brush.solid(ChatUI.announcementBg(theme.get()))));
                return Flex.block(strip, ChatUI.divider(theme, true))
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            });

            var searchBar = Show.when(() -> store.messageSearchOpen().get(), () -> {
                var strip = Box.of(Flex.inline(
                        Flex.grow(1f, SearchField.controlled(store.messageSearchQuery(), store.messageSearchQuery()::set)
                                .placeholder(messages.searchMessagesPlaceholder())
                                .size(ControlSize.S)),
                        ChatUI.iconButton(() -> ChatIcons.Icon.CLOSE, () -> false, messages.tooltipCloseSearch(),
                                () -> {
                                    store.messageSearchOpen().set(false);
                                    store.messageSearchQuery().set("");
                                }))
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER))
                        .width(40f)
                        .padding(10f, 4f)
                        .background(Signal.computed(() -> Brush.solid(theme.get().palette().surfaceSubtle())));
                return Flex.block(strip, ChatUI.divider(theme, true))
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            });

            var columns = Switch.of(store.visibleMessages(), list -> {
                var nodes = new ArrayList<WidgetSpec>(list.size());
                for (var msg : list) nodes.add(buildVerticalMessageColumn(msg));
                return Flex.block(nodes).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
            });
            var timeline = ScrollView.horizontal(Box.of(columns).padding(12f, 12f));

            var workspace = Flex.block(
                    header,
                    ChatUI.divider(theme, true),
                    announcement,
                    searchBar,
                    Flex.grow(1f, timeline),
                    ChatUI.divider(theme, true),
                    composer)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            return Box.of(workspace)
                    .background(Signal.computed(() -> Brush.solid(ChatUI.chatCanvasBg(theme.get()))));
        }

        /// Renders one message column inside the vertical Mongolian timeline.
        private WidgetSpec buildVerticalMessageColumn(ChatMessage msg) {
            if (msg.kind() == MessageKind.SYSTEM) {
                var pill = Box.of(ChatUI.text(theme, msg.text(), 11f, 400, true).maxLines(1))
                        .cornerRadius(6f)
                        .padding(5f, 10f)
                        .background(Signal.computed(() -> Brush.solid(ChatUI.systemPillBg(theme.get()))));
                return Flex.inline(pill).mainAxisAlignment(MainAxisAlignment.CENTER);
            }
            boolean outgoing = msg.outgoing();
            var avatar = ChatUI.chatAvatar(theme, 32f, msg.senderInitials(),
                    msg.senderColorStart(), msg.senderColorEnd(), null, true);

            WidgetSpec body = switch (msg.kind()) {
                case STICKER -> Box.of(Image.of(Objects.requireNonNull(msg.imageId()),
                        new Size(Math.max(1, msg.imageWidth()), Math.max(1, msg.imageHeight())))
                        .fit(ImageFit.CONTAIN))
                        .size(92f, 92f)
                        .clipContent(true);
                case IMAGE -> buildVerticalImageBubble(msg, outgoing);
                default -> buildVerticalTextBubble(msg, outgoing);
            };
            boolean showSender = !outgoing && store.activeConversation().peek().kind() == ConversationKind.GROUP;
            WidgetSpec content = showSender
                    ? Flex.block(ChatUI.text(theme, msg.senderName(), 11f, 400, true).maxLines(1), body)
                            .gap(4f)
                            .crossAxisAlignment(CrossAxisAlignment.START)
                    : body;
            var column = outgoing
                    ? Flex.inline(Flex.grow(1f, Box.empty()), content, avatar)
                            .gap(8f)
                            .crossAxisAlignment(CrossAxisAlignment.START)
                    : Flex.inline(avatar, content, Flex.grow(1f, Box.empty()))
                            .gap(8f)
                            .crossAxisAlignment(CrossAxisAlignment.START);
            return ContextMenu.of(column, messageMenuItems(store, Signal.of(msg), messages, callbacks));
        }

        /// Renders a shrink-wrapped vertical Mongolian text bubble wrapping across horizontal columns.
        private WidgetSpec buildVerticalTextBubble(ChatMessage msg, boolean outgoing) {
            var textNode = Text.of(msg.text())
                    .selectable(true)
                    .fontSize(12.5f)
                    .color(Signal.computed(() -> outgoing
                            ? ChatUI.outgoingBubbleFg(theme.get())
                            : theme.get().palette().textPrimary()));
            return Box.of(ChatUI.maxExtentBox(320f, true, textNode))
                    .cornerRadius(10f)
                    .padding(10f, 9f)
                    .background(Signal.computed(() -> Brush.solid(ChatUI.bubbleBg(theme.get(), outgoing))))
                    .borderColor(Signal.computed(() -> ChatUI.bubbleBorderColor(theme.get(), outgoing)))
                    .borderWidth(Signal.computed(() -> outgoing || theme.get().appearance() == ThemeAppearance.LIGHT
                            ? BorderWidth.dp(0f) : BorderWidth.dp(1f)));
        }

        /// Renders an image attachment bubble in vertical Mongolian mode.
        private WidgetSpec buildVerticalImageBubble(ChatMessage msg, boolean outgoing) {
            int srcW = Math.max(1, msg.imageWidth());
            int srcH = Math.max(1, msg.imageHeight());
            float ratio = Math.min(1f, Math.min(200f / srcW, 136f / srcH));
            float w = Math.max(110f, Math.round(srcW * ratio));
            float h = Math.max(80f, Math.round(srcH * ratio));
            var frame = Box.of(Image.of(Objects.requireNonNull(msg.imageId()), new Size(srcW, srcH))
                    .fit(ImageFit.CONTAIN))
                    .size(w, h)
                    .clipContent(true)
                    .cornerRadius(8f)
                    .style(ChatUI.pointerCursor());
            var clickable = ChatUI.clickBox(frame, () -> store.openLightbox(msg));
            WidgetSpec body = msg.text().isBlank() ? clickable
                    : Flex.block(
                            ChatUI.maxExtentBox(150f, true, Text.of(msg.text())
                                    .fontSize(12f)
                                    .color(Signal.computed(() -> outgoing
                                            ? ChatUI.outgoingBubbleFg(theme.get())
                                            : theme.get().palette().textPrimary()))),
                            clickable)
                            .gap(6f)
                            .crossAxisAlignment(CrossAxisAlignment.START);
            return Box.of(body)
                    .cornerRadius(10f)
                    .padding(8f, 8f)
                    .background(Signal.computed(() -> Brush.solid(ChatUI.bubbleBg(theme.get(), outgoing))))
                    .borderColor(Signal.computed(() -> ChatUI.bubbleBorderColor(theme.get(), outgoing)))
                    .borderWidth(Signal.computed(() -> outgoing || theme.get().appearance() == ThemeAppearance.LIGHT
                            ? BorderWidth.dp(0f) : BorderWidth.dp(1f)));
        }
    }

    /// Compact vertical-LR info drawer for Traditional Mongolian.
    @NotNullByDefault
    record VerticalInfoDrawer(
            ReadableSignal<Theme> theme,
            ChatStore store,
            ChatMessages messages,
            Runnable onOpenAnnouncement,
            java.util.function.Consumer<String> onInsertText
    ) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var announcementCard = Show.when(() -> store.activeConversation().get().kind() == ConversationKind.GROUP, () ->
                    Box.of(Flex.block(
                            Flex.inline(
                                    ChatUI.text(theme, messages.sectionAnnouncement(), 11.5f, 600, false).maxLines(1),
                                    Flex.grow(1f, Box.empty()),
                                    ActionButton.of(messages.btnEdit(), onOpenAnnouncement)
                                            .size(ControlSize.S)
                                            .variant(ControlVariant.ACCENT)
                                            .controlStyle(ControlStyle.QUIET))
                                    .gap(6f)
                                    .crossAxisAlignment(CrossAxisAlignment.CENTER),
                            ChatUI.boundText(theme, Signal.computed(() -> {
                                @Nullable var a = store.activeConversation().get().announcement();
                                return a == null ? messages.announcementEmpty() : a.text();
                            }), 11f, 400, true).maxLines(6))
                            .gap(6f)
                            .crossAxisAlignment(CrossAxisAlignment.STRETCH))
                            .padding(4f, 4f));
            var memberColumns = Switch.of(store.filteredMembers(), members -> {
                var cols = new ArrayList<WidgetSpec>(members.size());
                for (var member : members) {
                    var hovered = Signal.ofBoolean(false);
                    var col = Box.of(Flex.inline(
                            ChatUI.chatAvatar(theme, 24f, member.initials(), member.avatarStart(), member.avatarEnd(),
                                    member.status(), false),
                            ChatUI.text(theme, member.name(), 11.5f, 400, false).maxLines(1))
                            .gap(6f)
                            .crossAxisAlignment(CrossAxisAlignment.CENTER))
                            .cornerRadius(6f)
                            .padding(4f, 5f)
                            .background(Signal.computed(() -> Brush.solid(hovered.get()
                                    ? theme.get().palette().surfaceHover()
                                    : Color.TRANSPARENT)));
                    cols.add(ChatUI.clickBox(col, hovered, () -> onInsertText.accept("@" + member.name() + " ")));
                }
                return Flex.block(cols).gap(4f);
            });
            var content = Flex.block(
                    announcementCard,
                    ChatUI.divider(theme, true),
                    ChatUI.boundText(theme,
                            Signal.computed(() -> messages.sectionMembersCount(store.activeConversation().get().members().size())),
                            11.5f, 600, false).maxLines(1),
                    memberColumns)
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            return Box.of(ScrollView.horizontal(Box.of(content).padding(10f, 8f)))
                    .width(220f)
                    .background(Signal.computed(() -> Brush.solid(theme.get().palette().surface())));
        }
    }
}
