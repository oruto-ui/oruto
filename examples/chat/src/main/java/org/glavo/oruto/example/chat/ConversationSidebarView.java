package org.glavo.oruto.example.chat;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Show;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.VirtualList;
import org.glavo.oruto.example.chat.ChatModels.Conversation;
import org.glavo.oruto.example.chat.ChatModels.ConversationKind;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ContextMenu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.SearchField;
import org.jetbrains.annotations.NotNullByDefault;

/// Declarative conversation sidebar views for horizontal (LTR/RTL) and vertical (Mongolian) chat layouts.
@NotNullByDefault
final class ConversationSidebarView implements View {
    /// Reactive theme signal.
    private final ReadableSignal<Theme> theme;
    /// Reactive chat store.
    private final ChatStore store;
    /// Localized message bundle.
    private final ChatMessages messages;

    /// Constructs the horizontal conversation sidebar view.
    ConversationSidebarView(ReadableSignal<Theme> theme, ChatStore store, ChatMessages messages) {
        this.theme = theme;
        this.store = store;
        this.messages = messages;
    }

    @Override
    public WidgetSource build(BuildContext cx) {
        var search = SearchField.controlled(store.searchQuery(), store.searchQuery()::set)
                .placeholder(messages.searchChats())
                .size(ControlSize.S);

        var list = VirtualList.of(store.filteredConversations(), Conversation::id,
                (item, _) -> buildConversationRow(theme, store, item, messages))
                .estimatedItemExtent(64f)
                .extentRange(64f, 128f)
                .overscan(20)
                .anchorGravity(AnchorGravity.START);

        var top = Box.of(search).padding(12f, 10f);
        var panel = Flex.column(
                top,
                Flex.grow(1f, Box.of(list).padding(6f, 2f)))
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        return Box.of(panel)
                .background(Signal.computed(() -> Brush.solid(theme.get().palette().surface())));
    }

    /// Builds one recyclable QQNT conversation row with vector pin/mute icons and unread pill.
    private static WidgetSpec buildConversationRow(ReadableSignal<Theme> theme, ChatStore store,
                                                   ReadableSignal<Conversation> item, ChatMessages m) {
        var avatar = ChatUI.conversationAvatar(theme, item, 40f);
        var title = Text.of(Signal.computed(() -> item.get().title()))
                .maxLines(1)
                .overflow(TextOverflow.ELLIPSIS)
                .selectable(false)
                .fontSize(13.5f)
                .fontWeight(500)
                .color(Signal.computed(() -> theme.get().palette().textPrimary()));
        var time = ChatUI.boundText(theme, Signal.computed(() -> item.get().lastTime()), 10.5f, 400, true)
                .maxLines(1);

        var preview = Text.of(Signal.computed(() -> {
            var c = item.get();
            return store.typingByConversation().get().contains(c.id()) ? m.statusTyping() : c.previewText(m);
        }))
                .maxLines(1)
                .overflow(TextOverflow.ELLIPSIS)
                .selectable(false)
                .fontSize(12f)
                .color(Signal.computed(() -> {
                    var p = theme.get().palette();
                    return store.typingByConversation().get().contains(item.get().id()) ? p.accent() : p.textSecondary();
                }));

        var pinIcon = Show.when(() -> item.get().pinned(), () -> ChatUI.themeIcon(ChatIcons.Icon.PIN, 11f, true));
        var muteIcon = Show.when(() -> item.get().muted(), () -> ChatUI.themeIcon(ChatIcons.Icon.BELL_OFF, 12f, true));
        var unread = Show.when(() -> item.get().unreadCount() > 0, () ->
                Box.of(Text.of(Signal.computed(() -> Integer.toString(item.get().unreadCount())))
                        .maxLines(1)
                        .fontSize(10f)
                        .fontWeight(700)
                        .color(Color.WHITE))
                        .cornerRadius(999f)
                        .padding(6f, 1f)
                        .background(Signal.computed(() -> Brush.solid(item.get().muted()
                                ? theme.get().palette().borderStrong()
                                : Color.argb8(0xfff74c30)))));

        var rowContent = Flex.inline(
                avatar,
                Flex.grow(1f, Flex.column(
                        Flex.inline(Flex.grow(1f, title), time)
                                .gap(6f)
                                .crossAxisAlignment(CrossAxisAlignment.CENTER),
                        Flex.inline(Flex.grow(1f, preview), pinIcon, muteIcon, unread)
                                .gap(6f)
                                .crossAxisAlignment(CrossAxisAlignment.CENTER))
                        .gap(4f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH)))
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var hovered = Signal.ofBoolean(false);
        var card = Box.of(rowContent)
                .cornerRadius(8f)
                .padding(8f, 8f)
                .background(Signal.computed(() -> {
                    var t = theme.get();
                    boolean active = store.selectedConversationId().get().equals(item.get().id());
                    return Brush.solid(active ? t.palette().selectionFill()
                            : hovered.get() ? t.palette().surfaceHover()
                            : item.get().pinned() ? ChatUI.pinnedFill(t) : Color.TRANSPARENT);
                }));

        var clickable = ChatUI.clickBox(card, hovered, () -> store.selectConversation(item.peek().id()));
        var menuItems = List.of(
                MenuItem.of(m.menuPinToggle(), () -> store.togglePin(item.peek().id())),
                MenuItem.of(m.menuMuteToggle(), () -> store.toggleMute(item.peek().id())),
                MenuItem.of(m.menuMarkUnread(), () -> store.markUnread(item.peek().id())));
        return Box.of(ContextMenu.of(clickable, menuItems)).paddingBlock(1f);
    }

