package org.glavo.oruto.example.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Image;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.Show;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.example.chat.ChatModels.LightboxImage;
import org.glavo.oruto.example.common.ExampleAppContext;
import org.glavo.oruto.example.common.ExampleLocales;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.Tabs;
import org.glavo.oruto.widgets.TextField;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative dialogs, lightbox overlay, and anchored popover cards for Oruto Chat.
@NotNullByDefault
final class ChatDialogsView {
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

    /// Utility holder only.
    private ChatDialogsView() {}

    /// Builds the static language option list starting with Automatic (System).
    private static @Unmodifiable List<LanguageOption> buildLanguageOptions() {
        var list = new ArrayList<LanguageOption>(ExampleLocales.SUPPORTED.size() + 1);
        list.add(new LanguageOption(null));
        for (var loc : ExampleLocales.SUPPORTED) list.add(new LanguageOption(loc));
        return List.copyOf(list);
    }

    /// Builds the Edit Group Announcement modal dialog bound to {@code controller}.
    static WidgetSpec announcementDialog(
            DialogController controller,
            Signal<String> draft,
            ChatMessages m,
            boolean vertical,
            Runnable onConfirm
    ) {
        return Dialog.of(
                controller,
                m.dialogAnnouncementTitle(),
                Box.of(TextField.controlled(draft, draft::set)
                        .placeholder(m.dialogAnnouncementPlaceholder()))
                        .width(vertical ? 340f : 400f))
                .actions(m.btnSave(), m.btnCancel())
                .onConfirm(onConfirm);
    }

    /// Builds the reactive in-window popover overlay slot.
    static WidgetSpec popoverLayer(ReadableSignal<ChatUI.@Nullable ActivePopover> activePopover, Runnable onDismiss) {
        return Switch.of(activePopover, popover ->
                popover == null ? Box.empty() : ChatUI.popoverOverlay(popover, onDismiss));
    }

