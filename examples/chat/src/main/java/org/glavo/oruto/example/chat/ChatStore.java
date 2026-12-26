package org.glavo.oruto.example.chat;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.example.chat.ChatModels.*;
import org.glavo.oruto.example.common.ExampleImageRegistry;
import org.glavo.oruto.widgets.ToastController;
import org.glavo.oruto.widgets.ToastRequest;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Reactive state store managing conversations, messages, group announcements, attachments, and UI overlays.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ChatStore {
    /// Current user identifier.
    static final String SELF_ID = "self";
    /// Current user monogram.
    static final String SELF_INITIALS = "ME";
    /// Minimum identifier reserved for user-created messages so seeded IDs `1..99` stay stable across locale switches.
    private static final long USER_MESSAGE_ID_BASE = 100L;
    /// Timestamp formatter for newly sent messages.
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    /// Monotonic identifier generator for user-created messages and pending attachments.
    private final AtomicLong nextId = new AtomicLong(USER_MESSAGE_ID_BASE);
    /// Seeded message IDs recalled by the user so locale switches do not resurrect them.
    private final Set<Long> recalledSeedIds = new HashSet<>();
    /// User-supplied dynamic image IDs eligible for reclamation on removal or recall.
    private final Set<org.glavo.oruto.base.resource.ImageResourceId> dynamicImageIds = new HashSet<>();
    /// Optional callback releasing dynamic image IDs from the shared image registry.
    private @Nullable Consumer<org.glavo.oruto.base.resource.ImageResourceId> imageReleaser;
    /// Asset bundle retained so `applyLocale` can refresh seeded conversation text without regenerating images.
    private final ChatAssets.Bundle assets;
    /// Active localized message bundle.
    private ChatMessages messages;
    /// Toast queue for user feedback.
    private final ToastController toasts = new ToastController();
    /// Current navigation rail filter.
    private final Signal<NavFilter> navFilter = Signal.of(NavFilter.ALL);
    /// Conversation sidebar search query.
    private final Signal<String> searchQuery = Signal.of("");
    /// Member list search query in the right drawer.
    private final Signal<String> memberSearchQuery = Signal.of("");
    /// In-conversation message search query.
    private final Signal<String> messageSearchQuery = Signal.of("");
    /// Whether the in-conversation search bar is expanded.
    private final Signal<Boolean> messageSearchOpen = Signal.of(false);
    /// Immutable list of all conversations.
    private final Signal<@Unmodifiable List<Conversation>> conversations;
    /// Active conversation identifier.
    private final Signal<String> selectedConversationId = Signal.of("core-eng");
    /// Whether the right group/contact info drawer is visible.
    private final Signal<Boolean> rightPanelOpen = Signal.of(true);
    /// Conversation IDs whose top announcement banner has been dismissed for the session.
    private final Signal<@Unmodifiable Set<String>> dismissedAnnouncements = Signal.of(Set.of());
    /// Active reply target waiting above the composer.
    private final Signal<@Nullable ReplyRef> replyTarget = Signal.of(null);
    /// Pending images/screenshots staged in the composer dock.
    private final Signal<@Unmodifiable List<PendingAttachment>> pendingAttachments = Signal.of(List.of());
    /// Whether capturing a screenshot temporarily hides the main chat window.
    private final org.glavo.oruto.base.reactive.BooleanSignal hideWindowOnCapture = Signal.ofBoolean(true);
    /// Conversation IDs currently displaying a simulated remote typing indicator.
    private final Signal<@Unmodifiable Set<String>> typingByConversation = Signal.of(Set.of());
    /// Active image preview shown in the lightbox overlay, or null when closed.
    private final Signal<@Nullable LightboxImage> lightboxImage = Signal.of(null);
    /// Whether the global capture shortcut is actively registered with the OS.
    private final Signal<Boolean> globalShortcutActive = Signal.of(false);

    /// Derived conversation list filtered by rail selection and search text, pinned first.
    private final ReadableSignal<@Unmodifiable List<Conversation>> filteredConversations;
    /// Derived currently selected conversation snapshot.
    private final ReadableSignal<Conversation> activeConversation;
    /// Derived visible messages matching the optional in-chat search query.
    private final ReadableSignal<@Unmodifiable List<ChatMessage>> visibleMessages;
    /// Derived members filtered by the right-drawer member search query.
    private final ReadableSignal<@Unmodifiable List<Member>> filteredMembers;
    /// Derived image messages belonging to the active conversation.
    private final ReadableSignal<@Unmodifiable List<ChatMessage>> sharedMediaMessages;
    /// Derived total unread count across unmuted conversations.
    private final ReadableSignal<Integer> totalUnreadCount;

    /// Seeds the messenger using English messages.
    public ChatStore(ChatAssets.Bundle assets) {
        this(assets, ChatMessages.forLocale(Locale.ENGLISH));
    }

    /// Seeds the messenger with localized engineering, design, direct, and saved conversations.
    public ChatStore(ChatAssets.Bundle assets, ChatMessages messages) {
        this.assets = assets;
        this.messages = messages;
        this.conversations = Signal.of(seedConversations(assets, messages));
        this.filteredConversations = Signal.computed(() -> {
            var filter = navFilter.get();
            String q = searchQuery.get().trim().toLowerCase(Locale.ROOT);
            var out = new ArrayList<Conversation>();
            for (var c : conversations.get()) {
                if (filter == NavFilter.GROUPS && c.kind() != ConversationKind.GROUP) continue;
                if (filter == NavFilter.DIRECT && c.kind() == ConversationKind.GROUP) continue;
                if (!q.isEmpty()
                        && !c.title().toLowerCase(Locale.ROOT).contains(q)
                        && !c.previewText(this.messages).toLowerCase(Locale.ROOT).contains(q)) {
                    continue;
                }
                out.add(c);
            }
            out.sort(Comparator.comparing(Conversation::pinned).reversed());
            return List.copyOf(out);
        });
        this.activeConversation = Signal.computed(() -> {
            String id = selectedConversationId.get();
            var list = conversations.get();
            for (var c : list) {
                if (c.id().equals(id)) return c;
            }
            return list.getFirst();
        });
        this.visibleMessages = Signal.computed(() -> {
            var conv = activeConversation.get();
            String q = messageSearchQuery.get().trim().toLowerCase(Locale.ROOT);
            if (q.isEmpty()) return conv.messages();
            var out = new ArrayList<ChatMessage>();
            for (var msg : conv.messages()) {
                if (msg.summary(this.messages).toLowerCase(Locale.ROOT).contains(q)
                        || msg.senderName().toLowerCase(Locale.ROOT).contains(q)) {
                    out.add(msg);
                }
            }
            return List.copyOf(out);
        });
        this.filteredMembers = Signal.computed(() -> {
            var conv = activeConversation.get();
            String q = memberSearchQuery.get().trim().toLowerCase(Locale.ROOT);
            if (q.isEmpty()) return conv.members();
            var out = new ArrayList<Member>();
            for (var member : conv.members()) {
                if (member.name().toLowerCase(Locale.ROOT).contains(q)
                        || member.title().toLowerCase(Locale.ROOT).contains(q)) {
                    out.add(member);
                }
            }
            return List.copyOf(out);
        });
        this.sharedMediaMessages = Signal.computed(() -> {
            var conv = activeConversation.get();
            var out = new ArrayList<ChatMessage>();
            for (var msg : conv.messages()) {
                if (msg.kind() == MessageKind.IMAGE && msg.imageId() != null) out.add(msg);
            }
            return List.copyOf(out);
        });
        this.totalUnreadCount = Signal.computed(() -> {
            int sum = 0;
            for (var c : conversations.get()) {
                if (!c.muted()) sum += c.unreadCount();
            }
            return sum;
        });
    }

    /// Returns the currently active localized message bundle.
    public ChatMessages messages() { return messages; }
    /// Returns the shared toast controller.
    ToastController toasts() { return toasts; }
    /// Returns the navigation rail filter signal.
    public Signal<NavFilter> navFilter() { return navFilter; }
    /// Returns the sidebar search query signal.
    Signal<String> searchQuery() { return searchQuery; }
    /// Returns the member search query signal.
    Signal<String> memberSearchQuery() { return memberSearchQuery; }
    /// Returns the message search query signal.
    Signal<String> messageSearchQuery() { return messageSearchQuery; }
    /// Returns whether the message search bar is visible.
    Signal<Boolean> messageSearchOpen() { return messageSearchOpen; }
    /// Returns the selected conversation ID signal.
    Signal<String> selectedConversationId() { return selectedConversationId; }
    /// Returns whether the right info drawer is visible.
    Signal<Boolean> rightPanelOpen() { return rightPanelOpen; }
    /// Returns dismissed announcement conversation IDs.
    Signal<@Unmodifiable Set<String>> dismissedAnnouncements() { return dismissedAnnouncements; }
    /// Returns the active reply target signal.
    Signal<@Nullable ReplyRef> replyTarget() { return replyTarget; }
    /// Returns staged image attachments.
    Signal<@Unmodifiable List<PendingAttachment>> pendingAttachments() { return pendingAttachments; }
    /// Returns whether screenshot capture hides the main window first.
    org.glavo.oruto.base.reactive.BooleanSignal hideWindowOnCapture() { return hideWindowOnCapture; }
    /// Returns conversation IDs currently typing.
    Signal<@Unmodifiable Set<String>> typingByConversation() { return typingByConversation; }
    /// Returns active lightbox preview image.
    Signal<@Nullable LightboxImage> lightboxImage() { return lightboxImage; }
    /// Returns whether the global screenshot hotkey is active.
    Signal<Boolean> globalShortcutActive() { return globalShortcutActive; }
    /// Returns filtered conversations ordered with pinned chats first.
    public ReadableSignal<@Unmodifiable List<Conversation>> filteredConversations() { return filteredConversations; }
    /// Returns the currently selected conversation.
    public ReadableSignal<Conversation> activeConversation() { return activeConversation; }
    /// Returns visible messages for the active conversation.
    ReadableSignal<@Unmodifiable List<ChatMessage>> visibleMessages() { return visibleMessages; }
    /// Returns filtered members for the active conversation.
    ReadableSignal<@Unmodifiable List<Member>> filteredMembers() { return filteredMembers; }
    /// Returns image messages in the active conversation.
    ReadableSignal<@Unmodifiable List<ChatMessage>> sharedMediaMessages() { return sharedMediaMessages; }
    /// Returns total unmuted unread messages.
    public ReadableSignal<Integer> totalUnreadCount() { return totalUnreadCount; }

    /// Switches seeded conversation text to `next` while preserving pins, mutes, unread counts, custom notices, and user messages.
    public void applyLocale(ChatMessages next) {
        if (next == this.messages) return;
        this.messages = next;
        var currentById = new HashMap<String, Conversation>();
        for (var c : conversations.peek()) currentById.put(c.id(), c);

        var refreshed = new ArrayList<Conversation>();
        for (var seeded : seedConversations(assets, next)) {
            @Nullable var existing = currentById.get(seeded.id());
            if (existing == null) {
                refreshed.add(seeded);
                continue;
            }
            var mergedMessages = new ArrayList<ChatMessage>(seeded.messages().size() + existing.messages().size());
            for (var sm : seeded.messages()) {
                if (recalledSeedIds.contains(sm.id())) {
                    mergedMessages.add(systemMessage(sm.id(), next.msgRecalledSystem(), sm.timestamp()));
                } else {
                    mergedMessages.add(sm);
                }
            }
            var userIds = new HashSet<Long>();
            for (var msg : existing.messages()) {
                if (msg.id() >= USER_MESSAGE_ID_BASE) {
                    userIds.add(msg.id());
                    String sender = SELF_ID.equals(msg.senderId()) ? next.selfName()
                            : msg.senderId().equals(existing.id()) ? seeded.title() : msg.senderName();
                    mergedMessages.add(new ChatMessage(msg.id(), msg.senderId(), sender, msg.senderInitials(),
                            msg.senderRole(), msg.senderColorStart(), msg.senderColorEnd(), msg.outgoing(),
                            msg.kind(), msg.text(), msg.imageId(), msg.imageWidth(), msg.imageHeight(),
                            msg.imageLabel(), msg.replyTo(), msg.timestamp()));
                }
            }
            @Nullable var announcement = existing.announcement() != null && existing.announcement().custom()
                    ? existing.announcement() : seeded.announcement();
            String lastTime = userIds.isEmpty() ? seeded.lastTime() : existing.lastTime();
            refreshed.add(new Conversation(seeded.id(), seeded.kind(), seeded.title(), seeded.subtitle(),
                    seeded.initials(), seeded.avatarStart(), seeded.avatarEnd(), seeded.presence(),
                    existing.pinned(), existing.muted(), existing.unreadCount(),
                    announcement, seeded.members(), List.copyOf(mergedMessages), lastTime));
        }
        conversations.set(List.copyOf(refreshed));
    }

    /// Installs a callback invoked when user-owned dynamic attachments or message images are discarded.
    void setImageReleaser(@Nullable Consumer<org.glavo.oruto.base.resource.ImageResourceId> releaser) {
        this.imageReleaser = releaser;
    }

    /// Releases a dynamic image resource if owned by user uploads or captures (never static assets).
    private void releaseIfDynamic(@Nullable org.glavo.oruto.base.resource.ImageResourceId id) {
        if (id != null && dynamicImageIds.remove(id) && imageReleaser != null) {
            imageReleaser.accept(id);
        }
    }

    /// Switches to the given conversation, clearing its unread count and transient reply state.
    public void selectConversation(String id) {
        selectedConversationId.set(id);
        replyTarget.set(null);
        messageSearchQuery.set("");
        memberSearchQuery.set("");
        updateConversation(id, c -> c.withUnread(0));
    }

    /// Toggles pinned status on a conversation.
    public void togglePin(String id) {
        updateConversation(id, c -> c.withPinned(!c.pinned()));
    }

    /// Toggles mute status on a conversation.
    public void toggleMute(String id) {
        updateConversation(id, c -> c.withMuted(!c.muted()));
    }

    /// Marks a conversation with at least one unread indicator.
    public void markUnread(String id) {
        updateConversation(id, c -> c.withUnread(Math.max(1, c.unreadCount())));
    }

    /// Dismisses the top announcement banner for the active group without deleting the notice from the drawer.
    void dismissAnnouncement(String conversationId) {
        var next = new HashSet<>(dismissedAnnouncements.peek());
        next.add(conversationId);
        dismissedAnnouncements.set(Set.copyOf(next));
    }

    /// Sets the quoted reply target above the composer.
    public void setReplyTarget(ChatMessage message) {
        replyTarget.set(new ReplyRef(message.id(), message.senderName(), message.summary(messages)));
    }

    /// Clears the active reply quote.
    void cancelReply() {
        replyTarget.set(null);
    }

    /// Adds an encoded/registered image to the pending attachment dock above the composer.
    public void addAttachment(ExampleImageRegistry.RegisteredImage image, String label) {
        var list = new ArrayList<>(pendingAttachments.peek());
        dynamicImageIds.add(image.id());
        list.add(new PendingAttachment(nextId.incrementAndGet(), image.id(), image.width(), image.height(), label));
        pendingAttachments.set(List.copyOf(list));
    }

    /// Removes one staged attachment by identifier and releases its dynamic image resource.
    void removeAttachment(long attachmentId) {
        var next = new ArrayList<PendingAttachment>();
        for (var item : pendingAttachments.peek()) {
            if (item.id() != attachmentId) next.add(item);
            else releaseIfDynamic(item.imageId());
        }
        pendingAttachments.set(List.copyOf(next));
    }

    /// Clears all staged attachments and releases their dynamic image resources.
    void clearAttachments() {
        var current = pendingAttachments.peek();
        if (!current.isEmpty()) {
            for (var item : current) releaseIfDynamic(item.imageId());
            pendingAttachments.set(List.of());
        }
    }

    /// Sends staged attachments and/or text into the active conversation, optionally triggering a local auto-reply.
    public boolean sendMessage(String rawText, Consumer<ReplyPlan> replyScheduler) {
        String text = rawText.strip();
        var attachments = pendingAttachments.peek();
        if (text.isEmpty() && attachments.isEmpty()) return false;
        var conv = activeConversation.peek();
        String now = CLOCK.format(LocalTime.now());
        @Nullable var reply = replyTarget.peek();
        var nextMessages = new ArrayList<>(conv.messages());

        if (attachments.isEmpty()) {
            nextMessages.add(outgoingText(nextId.incrementAndGet(), messages, text, reply, now));
        } else {
            for (int i = 0; i < attachments.size(); i++) {
                var att = attachments.get(i);
                String caption = i == attachments.size() - 1 ? text : "";
                nextMessages.add(new ChatMessage(
                        nextId.incrementAndGet(), SELF_ID, messages.selfName(), SELF_INITIALS, MemberRole.MEMBER,
                        Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), true,
                        MessageKind.IMAGE, caption, att.imageId(), att.width(), att.height(), att.label(),
                        i == 0 ? reply : null, now));
            }
        }
        updateConversation(conv.id(), c -> c.withMessages(List.copyOf(nextMessages), now, 0));
        pendingAttachments.set(List.of());
        replyTarget.set(null);

        if (conv.kind() == ConversationKind.DIRECT) {
            boolean hadImage = !attachments.isEmpty();
            String replyText = buildAutoReply(messages, conv, text, hadImage, false);
            replyScheduler.accept(new ReplyPlan(conv.id(), replyText));
        }
        return true;
    }

    /// Sends a procedural sticker immediately into the active conversation.
    public void sendSticker(ChatModels.StickerDef sticker, Consumer<ReplyPlan> replyScheduler) {
        var conv = activeConversation.peek();
        String now = CLOCK.format(LocalTime.now());
        @Nullable var reply = replyTarget.peek();
        var nextMessages = new ArrayList<>(conv.messages());
        nextMessages.add(new ChatMessage(
                nextId.incrementAndGet(), SELF_ID, messages.selfName(), SELF_INITIALS, MemberRole.MEMBER,
                Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), true,
                MessageKind.STICKER, "", sticker.imageId(), ChatAssets.STICKER_SIZE, ChatAssets.STICKER_SIZE,
                sticker.label(), reply, now));
        updateConversation(conv.id(), c -> c.withMessages(List.copyOf(nextMessages), now, 0));
        replyTarget.set(null);
        if (conv.kind() == ConversationKind.DIRECT) {
            replyScheduler.accept(new ReplyPlan(conv.id(), buildAutoReply(messages, conv, sticker.label(), false, true)));
        }
    }

    /// Marks whether a simulated contact is currently typing.
    void setTyping(String conversationId, boolean typing) {
        var next = new HashSet<>(typingByConversation.peek());
        boolean changed = typing ? next.add(conversationId) : next.remove(conversationId);
        if (changed) typingByConversation.set(Set.copyOf(next));
    }

    /// Delivers a simulated contact reply into the target conversation.
    void deliverReply(ReplyPlan plan) {
        setTyping(plan.conversationId(), false);
        String now = CLOCK.format(LocalTime.now());
        updateConversation(plan.conversationId(), conv -> {
            var nextMessages = new ArrayList<>(conv.messages());
            nextMessages.add(new ChatMessage(
                    nextId.incrementAndGet(), conv.id(), conv.title(), conv.initials(), MemberRole.MEMBER,
                    conv.avatarStart(), conv.avatarEnd(), false,
                    MessageKind.TEXT, plan.text(), null, 0, 0, "", null, now));
            int unread = selectedConversationId.peek().equals(conv.id()) ? 0 : conv.unreadCount() + 1;
            return conv.withMessages(List.copyOf(nextMessages), now, unread);
        });
    }

    /// Replaces an outgoing message with a subtle recall notice preserving seeded recall tombstones.
    public void recallMessage(long messageId) {
        var conv = activeConversation.peek();
        var nextMessages = new ArrayList<ChatMessage>(conv.messages().size());
        boolean recalled = false;
        for (var msg : conv.messages()) {
            if (msg.id() == messageId && msg.outgoing() && msg.kind() != MessageKind.SYSTEM) {
                long replacementId = msg.id() < USER_MESSAGE_ID_BASE ? msg.id() : nextId.incrementAndGet();
                if (msg.id() < USER_MESSAGE_ID_BASE) recalledSeedIds.add(msg.id());
                releaseIfDynamic(msg.imageId());
                nextMessages.add(systemMessage(replacementId, messages.msgRecalledSystem(), msg.timestamp()));
                recalled = true;
            } else {
                nextMessages.add(msg);
            }
        }
        if (recalled) {
            updateConversation(conv.id(), c -> c.withMessages(List.copyOf(nextMessages), c.lastTime(), 0));
        }
    }

    /// Updates the active group's pinned announcement and appends a system log line.
    public void updateAnnouncement(String rawText) {
        String text = rawText.strip();
        var conv = activeConversation.peek();
        if (conv.kind() != ConversationKind.GROUP || text.isEmpty()) return;
        String now = CLOCK.format(LocalTime.now());
        var announcement = new Announcement(text, messages.selfName(), messages.timeTodayAt(now), true);
        var nextMessages = new ArrayList<>(conv.messages());
        nextMessages.add(systemMessage(nextId.incrementAndGet(), messages.announcementUpdatedSystem(), now));
        var nextDismissed = new HashSet<>(dismissedAnnouncements.peek());
        nextDismissed.remove(conv.id());
        dismissedAnnouncements.set(Set.copyOf(nextDismissed));
        updateConversation(conv.id(), c -> c.withAnnouncement(announcement, List.copyOf(nextMessages), now));
        toasts.show(ToastRequest.success(messages.announcementUpdatedToast()));
    }

    /// Opens the full-window image lightbox.
    void openLightbox(ChatMessage message) {
        if (message.imageId() == null) return;
        lightboxImage.set(new LightboxImage(message.imageId(), message.imageWidth(),
                message.imageHeight(), message.imageLabel()));
    }

    /// Closes the full-window image lightbox.
    void closeLightbox() {
        lightboxImage.set(null);
    }

    /// Shows a brief toast message to the user.
    void notifyInfo(String message) {
        toasts.show(ToastRequest.info(message));
    }

    /// Shows a confirmation toast message.
    void notifySuccess(String message) {
        toasts.show(ToastRequest.success(message));
    }

    /// Shows a warning toast message.
    void notifyWarning(String message) {
        toasts.show(ToastRequest.warning(message));
    }

    /// Creates an outgoing text message snapshot.
    private static ChatMessage outgoingText(long id, ChatMessages m, String text, @Nullable ReplyRef reply, String time) {
        return new ChatMessage(
                id, SELF_ID, m.selfName(), SELF_INITIALS, MemberRole.MEMBER,
                Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), true,
                MessageKind.TEXT, text, null, 0, 0, "", reply, time);
    }

    /// Creates a centered system notice message.
    private static ChatMessage systemMessage(long id, String text, String time) {
        return new ChatMessage(
                id, "system", "System", "•", MemberRole.MEMBER,
                Color.argb8(0xff6b7280), Color.argb8(0xff4b5563), false,
                MessageKind.SYSTEM, text, null, 0, 0, "", null, time);
    }

    /// Applies an immutable transform to one conversation by ID.
    private void updateConversation(String id, java.util.function.UnaryOperator<Conversation> transform) {
        var current = conversations.peek();
        var next = new ArrayList<Conversation>(current.size());
        for (var c : current) {
            next.add(c.id().equals(id) ? Objects.requireNonNull(transform.apply(c)) : c);
        }
        conversations.set(List.copyOf(next));
    }

    /// Picks a concise, context-aware offline reply for direct-message contacts.
    private static String buildAutoReply(ChatMessages m, Conversation conv, String text, boolean image, boolean sticker) {
        if (image) return m.replyImage();
        if (sticker) return m.replySticker();
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("hello") || lower.contains("hi") || lower.contains("hey")) {
            return m.replyHello();
        }
        if (lower.contains("screen") || lower.contains("capture") || lower.contains("shot")) {
            return m.replyScreen();
        }
        return conv.id().equals("maya") ? m.replyMaya() : m.replyDefault();
    }

    /// Scheduled auto-reply descriptor delivered asynchronously after showing typing state.
    @NotNullByDefault
    public record ReplyPlan(String conversationId, String text) {}

    /// Builds the deterministic initial conversation dataset using stable seeded IDs (`1..99`).
    private static @Unmodifiable List<Conversation> seedConversations(ChatAssets.Bundle assets, ChatMessages m) {
        var maya = new Member("maya", "Maya Lin", "ML", m.titleRenderingLead(), MemberRole.OWNER,
                PresenceStatus.ONLINE, Color.argb8(0xff3b82f6), Color.argb8(0xff6366f1));
        var devon = new Member("devon", "Devon Park", "DP", m.titleTypography(), MemberRole.ADMIN,
                PresenceStatus.ONLINE, Color.argb8(0xff10b981), Color.argb8(0xff0d9488));
        var elena = new Member("elena", "Elena Sato", "ES", m.titleDesignSystems(), MemberRole.ADMIN,
                PresenceStatus.BUSY, Color.argb8(0xffec4899), Color.argb8(0xff8b5cf6));
        var kenji = new Member("kenji", "Kenji Mori", "KM", m.titlePlatformWin32(), MemberRole.MEMBER,
                PresenceStatus.ONLINE, Color.argb8(0xfff59e0b), Color.argb8(0xffea580c));
        var noah = new Member("noah", "Noah Weber", "NW", m.titleVulkan(), MemberRole.MEMBER,
                PresenceStatus.AWAY, Color.argb8(0xff06b6d4), Color.argb8(0xff2563eb));
        var priya = new Member("priya", "Priya Nair", "PN", m.titleBuildRelease(), MemberRole.MEMBER,
                PresenceStatus.ONLINE, Color.argb8(0xff8b5cf6), Color.argb8(0xff6d28d9));
        var lucas = new Member("lucas", "Lucas Gomez", "LG", m.titleAccessibility(), MemberRole.MEMBER,
                PresenceStatus.OFFLINE, Color.argb8(0xff64748b), Color.argb8(0xff475569));
        var hana = new Member("hana", "Hana Cho", "HC", m.titleShaders(), MemberRole.MEMBER,
                PresenceStatus.ONLINE, Color.argb8(0xfff43f5e), Color.argb8(0xffe11d48));
        var ciBot = new Member("ci-bot", m.titleAutomatedChecks(), "CB", m.roleBot(), MemberRole.BOT,
                PresenceStatus.ONLINE, Color.argb8(0xff475569), Color.argb8(0xff1e293b));
        var self = new Member(SELF_ID, m.selfName(), SELF_INITIALS, m.titleDeveloper(), MemberRole.MEMBER,
                PresenceStatus.ONLINE, Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff));

        var coreMembers = List.of(maya, devon, elena, kenji, noah, priya, lucas, hana, ciBot, self);
        var designMembers = List.of(elena, maya, hana, devon, priya, lucas, self);
        var opsMembers = List.of(priya, kenji, noah, ciBot, self);

        var coreMessages = List.of(
                systemMessage(1L, m.seedCore1(), "09:12"),
                memberMsg(2L, maya, m.seedCore2(), "09:14"),
                memberMsg(3L, kenji, m.seedCore3(), "09:18"),
                new ChatMessage(4L, devon.id(), devon.name(), devon.initials(), devon.role(),
                        devon.avatarStart(), devon.avatarEnd(), false, MessageKind.IMAGE,
                        m.seedCore4(),
                        assets.frameGraph().id(), assets.frameGraph().width(), assets.frameGraph().height(),
                        "frame-pacing-60hz.png", null, "09:24"),
                new ChatMessage(5L, SELF_ID, m.selfName(), SELF_INITIALS, MemberRole.MEMBER,
                        Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), true, MessageKind.TEXT,
                        m.seedCore5(),
                        null, 0, 0, "",
                        new ReplyRef(4L, "Devon Park", m.previewImage(m.seedCore4())),
                        "09:27"),
                memberMsg(6L, ciBot, m.seedCore6(), "09:29"));

        var localizedStickers = assets.localizedStickers(m);
        var designMessages = List.of(
                systemMessage(10L, m.seedDesign1(), m.timeYesterday()),
                memberMsg(11L, elena, m.seedDesign2(), "10:02"),
                new ChatMessage(12L, hana.id(), hana.name(), hana.initials(), hana.role(),
                        hana.avatarStart(), hana.avatarEnd(), false, MessageKind.IMAGE,
                        m.seedDesign3(),
                        assets.glassStudy().id(), assets.glassStudy().width(), assets.glassStudy().height(),
                        "optical-glass-study.png", null, "10:05"),
                new ChatMessage(13L, elena.id(), elena.name(), elena.initials(), elena.role(),
                        elena.avatarStart(), elena.avatarEnd(), false, MessageKind.STICKER,
                        "", localizedStickers.get(7).imageId(), ChatAssets.STICKER_SIZE, ChatAssets.STICKER_SIZE,
                        localizedStickers.get(7).label(), null, "10:06"));

        var mayaMessages = List.of(
                memberMsg(20L, maya, m.seedMaya1(), "10:40"),
                memberMsg(21L, maya, m.seedMaya2(), "10:42"));

        var opsMessages = List.of(
                systemMessage(30L, m.seedOps1(), "08:50"),
                memberMsg(31L, priya, m.seedOps2(), "08:55"),
                memberMsg(32L, ciBot, m.seedOps3(), "09:01"));

        var devonMessages = List.of(
                memberMsg(40L, devon, m.seedDevon1(), m.timeYesterday()),
                outgoingText(41L, m, m.seedDevon2(), null, m.timeYesterday()));

        var savedMessages = List.of(
                systemMessage(50L, m.seedSaved1(), m.timeToday()),
                outgoingText(51L, m, m.seedSaved2(), null, "09:00"));

        return List.of(
                new Conversation("core-eng", ConversationKind.GROUP, m.convCoreTitle(),
                        m.convCoreSub(), "PD", Color.argb8(0xff2563eb), Color.argb8(0xff4f46e5),
                        PresenceStatus.ONLINE, true, false, 0,
                        new Announcement(m.annCore(), "Maya Lin", m.timeTodayAt("09:12"), false),
                        coreMembers, coreMessages, "09:29"),
                new Conversation("design-studio", ConversationKind.GROUP, m.convDesignTitle(),
                        m.convDesignSub(), "WP", Color.argb8(0xffec4899), Color.argb8(0xff7c3aed),
                        PresenceStatus.ONLINE, false, false, 1,
                        new Announcement(m.annDesign(), "Elena Sato", m.timeYesterday(), false),
                        designMembers, designMessages, "10:06"),
                new Conversation("maya", ConversationKind.DIRECT, "Maya Lin",
                        m.convMayaSub(), "ML", maya.avatarStart(), maya.avatarEnd(),
                        PresenceStatus.ONLINE, false, false, 2, null, List.of(maya, self), mayaMessages, "10:42"),
                new Conversation("release-ops", ConversationKind.GROUP, m.convOpsTitle(),
                        m.convOpsSub(), "LC", Color.argb8(0xff0d9488), Color.argb8(0xff0284c7),
                        PresenceStatus.ONLINE, false, true, 0,
                        new Announcement(m.annOps(), "Priya Nair", m.timeTodayAt("08:50"), false),
                        opsMembers, opsMessages, "09:01"),
                new Conversation("devon", ConversationKind.DIRECT, "Devon Park",
                        m.convDevonSub(), "DP", devon.avatarStart(), devon.avatarEnd(),
                        PresenceStatus.ONLINE, false, false, 0, null, List.of(devon, self), devonMessages, m.timeYesterday()),
                new Conversation("saved", ConversationKind.SAVED, m.convSavedTitle(),
                        m.convSavedSub(), "FT", Color.argb8(0xff6366f1), Color.argb8(0xff3b82f6),
                        PresenceStatus.ONLINE, false, false, 0, null, List.of(self), savedMessages, "09:00"));
    }

    /// Creates a standard incoming text message from a seeded member.
    private static ChatMessage memberMsg(long id, Member member, String text, String time) {
        return new ChatMessage(
                id, member.id(), member.name(), member.initials(), member.role(),
                member.avatarStart(), member.avatarEnd(), false,
                MessageKind.TEXT, text, null, 0, 0, "", null, time);
    }
}