    /// Vertical-LR conversation column sidebar flowing left-to-right for Traditional Mongolian.
    @NotNullByDefault
    record Vertical(ReadableSignal<Theme> theme, ChatStore store, ChatMessages messages) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var search = Box.of(SearchField.controlled(store.searchQuery(), store.searchQuery()::set)
                    .placeholder(messages.searchChats())
                    .size(ControlSize.S))
                    .width(34f);

            var strip = Switch.of(store.filteredConversations(), list -> {
                var cards = new ArrayList<WidgetSpec>(list.size());
                for (var c : list) cards.add(buildVerticalConversationCard(theme, store, c, messages));
                return Flex.block(cards).gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
            });
            var scroller = ScrollView.horizontal(Box.of(strip).padding(6f, 8f));

            var body = Flex.block(
                    Box.of(search).padding(10f, 6f),
                    ChatUI.divider(theme, true),
                    Flex.grow(1f, scroller))
                    .gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            return Box.of(body)
                    .width(236f)
                    .background(Signal.computed(() -> Brush.solid(theme.get().palette().surface())));
        }

        /// Builds one vertical Mongolian conversation card arranged top-to-bottom.
        private static WidgetSpec buildVerticalConversationCard(ReadableSignal<Theme> theme, ChatStore store,
                                                                Conversation c, ChatMessages m) {
            var avatar = ChatUI.chatAvatar(theme, 36f, c.initials(), c.avatarStart(), c.avatarEnd(),
                    c.kind() == ConversationKind.DIRECT ? c.presence() : null, false);
            var title = Text.of(c.title())
                    .maxLines(1)
                    .overflow(TextOverflow.ELLIPSIS)
                    .selectable(false)
                    .fontSize(12.5f)
                    .fontWeight(600)
                    .color(Signal.computed(() -> theme.get().palette().textPrimary()));
            var preview = Text.of(Signal.computed(() -> store.typingByConversation().get().contains(c.id())
                    ? m.statusTyping() : c.previewText(m)))
                    .maxLines(1)
                    .overflow(TextOverflow.ELLIPSIS)
                    .selectable(false)
                    .fontSize(11f)
                    .color(Signal.computed(() -> {
                        var p = theme.get().palette();
                        return store.typingByConversation().get().contains(c.id()) ? p.accent() : p.textSecondary();
                    }));
            var time = ChatUI.text(theme, c.lastTime(), 10f, 400, true).maxLines(1);
            var unread = Show.when(() -> c.unreadCount() > 0, () ->
                    Box.of(Text.of(Integer.toString(c.unreadCount()))
                            .maxLines(1)
                            .fontSize(10f)
                            .fontWeight(700)
                            .color(Color.WHITE))
                            .cornerRadius(999f)
                            .padding(4f, 3f)
                            .background(Signal.computed(() -> Brush.solid(c.muted()
                                    ? theme.get().palette().borderStrong()
                                    : Color.argb8(0xfff74c30)))));

            var icons = Flex.inline(
                    c.pinned() ? ChatUI.themeIcon(ChatIcons.Icon.PIN, 11f, true) : Box.empty(),
                    c.muted() ? ChatUI.themeIcon(ChatIcons.Icon.BELL_OFF, 11f, true) : Box.empty(),
                    unread)
                    .gap(4f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER);

            var hovered = Signal.ofBoolean(false);
            var card = Box.of(
                    Flex.inline(
                            avatar,
                            Flex.grow(1f, Flex.block(title, preview)
                                    .gap(2f)
                                    .crossAxisAlignment(CrossAxisAlignment.START)),
                            time,
                            icons)
                            .gap(8f)
                            .crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .width(58f)
                    .cornerRadius(8f)
                    .padding(8f, 6f)
                    .background(Signal.computed(() -> {
                        var t = theme.get();
                        boolean active = store.selectedConversationId().get().equals(c.id());
                        return Brush.solid(active ? t.palette().selectionFill()
                                : hovered.get() ? t.palette().surfaceHover()
                                : c.pinned() ? ChatUI.pinnedFill(t) : Color.TRANSPARENT);
                    }));
            return ContextMenu.of(ChatUI.clickBox(card, hovered, () -> store.selectConversation(c.id())),
                    List.of(
                            MenuItem.of(m.menuPinToggle(), () -> store.togglePin(c.id())),
                            MenuItem.of(m.menuMuteToggle(), () -> store.toggleMute(c.id())),
                            MenuItem.of(m.menuMarkUnread(), () -> store.markUnread(c.id()))));
        }
    }
}