    /// Builds the full-window image lightbox overlay with copy, pin, save, and close controls.
    static WidgetSpec lightbox(
            ReadableSignal<Theme> theme,
            ChatStore store,
            ChatMessages m,
            Consumer<ImageResourceId> onCopyImage,
            Consumer<LightboxImage> onPinImage,
            Consumer<LightboxImage> onSaveImage
    ) {
        return Show.when(() -> store.lightboxImage().get() != null, () -> {
            var img = Objects.requireNonNull(store.lightboxImage().peek());
            float maxW = 780f;
            float maxH = 520f;
            float ratio = Math.min(1f, Math.min(maxW / Math.max(1, img.width()), maxH / Math.max(1, img.height())));
            float w = Math.max(240f, Math.round(img.width() * ratio));
            float h = Math.max(180f, Math.round(img.height() * ratio));
            var preview = Box.of(Image.of(img.imageId(),
                    new Size(Math.max(1, img.width()), Math.max(1, img.height())))
                    .fit(ImageFit.CONTAIN))
                    .size(w, h)
                    .clipContent(true)
                    .cornerRadius(10f);
            var header = Flex.inline(
                    ChatUI.text(theme, img.label(), 13f, 600, false),
                    Flex.grow(1f, Box.empty()),
                    ActionButton.of(m.btnCopy(), () -> onCopyImage.accept(img.imageId()))
                            .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of(m.btnPin(), () -> {
                        onPinImage.accept(img);
                        store.closeLightbox();
                    }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of(m.btnSavePng(), () -> onSaveImage.accept(img))
                            .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE),
                    ActionButton.of(m.btnClose(), store::closeLightbox)
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL))
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER);
            var card = Box.of(EnvironmentScope.with(
                    Environment.WRITING_MODE,
                    WritingMode.HORIZONTAL_TB,
                    Flex.column(header, preview).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)))
                    .cornerRadius(14f)
                    .padding(16f, 14f)
                    .shadow(Shadow.outer(0f, 16f, 40f, -4f, Color.argb8(0x66000000)))
                    .background(Signal.computed(() -> Brush.solid(theme.get().palette().surfaceElevated())));
            return ChatUI.fullViewportScrim(card, store::closeLightbox);
        });
    }

    /// Builds the compact Spectrum-styled language selection popover card.
    static WidgetSpec languagePopoverCard(
            ExampleAppContext ctx,
            ChatMessages m,
            Runnable onDismiss,
            Consumer<@Nullable Locale> onSelectLanguage
    ) {
        var theme = ctx.theme();
        var rows = new ArrayList<WidgetSpec>(LANGUAGE_OPTIONS.size());
        for (var opt : LANGUAGE_OPTIONS) {
            boolean active = opt.locale() == null
                    ? ctx.followSystemLocale().peek()
                    : !ctx.followSystemLocale().peek() && ctx.locale().peek().equals(opt.locale());
            String label = opt.locale() == null ? m.langAuto() : ExampleLocales.nativeLabel(opt.locale());
            var hovered = Signal.ofBoolean(false);
            var row = Box.of(Flex.row(
                    Flex.grow(1f, Text.of(label)
                            .maxLines(1)
                            .fontSize(12.5f)
                            .fontWeight(active ? 600 : 400)
                            .color(Signal.computed(() -> active
                                    ? theme.get().palette().accent()
                                    : theme.get().palette().textPrimary()))),
                    active ? ChatUI.vectorIcon(ChatIcons.Icon.CHECK, 13f, null) : Box.empty().size(13f, 13f))
                    .gap(8f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .cornerRadius(6f)
                    .padding(10f, 6f)
                    .background(Signal.computed(() -> {
                        var p = theme.get().palette();
                        return Brush.solid(active ? p.selectionFill()
                                : hovered.get() ? p.surfaceHover() : Color.TRANSPARENT);
                    }));
            rows.add(ChatUI.clickBox(row, hovered, () -> {
                onDismiss.run();
                onSelectLanguage.accept(opt.locale());
            }));
        }
        var content = Box.of(EnvironmentScope.with(
                Environment.WRITING_MODE,
                WritingMode.HORIZONTAL_TB,
                Flex.column(rows).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)))
                .width(184f);
        return ChatUI.popoverCard(theme, content, 8f, 4f, 4f);
    }

    /// Builds the auto-sized Spectrum-styled screenshot options popover card.
    static WidgetSpec captureOptionsCard(
            ReadableSignal<Theme> theme,
            ChatStore store,
            ChatMessages m,
            Runnable onDismiss,
            Runnable onToggleGlobalHotkey
    ) {
        var hideRow = buildToggleMenuRow(theme, m.menuHideOnCapture(),
                store.hideWindowOnCapture()::get,
                () -> store.hideWindowOnCapture().set(!store.hideWindowOnCapture().peek()));
        var hotkeyRow = buildToggleMenuRow(theme, m.menuGlobalHotkey(),
                store.globalShortcutActive()::get,
                () -> {
                    onDismiss.run();
                    onToggleGlobalHotkey.run();
                });
        var content = EnvironmentScope.with(
                Environment.WRITING_MODE,
                WritingMode.HORIZONTAL_TB,
                Flex.column(hideRow, hotkeyRow).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH));
        return ChatUI.popoverCard(theme, content, 8f, 4f, 4f);
    }

    /// Builds the tabbed Emoji & Stickers popover card creating fresh grids on every tab activation.
    static WidgetSpec emojiPopoverCard(
            ReadableSignal<Theme> theme,
            ChatAssets.Bundle assets,
            ChatMessages m,
            Consumer<String> onInsertEmoji,
            Consumer<ChatModels.StickerDef> onSendSticker,
            Runnable onDismiss
    ) {
        var tabs = Tabs.of(List.of(
                TabItem.of("emoji", m.tabEmoji(), () -> buildEmojiGrid(theme, onInsertEmoji, onDismiss)),
                TabItem.of("stickers", m.tabStickers(), () -> buildStickerGrid(theme, assets, m, onSendSticker, onDismiss))),
                "emoji");
        var content = Box.of(EnvironmentScope.with(
                Environment.WRITING_MODE,
                WritingMode.HORIZONTAL_TB,
                tabs))
                .size(312f, 286f)
                .clipContent(true);
        return ChatUI.popoverCard(theme, content, 12f, 0f, 0f);
    }

    /// Builds one compact checkable menu row with reliable hover highlighting.
    private static WidgetSpec buildToggleMenuRow(ReadableSignal<Theme> theme, String label,
                                                 Supplier<Boolean> checked, Runnable onToggle) {
        var hovered = Signal.ofBoolean(false);
        var row = Box.of(Flex.row(
                Switch.of(Signal.computed(checked), on ->
                        on ? ChatUI.vectorIcon(ChatIcons.Icon.CHECK, 13f, null) : Box.empty().size(13f, 13f)),
                Text.of(label)
                        .maxLines(1)
                        .fontSize(12.5f)
                        .color(Signal.computed(() -> theme.get().palette().textPrimary())))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER))
                .cornerRadius(6f)
                .padding(10f, 6f)
                .background(Signal.computed(() -> Brush.solid(hovered.get()
                        ? theme.get().palette().surfaceHover()
                        : Color.TRANSPARENT)));
        return ChatUI.clickBox(row, hovered, onToggle);
    }

    /// Builds a fresh emoji grid with hover highlights for the Emoji tab.
    private static WidgetSpec buildEmojiGrid(ReadableSignal<Theme> theme, Consumer<String> onInsertEmoji,
                                             Runnable onDismiss) {
        var emojiRows = new ArrayList<WidgetSpec>();
        for (int r = 0; r < EMOJIS.size(); r += 6) {
            var cells = new ArrayList<WidgetSpec>();
            for (int c = 0; c < 6 && r + c < EMOJIS.size(); c++) {
                String glyph = EMOJIS.get(r + c);
                var hovered = Signal.ofBoolean(false);
                var btn = Box.of(Flex.row(Text.of(glyph).fontSize(20f))
                        .mainAxisAlignment(MainAxisAlignment.CENTER)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER))
                        .size(44f, 40f)
                        .cornerRadius(8f)
                        .background(Signal.computed(() -> Brush.solid(hovered.get()
                                ? theme.get().palette().surfaceHover()
                                : Color.TRANSPARENT)));
                cells.add(ChatUI.clickBox(btn, hovered, () -> {
                    onInsertEmoji.accept(glyph);
                    onDismiss.run();
                }));
            }
            emojiRows.add(Flex.row(cells).gap(4f));
        }
        return Box.of(Flex.column(emojiRows).gap(4f)).padding(10f, 10f);
    }

    /// Builds a fresh sticker grid with hover highlights for the Stickers tab.
    private static WidgetSpec buildStickerGrid(ReadableSignal<Theme> theme, ChatAssets.Bundle assets,
                                               ChatMessages m, Consumer<ChatModels.StickerDef> onSendSticker,
                                               Runnable onDismiss) {
        var localizedStickers = assets.localizedStickers(m);
        var stickerRows = new ArrayList<WidgetSpec>();
        for (int r = 0; r < localizedStickers.size(); r += 4) {
            var cells = new ArrayList<WidgetSpec>();
            for (int c = 0; c < 4 && r + c < localizedStickers.size(); c++) {
                var st = localizedStickers.get(r + c);
                var hovered = Signal.ofBoolean(false);
                var tile = Box.of(Flex.column(
                        Box.of(Image.of(st.imageId(), new Size(ChatAssets.STICKER_SIZE, ChatAssets.STICKER_SIZE))
                                .fit(ImageFit.CONTAIN))
                                .size(56f, 56f)
                                .clipContent(true),
                        ChatUI.text(theme, st.label(), 10.5f, 500, true).maxLines(1))
                        .gap(4f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER))
                        .cornerRadius(8f)
                        .padding(6f, 6f)
                        .background(Signal.computed(() -> Brush.solid(hovered.get()
                                ? theme.get().palette().surfaceHover()
                                : Color.TRANSPARENT)));
                cells.add(ChatUI.clickBox(tile, hovered, () -> {
                    onSendSticker.accept(st);
                    onDismiss.run();
                }));
            }
            stickerRows.add(Flex.row(cells).gap(6f));
        }
        return Box.of(Flex.column(stickerRows).gap(6f)).padding(10f, 10f);
    }
}
