package org.glavo.oruto.example.chat;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.example.chat.ChatModels.ChatMessage;
import org.glavo.oruto.example.chat.ChatModels.LightboxImage;
import org.glavo.oruto.example.common.ExampleAppContext;
import org.glavo.oruto.example.common.ExampleImageRegistry;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.shortcut.GlobalShortcut;
import org.glavo.oruto.spi.shortcut.GlobalShortcutCapability;
import org.glavo.oruto.spi.shortcut.GlobalShortcutHandle;
import org.glavo.oruto.spi.shortcut.ShortcutKey;
import org.glavo.oruto.spi.surface.DropAction;
import org.glavo.oruto.spi.surface.DropEffect;
import org.glavo.oruto.spi.surface.HostDropEvent;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Coordinator owning chat state, host capabilities, and smoke checks over the modular declarative views.
@NotNullByDefault
final class ChatShell implements AutoCloseable {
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
    /// Active composer editor control.
    private @Nullable TextEditorWidget composerEditor;
    /// Currently open in-window anchored popover, or null when closed.
    private final Signal<ChatUI.@Nullable ActivePopover> activePopover = Signal.of(null);
    /// Active OS global capture shortcut handle when toggled on.
    private @Nullable GlobalShortcutHandle hotkey;
    /// Guards against concurrent global-hotkey registration requests.
    private boolean registeringHotkey;
    /// Draft text bound to the Edit Announcement dialog input.
    private final Signal<String> announcementDraft = Signal.of("");
    /// Edit Announcement dialog controller surviving live locale shell rebuilds.
    private final DialogController announcementDialog = new DialogController();
    /// Tracks the last locale applied to {@link ChatStore} to keep store text synced outside reactive propagation.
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

    /// Builds the root declarative widget tree wrapped in {@link ChatShellView}.
    Widget buildRoot() {
        ctx.session().setDropHandler(this::handleDrop);
        var timelineCallbacks = new MessageTimelineView.Callbacks(
                this::openAnnouncementDialog,
                this::focusComposer,
                this::toggleMessageSearch,
                msg -> copyMessageText(msg, store.messages()),
                msg -> {
                    if (msg.imageId() != null) {
                        screenshot.pinImage(msg.imageId(), msg.imageWidth(), msg.imageHeight(), msg.imageLabel());
                    }
                },
                this::insertText);
        var horizontalComposer = new ComposerBarView.Callbacks(
                this::submitComposer,
                () -> screenshot.startCapture(store.hideWindowOnCapture().peek()),
                () -> chooseImageFile(store.messages()),
                this::tryAttachClipboardImage,
                anchor -> toggleEmojiPopover(anchor, store.messages(), false),
                anchor -> toggleCaptureOptionsPopover(anchor, store.messages(), false),
                editor -> composerEditor = editor);
        var verticalComposer = new ComposerBarView.Callbacks(
                this::submitComposer,
                () -> screenshot.startCapture(store.hideWindowOnCapture().peek()),
                () -> chooseImageFile(store.messages()),
                this::tryAttachClipboardImage,
                anchor -> toggleEmojiPopover(anchor, store.messages(), true),
                anchor -> toggleCaptureOptionsPopover(anchor, store.messages(), true),
                editor -> composerEditor = editor);
        var callbacks = new ChatShellView.Callbacks(
                this::dismissPopover,
                this::syncStoreLocale,
                anchor -> toggleLanguagePopover(anchor, store.messages()),
                id -> copyImage(id, store.messages()),
                img -> screenshot.pinImage(img.imageId(), img.width(), img.height(), img.label()),
                img -> saveLightboxImage(img, store.messages()),
                timelineCallbacks,
                horizontalComposer,
                verticalComposer);
        return new ChatShellView(ctx, store, composerDoc, activePopover,
                announcementDraft, announcementDialog, callbacks).materialize();
    }

    /// Keeps {@link ChatStore} localized when {@code ctx.locale()} changes externally after mount.
    private void syncStoreLocale(Locale loc) {
        if (loc.equals(appliedStoreLocale)) return;
        appliedStoreLocale = loc;
        ctx.session().runtime().scheduleAfterCommit(() -> {
            if (!closed) store.applyLocale(ChatMessages.forLocale(loc));
        });
    }

