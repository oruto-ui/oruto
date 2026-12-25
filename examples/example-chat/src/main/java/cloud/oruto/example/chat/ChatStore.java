package cloud.oruto.example.chat;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.example.chat.ChatModels.*;
import cloud.oruto.example.common.ExampleImageRegistry;
import cloud.oruto.widgets.ToastController;
import cloud.oruto.widgets.ToastRequest;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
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
    /// Current user display name.
    static final String SELF_ID = "self";
    /// Current user monogram.
    static final String SELF_INITIALS = "ME";
    /// Current user display label.
    static final String SELF_NAME = "You";
    /// Timestamp formatter for newly sent messages.
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    /// Monotonic identifier generator for messages and pending attachments.
    private final AtomicLong nextId = new AtomicLong(100L);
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
    private final cloud.oruto.base.reactive.BooleanSignal hideWindowOnCapture = Signal.ofBoolean(true);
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

    /// Seeds the messenger with realistic engineering, design, direct, and saved conversations.
    public ChatStore(ChatAssets.Bundle assets) {
        this.conversations = Signal.of(seedConversations(assets));
        this.filteredConversations = Signal.computed(() -> {
            var filter = navFilter.get();
            String q = searchQuery.get().trim().toLowerCase(Locale.ROOT);
            var out = new ArrayList<Conversation>();
            for (var c : conversations.get()) {
                if (filter == NavFilter.GROUPS && c.kind() != ConversationKind.GROUP) continue;
                if (filter == NavFilter.DIRECT && c.kind() == ConversationKind.GROUP) continue;
                if (!q.isEmpty()
                        && !c.title().toLowerCase(Locale.ROOT).contains(q)
                        && !c.previewText().toLowerCase(Locale.ROOT).contains(q)) {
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
                if (msg.summary().toLowerCase(Locale.ROOT).contains(q)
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
    cloud.oruto.base.reactive.BooleanSignal hideWindowOnCapture() { return hideWindowOnCapture; }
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
        replyTarget.set(new ReplyRef(message.id(), message.senderName(), message.summary()));
    }

    /// Clears the active reply quote.
    void cancelReply() {
        replyTarget.set(null);
    }

    /// Adds an encoded/registered image to the pending attachment dock above the composer.
    public void addAttachment(ExampleImageRegistry.RegisteredImage image, String label) {
        var list = new ArrayList<>(pendingAttachments.peek());
        list.add(new PendingAttachment(nextId.incrementAndGet(), image.id(), image.width(), image.height(), label));
        pendingAttachments.set(List.copyOf(list));
    }

    /// Removes one staged attachment by identifier.
    void removeAttachment(long attachmentId) {
        var next = new ArrayList<PendingAttachment>();
        for (var item : pendingAttachments.peek()) {
            if (item.id() != attachmentId) next.add(item);
        }
        pendingAttachments.set(List.copyOf(next));
    }

    /// Clears all staged attachments.
    void clearAttachments() {
        if (!pendingAttachments.peek().isEmpty()) pendingAttachments.set(List.of());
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
            nextMessages.add(outgoingText(text, reply, now));
        } else {
            for (int i = 0; i < attachments.size(); i++) {
                var att = attachments.get(i);
                String caption = i == attachments.size() - 1 ? text : "";
                nextMessages.add(new ChatMessage(
                        nextId.incrementAndGet(), SELF_ID, SELF_NAME, SELF_INITIALS, MemberRole.MEMBER,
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
            String replyText = buildAutoReply(conv, text, hadImage, false);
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
                nextId.incrementAndGet(), SELF_ID, SELF_NAME, SELF_INITIALS, MemberRole.MEMBER,
                Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), true,
                MessageKind.STICKER, "", sticker.imageId(), ChatAssets.STICKER_SIZE, ChatAssets.STICKER_SIZE,
                sticker.label(), reply, now));
        updateConversation(conv.id(), c -> c.withMessages(List.copyOf(nextMessages), now, 0));
        replyTarget.set(null);
        if (conv.kind() == ConversationKind.DIRECT) {
            replyScheduler.accept(new ReplyPlan(conv.id(), buildAutoReply(conv, sticker.label(), false, true)));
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

    /// Replaces an outgoing message with a subtle recall notice.
    public void recallMessage(long messageId) {
        var conv = activeConversation.peek();
        var nextMessages = new ArrayList<ChatMessage>(conv.messages().size());
        boolean recalled = false;
        for (var msg : conv.messages()) {
            if (msg.id() == messageId && msg.outgoing() && msg.kind() != MessageKind.SYSTEM) {
                nextMessages.add(systemMessage("You recalled a message", msg.timestamp()));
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
        var announcement = new Announcement(text, SELF_NAME, "Today " + now);
        var nextMessages = new ArrayList<>(conv.messages());
        nextMessages.add(systemMessage("You updated the group announcement", now));
        var nextDismissed = new HashSet<>(dismissedAnnouncements.peek());
        nextDismissed.remove(conv.id());
        dismissedAnnouncements.set(Set.copyOf(nextDismissed));
        updateConversation(conv.id(), c -> c.withAnnouncement(announcement, List.copyOf(nextMessages), now));
        toasts.show(ToastRequest.success("Group announcement updated"));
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
    private ChatMessage outgoingText(String text, @Nullable ReplyRef reply, String time) {
        return new ChatMessage(
                nextId.incrementAndGet(), SELF_ID, SELF_NAME, SELF_INITIALS, MemberRole.MEMBER,
                Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), true,
                MessageKind.TEXT, text, null, 0, 0, "", reply, time);
    }

    /// Creates a centered system notice message.
    private ChatMessage systemMessage(String text, String time) {
        return new ChatMessage(
                nextId.incrementAndGet(), "system", "System", "•", MemberRole.MEMBER,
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
    private static String buildAutoReply(Conversation conv, String text, boolean image, boolean sticker) {
        if (image) return "Got the screenshot — super sharp! I'll check the layout details and follow up shortly.";
        if (sticker) return "Love that sticker! Ready to ship the next milestone.";
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("hello") || lower.contains("hi") || lower.contains("hey")) {
            return "Hey! Everything is running smoothly on the latest build.";
        }
        if (lower.contains("screen") || lower.contains("capture") || lower.contains("shot")) {
            return "Try the screenshot button or Ctrl+Alt+A — you can annotate, pin, or send straight here.";
        }
        return conv.id().equals("maya")
                ? "Sounds great! I'll review it right after the frame pacing check."
                : "Received — nice work on the shader timing pass.";
    }

    /// Scheduled auto-reply descriptor delivered asynchronously after showing typing state.
    @NotNullByDefault
    public record ReplyPlan(String conversationId, String text) {}

    /// Builds the deterministic initial conversation dataset.
    private @Unmodifiable List<Conversation> seedConversations(ChatAssets.Bundle assets) {
        var maya = new Member("maya", "Maya Lin", "ML", "Rendering Lead", MemberRole.OWNER,
                PresenceStatus.ONLINE, Color.argb8(0xff3b82f6), Color.argb8(0xff6366f1));
        var devon = new Member("devon", "Devon Park", "DP", "Typography & Text", MemberRole.ADMIN,
                PresenceStatus.ONLINE, Color.argb8(0xff10b981), Color.argb8(0xff0d9488));
        var elena = new Member("elena", "Elena Sato", "ES", "Design Systems", MemberRole.ADMIN,
                PresenceStatus.BUSY, Color.argb8(0xffec4899), Color.argb8(0xff8b5cf6));
        var kenji = new Member("kenji", "Kenji Mori", "KM", "Platform Win32", MemberRole.MEMBER,
                PresenceStatus.ONLINE, Color.argb8(0xfff59e0b), Color.argb8(0xffea580c));
        var noah = new Member("noah", "Noah Weber", "NW", "Vulkan Backend", MemberRole.MEMBER,
                PresenceStatus.AWAY, Color.argb8(0xff06b6d4), Color.argb8(0xff2563eb));
        var priya = new Member("priya", "Priya Nair", "PN", "Build & Release", MemberRole.MEMBER,
                PresenceStatus.ONLINE, Color.argb8(0xff8b5cf6), Color.argb8(0xff6d28d9));
        var lucas = new Member("lucas", "Lucas Gomez", "LG", "Accessibility", MemberRole.MEMBER,
                PresenceStatus.OFFLINE, Color.argb8(0xff64748b), Color.argb8(0xff475569));
        var hana = new Member("hana", "Hana Cho", "HC", "Shaders & Glass", MemberRole.MEMBER,
                PresenceStatus.ONLINE, Color.argb8(0xfff43f5e), Color.argb8(0xffe11d48));
        var ciBot = new Member("ci-bot", "Oruto CI", "CI", "Automated Checks", MemberRole.BOT,
                PresenceStatus.ONLINE, Color.argb8(0xff475569), Color.argb8(0xff1e293b));
        var self = new Member(SELF_ID, SELF_NAME, SELF_INITIALS, "Developer", MemberRole.MEMBER,
                PresenceStatus.ONLINE, Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff));

        var coreMembers = List.of(maya, devon, elena, kenji, noah, priya, lucas, hana, ciBot, self);
        var designMembers = List.of(elena, maya, hana, devon, priya, lucas, self);
        var opsMembers = List.of(priya, kenji, noah, ciBot, self);

        var coreMessages = List.of(
                systemMessage("Maya Lin pinned a group announcement", "09:12"),
                memberMsg(maya, "Morning everyone! WebView2 Z-order and visibility sync landed cleanly on Win32.", "09:14"),
                memberMsg(kenji, "Verified on both D3D11 and Vulkan — scrolling, minimize/restore, and modal occlusion all pass 100%.", "09:18"),
                new ChatMessage(nextId.incrementAndGet(), devon.id(), devon.name(), devon.initials(), devon.role(),
                        devon.avatarStart(), devon.avatarEnd(), false, MessageKind.IMAGE,
                        "Latest 60 Hz frame pacing snapshot after sparse-strip reuse:",
                        assets.frameGraph().id(), assets.frameGraph().width(), assets.frameGraph().height(),
                        "frame-pacing-60hz.png", null, "09:24"),
                new ChatMessage(nextId.incrementAndGet(), SELF_ID, SELF_NAME, SELF_INITIALS, MemberRole.MEMBER,
                        Color.argb8(0xff2a7fff), Color.argb8(0xff5b5eff), true, MessageKind.TEXT,
                        "Super clean curve! We're ready to dogfood the new standalone Chat example with the QQ-style screenshot tool.",
                        null, 0, 0, "",
                        new ReplyRef(104L, "Devon Park", "[Image] Latest 60 Hz frame pacing snapshot after sparse-strip reuse:"),
                        "09:27"),
                memberMsg(ciBot, "Check complete: all core modules and architecture guardrails passed with zero reflection.", "09:29"));

        var designMessages = List.of(
                systemMessage("Elena Sato created Design & Motion Studio", "Yesterday"),
                memberMsg(elena, "Sharing the updated liquid glass refraction study for light and dark surfaces.", "10:02"),
                new ChatMessage(nextId.incrementAndGet(), hana.id(), hana.name(), hana.initials(), hana.role(),
                        hana.avatarStart(), hana.avatarEnd(), false, MessageKind.IMAGE,
                        "Optical bevel IOR 1.52 dispersion test:",
                        assets.glassStudy().id(), assets.glassStudy().width(), assets.glassStudy().height(),
                        "optical-glass-study.png", null, "10:05"),
                new ChatMessage(nextId.incrementAndGet(), elena.id(), elena.name(), elena.initials(), elena.role(),
                        elena.avatarStart(), elena.avatarEnd(), false, MessageKind.STICKER,
                        "", assets.stickers().get(7).imageId(), ChatAssets.STICKER_SIZE, ChatAssets.STICKER_SIZE,
                        assets.stickers().get(7).label(), null, "10:06"));

        var mayaMessages = List.of(
                memberMsg(maya, "Hey! Could you grab a quick screenshot of the new composer bar when you get a chance?", "10:40"),
                memberMsg(maya, "You can click the scissors icon or press Ctrl+Alt+A to annotate and send it right here.", "10:42"));

        var opsMessages = List.of(
                systemMessage("Release Ops checklist updated", "08:50"),
                memberMsg(priya, "Scheme C split keeps examples clean and minimal-privilege with zero native access in Chat.", "08:55"),
                memberMsg(ciBot, "Headless smoke checks enabled across example-common and example-chat.", "09:01"));

        var devonMessages = List.of(
                memberMsg(devon, "HarfRust color emoji fallback is wired through ExampleFonts.resources().", "Yesterday"),
                outgoingText("Awesome, emojis and monospace shortcuts both render crisply.", null, "Yesterday"));

        var savedMessages = List.of(
                systemMessage("Personal scratchpad — saved locally in memory", "Today"),
                outgoingText("Tip: Drop PNG/JPG/WebP images onto the window or paste from clipboard with Ctrl+V.", null, "09:00"));

        return List.of(
                new Conversation("core-eng", ConversationKind.GROUP, "Oruto Core Engineering",
                        "10 members · 7 online", "OC", Color.argb8(0xff2563eb), Color.argb8(0xff4f46e5),
                        PresenceStatus.ONLINE, true, false, 0,
                        new Announcement(
                                "Release freeze Friday 18:00. Run ./gradlew check --configuration-cache before pushing. Report WebView or screenshot regressions here with annotated captures.",
                                "Maya Lin", "Today 09:12"),
                        coreMembers, coreMessages, "09:29"),
                new Conversation("design-studio", ConversationKind.GROUP, "Design & Motion Studio",
                        "7 members · 4 online", "DM", Color.argb8(0xffec4899), Color.argb8(0xff7c3aed),
                        PresenceStatus.ONLINE, false, false, 1,
                        new Announcement(
                                "Use semantic ThemePalette tokens for every surface and border so Light, Dark, and High Contrast stay balanced.",
                                "Elena Sato", "Yesterday"),
                        designMembers, designMessages, "10:06"),
                new Conversation("maya", ConversationKind.DIRECT, "Maya Lin",
                        "Online · Rendering Lead", "ML", maya.avatarStart(), maya.avatarEnd(),
                        PresenceStatus.ONLINE, false, false, 2, null, List.of(maya, self), mayaMessages, "10:42"),
                new Conversation("release-ops", ConversationKind.GROUP, "Release Ops",
                        "5 members · muted", "RO", Color.argb8(0xff0d9488), Color.argb8(0xff0284c7),
                        PresenceStatus.ONLINE, false, true, 0,
                        new Announcement(
                                "All examples keep zero java.desktop and zero reflection. Verify with :oruto-arch-checks:check.",
                                "Priya Nair", "Today 08:50"),
                        opsMembers, opsMessages, "09:01"),
                new Conversation("devon", ConversationKind.DIRECT, "Devon Park",
                        "Online · Typography & Text", "DP", devon.avatarStart(), devon.avatarEnd(),
                        PresenceStatus.ONLINE, false, false, 0, null, List.of(devon, self), devonMessages, "Yesterday"),
                new Conversation("saved", ConversationKind.SAVED, "Saved Messages",
                        "Notes, images & screenshots", "SM", Color.argb8(0xff6366f1), Color.argb8(0xff3b82f6),
                        PresenceStatus.ONLINE, false, false, 0, null, List.of(self), savedMessages, "09:00"));
    }

    /// Creates a standard incoming text message from a seeded member.
    private ChatMessage memberMsg(Member member, String text, String time) {
        return new ChatMessage(
                nextId.incrementAndGet(), member.id(), member.name(), member.initials(), member.role(),
                member.avatarStart(), member.avatarEnd(), false,
                MessageKind.TEXT, text, null, 0, 0, "", null, time);
    }
}
