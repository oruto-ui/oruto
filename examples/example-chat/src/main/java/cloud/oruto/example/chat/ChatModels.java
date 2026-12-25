package cloud.oruto.example.chat;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.resource.ImageResourceId;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable data records and enumerations backing the Oruto Chat messenger example.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ChatModels {
    /// Utility container only.
    private ChatModels() {}

    /// Conversation topology controlling header subtitles and info drawer sections.
    public enum ConversationKind {
        /// Multi-user group chat with announcement and member list.
        GROUP,
        /// One-to-one direct message conversation.
        DIRECT,
        /// Personal saved-messages scratchpad for notes and screenshots.
        SAVED
    }

    /// Primary navigation rail filter over the conversation list.
    public enum NavFilter {
        /// All conversations regardless of type.
        ALL,
        /// Group chats only.
        GROUPS,
        /// Direct messages and saved scratchpad.
        DIRECT
    }

    /// Live user presence indicator displayed on avatars and profiles.
    public enum PresenceStatus {
        /// Active and available.
        ONLINE,
        /// Occupied or in do-not-disturb mode.
        BUSY,
        /// Idle away from desk.
        AWAY,
        /// Not currently connected.
        OFFLINE
    }

    /// Member role within a group chat.
    public enum MemberRole {
        /// Creator and primary administrator.
        OWNER,
        /// Delegated moderator.
        ADMIN,
        /// Regular participant.
        MEMBER,
        /// Automated local assistant responding to messages offline.
        BOT
    }

    /// Payload category determining chat bubble rendering.
    public enum MessageKind {
        /// Plain text message with optional quote reference.
        TEXT,
        /// Image or annotated screenshot with optional caption.
        IMAGE,
        /// Standalone transparent procedural sticker.
        STICKER,
        /// Centered non-bubble system notification.
        SYSTEM
    }

    /// Group or direct-chat participant profile.
    @NotNullByDefault
    public record Member(
            String id,
            String name,
            String initials,
            String title,
            MemberRole role,
            PresenceStatus status,
            Color avatarStart,
            Color avatarEnd) {
        /// Returns a short role pill label using the active locale bundle, or empty string for standard members.
        public String roleBadge(ChatMessages messages) {
            return switch (role) {
                case OWNER -> messages.roleOwner();
                case ADMIN -> messages.roleAdmin();
                case BOT -> messages.roleBot();
                case MEMBER -> "";
            };
        }

        /// Returns a short English role pill label, or empty string for standard members.
        public String roleBadge() {
            return switch (role) {
                case OWNER -> "Owner";
                case ADMIN -> "Admin";
                case BOT -> "Bot";
                case MEMBER -> "";
            };
        }
    }

    /// Pinned notice shown at the top of a group chat and in its right drawer.
    @NotNullByDefault
    public record Announcement(String text, String authorName, String updatedAt, boolean custom) {
        /// Creates a non-custom seeded announcement descriptor.
        public Announcement(String text, String authorName, String updatedAt) {
            this(text, authorName, updatedAt, false);
        }
    }

    /// Compact summary of a quoted message rendered inside a reply bubble.
    @NotNullByDefault
    public record ReplyRef(long messageId, String senderName, String preview) {}

    /// Single immutable message entry inside a conversation timeline.
    @NotNullByDefault
    public record ChatMessage(
            long id,
            String senderId,
            String senderName,
            String senderInitials,
            MemberRole senderRole,
            Color senderColorStart,
            Color senderColorEnd,
            boolean outgoing,
            MessageKind kind,
            String text,
            @Nullable ImageResourceId imageId,
            int imageWidth,
            int imageHeight,
            String imageLabel,
            @Nullable ReplyRef replyTo,
            String timestamp) {
        /// Returns a short localized single-line preview for conversation rows and reply quotes.
        public String summary(ChatMessages messages) {
            return switch (kind) {
                case TEXT -> text.replace('\n', ' ');
                case IMAGE -> messages.previewImage(text.isBlank() ? imageLabel : text.replace('\n', ' '));
                case STICKER -> messages.previewSticker(imageLabel);
                case SYSTEM -> text;
            };
        }

        /// Returns a short single-line preview for conversation rows and reply quotes.
        public String summary() {
            return switch (kind) {
                case TEXT -> text.replace('\n', ' ');
                case IMAGE -> text.isBlank() ? "[Image] " + imageLabel : "[Image] " + text.replace('\n', ' ');
                case STICKER -> "[Sticker] " + imageLabel;
                case SYSTEM -> text;
            };
        }
    }

    /// Immutable conversation snapshot held inside the reactive store.
    @NotNullByDefault
    public record Conversation(
            String id,
            ConversationKind kind,
            String title,
            String subtitle,
            String initials,
            Color avatarStart,
            Color avatarEnd,
            PresenceStatus presence,
            boolean pinned,
            boolean muted,
            int unreadCount,
            @Nullable Announcement announcement,
            @Unmodifiable List<Member> members,
            @Unmodifiable List<ChatMessage> messages,
            String lastTime) {
        /// Defensive copy ensuring immutable member and message snapshots.
        public Conversation {
            members = List.copyOf(members);
            messages = List.copyOf(messages);
        }

        /// Returns a copy with updated unread count.
        Conversation withUnread(int value) {
            return new Conversation(id, kind, title, subtitle, initials, avatarStart, avatarEnd,
                    presence, pinned, muted, Math.max(0, value), announcement, members, messages, lastTime);
        }

        /// Returns a copy with toggled pin state.
        Conversation withPinned(boolean value) {
            return new Conversation(id, kind, title, subtitle, initials, avatarStart, avatarEnd,
                    presence, value, muted, unreadCount, announcement, members, messages, lastTime);
        }

        /// Returns a copy with toggled mute state.
        Conversation withMuted(boolean value) {
            return new Conversation(id, kind, title, subtitle, initials, avatarStart, avatarEnd,
                    presence, pinned, value, unreadCount, announcement, members, messages, lastTime);
        }

        /// Returns a copy with updated messages, timestamp, and unread count.
        Conversation withMessages(@Unmodifiable List<ChatMessage> nextMessages, String time, int nextUnread) {
            return new Conversation(id, kind, title, subtitle, initials, avatarStart, avatarEnd,
                    presence, pinned, muted, Math.max(0, nextUnread), announcement, members, nextMessages, time);
        }

        /// Returns a copy with a new pinned announcement and updated message list.
        Conversation withAnnouncement(@Nullable Announcement next, @Unmodifiable List<ChatMessage> nextMessages, String time) {
            return new Conversation(id, kind, title, subtitle, initials, avatarStart, avatarEnd,
                    presence, pinned, muted, unreadCount, next, members, nextMessages, time);
        }

        /// Returns the localized latest message preview or the conversation subtitle when empty.
        public String previewText(ChatMessages bundle) {
            return messages.isEmpty() ? subtitle : messages.getLast().summary(bundle);
        }

        /// Returns the latest message preview or the conversation subtitle when empty.
        public String previewText() {
            return messages.isEmpty() ? subtitle : messages.getLast().summary();
        }
    }

    /// Queued image waiting in the composer dock before the user sends the message.
    @NotNullByDefault
    public record PendingAttachment(long id, ImageResourceId imageId, int width, int height, String label) {}

    /// Procedural sticker asset exposed inside the emoji & sticker popover.
    @NotNullByDefault
    public record StickerDef(String key, String label, ImageResourceId imageId) {}

    /// Active image preview shown inside the full-window lightbox overlay.
    @NotNullByDefault
    public record LightboxImage(ImageResourceId imageId, int width, int height, String label) {}
}