    /// Toggles the anchored in-window language popover listing Automatic (System) and all 5 languages.
    private void toggleLanguagePopover(Widget anchorWidget, ChatMessages m) {
        togglePopover("language", anchorWidget, ChatUI.PopoverPlacement.BESIDE_RAIL_BOTTOM,
                () -> ChatDialogsView.languagePopoverCard(ctx, m, this::dismissPopover, this::selectLanguage));
    }

    /// Toggles the anchored Emoji & Stickers popover next to the Emoji button.
    private void toggleEmojiPopover(Widget anchorWidget, ChatMessages m, boolean vertical) {
        togglePopover("emoji", anchorWidget,
                vertical ? ChatUI.PopoverPlacement.LEFT_TOP : ChatUI.PopoverPlacement.ABOVE_START,
                () -> ChatDialogsView.emojiPopoverCard(ctx.theme(), assets, m,
                        this::insertText,
                        sticker -> store.sendSticker(sticker, this::scheduleAutoReply),
                        this::dismissPopover));
    }

    /// Toggles the compact auto-sized popover exposing screenshot capture options.
    private void toggleCaptureOptionsPopover(Widget anchorWidget, ChatMessages m, boolean vertical) {
        togglePopover("capture-options", anchorWidget,
                vertical ? ChatUI.PopoverPlacement.LEFT_TOP : ChatUI.PopoverPlacement.ABOVE_START,
                () -> ChatDialogsView.captureOptionsCard(ctx.theme(), store, m,
                        this::dismissPopover, () -> toggleGlobalHotkey(m)));
    }

    /// Opens an in-window anchored popover, or closes it when toggling the same trigger ID.
    private void togglePopover(String id, Widget anchorWidget, ChatUI.PopoverPlacement placement,
                               Supplier<WidgetSpec> contentFactory) {
        @Nullable var current = activePopover.peek();
        if (current != null && current.id().equals(id)) {
            activePopover.set(null);
            return;
        }
        @Nullable var hits = ctx.session().runtime().lastHitTestSnapshot();
        @Nullable var entry = hits == null ? null : hits.entry(anchorWidget, null);
        var bounds = entry != null ? entry.worldBounds()
                : Objects.requireNonNull(anchorWidget.layoutGeometry()).snappedLogicalBounds();
        activePopover.set(new ChatUI.ActivePopover(id, bounds, placement, ctx.isRightToLeft(), contentFactory));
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

    /// Toggles the collapsible in-conversation message search strip.
    private void toggleMessageSearch() {
        boolean next = !store.messageSearchOpen().peek();
        store.messageSearchOpen().set(next);
        if (!next) store.messageSearchQuery().set("");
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
    private void copyImage(ImageResourceId id, ChatMessages m) {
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
        store.sendMessage("Smoke message hello", _ -> {});
        ctx.session().commit();
        store.selectConversation("saved");
        ctx.session().commit();
        store.selectConversation("design-studio");
        ctx.session().commit();
        store.selectConversation("core-eng");
        ctx.session().commit();
        store.updateAnnouncement("Smoke verified announcement.");
        store.sendSticker(assets.localizedStickers(store.messages()).getFirst(), _ -> {});
        store.addAttachment(assets.frameGraph(), "smoke.png");
        store.sendMessage("Smoke image caption", _ -> {});
        ctx.session().commit();

        var smokeAnchor = new Rect(360f, 660f, 24f, 24f);
        activePopover.set(new ChatUI.ActivePopover("capture-options", smokeAnchor, ChatUI.PopoverPlacement.ABOVE_START, false,
                () -> ChatDialogsView.captureOptionsCard(ctx.theme(), store, store.messages(),
                        this::dismissPopover, () -> toggleGlobalHotkey(store.messages()))));
        ctx.session().commit();
        dismissPopover();
        ctx.session().commit();
        activePopover.set(new ChatUI.ActivePopover("emoji", smokeAnchor, ChatUI.PopoverPlacement.ABOVE_START, false,
                () -> ChatDialogsView.emojiPopoverCard(ctx.theme(), assets, store.messages(),
                        this::insertText,
                        sticker -> store.sendSticker(sticker, this::scheduleAutoReply),
                        this::dismissPopover)));
        ctx.session().commit();
        dismissPopover();
        ctx.session().commit();
        activePopover.set(new ChatUI.ActivePopover("language", new Rect(12f, 700f, 32f, 32f),
                ChatUI.PopoverPlacement.BESIDE_RAIL_BOTTOM, false,
                () -> ChatDialogsView.languagePopoverCard(ctx, store.messages(),
                        this::dismissPopover, this::selectLanguage)));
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
}
