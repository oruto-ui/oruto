package org.glavo.oruto.example.chat;

import java.util.ArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Image;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Show;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative composer dock views for horizontal and vertical (Mongolian) chat layouts.
@NotNullByDefault
final class ComposerBarView implements View {
    /// Callbacks wired from {@link ChatShell} for composer actions and anchored popovers.
    @NotNullByDefault
    record Callbacks(
            Runnable onSubmit,
            Runnable onStartCapture,
            Runnable onChooseImage,
            BooleanSupplier onTryPasteClipboardImage,
            Consumer<Widget> onToggleEmoji,
            Consumer<Widget> onToggleCaptureOptions,
            Consumer<TextEditorWidget> onEditorCreated
    ) {}

    /// Reactive theme signal.
    private final ReadableSignal<Theme> theme;
    /// Reactive chat store.
    private final ChatStore store;
    /// Localized message bundle.
    private final ChatMessages messages;
    /// Shared composer text document retained across switches.
    private final PieceTableDocument composerDoc;
    /// Active popover signal for toolbar button highlight.
    private final ReadableSignal<ChatUI.@Nullable ActivePopover> activePopover;
    /// Whether this composer renders inside the vertical-LR Mongolian layout.
    private final boolean vertical;
    /// Shell callbacks.
    private final Callbacks callbacks;

    /// Constructs a horizontal or vertical composer bar view.
    ComposerBarView(
            ReadableSignal<Theme> theme,
            ChatStore store,
            ChatMessages messages,
            PieceTableDocument composerDoc,
            ReadableSignal<ChatUI.@Nullable ActivePopover> activePopover,
            boolean vertical,
            Callbacks callbacks
    ) {
        this.theme = theme;
        this.store = store;
        this.messages = messages;
        this.composerDoc = composerDoc;
        this.activePopover = activePopover;
        this.vertical = vertical;
        this.callbacks = callbacks;
    }

    @Override
    public WidgetSource build(BuildContext cx) {
        var toolbar = buildToolbar(vertical);
        var editorSpec = new ComposerEditorSpec(composerDoc, callbacks);
        var sendBtn = ActionButton.of(messages.btnSend(), callbacks.onSubmit())
                .size(ControlSize.S)
                .variant(ControlVariant.ACCENT)
                .controlStyle(ControlStyle.FILL);

        if (vertical) {
            var vToolbar = Box.of(ScrollView.vertical(toolbar)).width(34f);
            var vEditor = Box.of(editorSpec).width(56f);
            var vFooter = Box.of(Flex.inline(Flex.grow(1f, Box.empty()), sendBtn)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .width(34f);

            var replyCol = Show.when(() -> store.replyTarget().get() != null,
                    () -> Flex.block(Box.of(buildReplyBar()).width(32f), Box.empty().width(4f))
                            .gap(0f)
                            .crossAxisAlignment(CrossAxisAlignment.STRETCH));
            var attachCol = Show.when(() -> !store.pendingAttachments().get().isEmpty(),
                    () -> Flex.block(Box.of(buildAttachmentStrip()).width(58f), Box.empty().width(4f))
                            .gap(0f)
                            .crossAxisAlignment(CrossAxisAlignment.STRETCH));

            var dock = Flex.block(replyCol, attachCol, vToolbar, Box.empty().width(4f),
                    vEditor, Box.empty().width(4f), vFooter)
                    .gap(0f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            return Box.of(dock)
                    .padding(10f, 6f)
                    .background(Signal.computed(() -> Brush.solid(theme.get().palette().surface())));
        }

        var editorBox = Box.of(editorSpec).height(76f);
        var footer = Flex.inline(Flex.grow(1f, Box.empty()), Box.of(sendBtn).width(76f))
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        var dock = Flex.column(buildReplyBar(), buildAttachmentStrip(), toolbar, editorBox, footer)
                .gap(4f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        return Box.of(dock)
                .padding(14f, 8f)
                .background(Signal.computed(() -> Brush.solid(theme.get().palette().surface())));
    }

    /// Builds the icon-only composer toolbar shared between horizontal and vertical layouts.
    private WidgetSpec buildToolbar(boolean vertical) {
        var placement = vertical ? TooltipPlacement.RIGHT : TooltipPlacement.TOP;

        var emojiHolder = new @Nullable Widget[1];
        var emojiIcon = ChatUI.iconButton(() -> ChatIcons.Icon.EMOJI,
                () -> {
                    var p = activePopover.get();
                    return p != null && p.id().equals("emoji");
                }, messages.btnEmoji(), () -> {
                    if (emojiHolder[0] != null) callbacks.onToggleEmoji().accept(emojiHolder[0]);
                }, emojiHolder);

        var shotIcon = ChatUI.iconButton(() -> ChatIcons.Icon.SCREENSHOT, () -> false,
                messages.btnScreenshot(), callbacks.onStartCapture());
        var chevronHolder = new @Nullable Widget[1];
        var chevronIcon = ChatUI.smallIconButton(ChatIcons.Icon.CHEVRON_DOWN,
                vertical ? 28f : 18f, vertical ? 18f : 28f,
                messages.btnScreenshot(), () -> {
                    if (chevronHolder[0] != null) callbacks.onToggleCaptureOptions().accept(chevronHolder[0]);
                }, chevronHolder);
        var splitShot = Flex.inline(shotIcon, chevronIcon)
                .gap(0f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var imageIcon = ChatUI.iconButton(() -> ChatIcons.Icon.IMAGE, () -> false,
                messages.btnImage(), callbacks.onChooseImage());

        var strip = Flex.inline(
                Tooltip.of(emojiIcon, messages.btnEmoji()).placement(placement),
                Tooltip.of(splitShot, messages.btnScreenshot()).placement(placement),
                Tooltip.of(imageIcon, messages.btnImage()).placement(placement))
                .gap(4f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        return vertical ? strip : Box.of(strip).height(34f);
    }

    /// Builds the optional reply preview bar above the composer.
    private WidgetSpec buildReplyBar() {
        return Show.when(() -> store.replyTarget().get() != null, () -> {
            var label = Text.of(Signal.computed(() -> {
                @Nullable var ref = store.replyTarget().get();
                return ref == null ? "" : messages.replyingTo(ref.senderName(), ref.preview());
            }))
                    .maxLines(1)
                    .overflow(TextOverflow.ELLIPSIS)
                    .fontSize(11.5f)
                    .color(Signal.computed(() -> theme.get().palette().textSecondary()));
            var cancel = ChatUI.iconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                    messages.tooltipCancelReply(), store::cancelReply);
            return Box.of(Flex.inline(Flex.grow(1f, label), cancel)
                    .gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .cornerRadius(6f)
                    .padding(8f, 4f)
                    .background(Signal.computed(() -> Brush.solid(theme.get().palette().surfaceSubtle())));
        });
    }

    /// Builds the optional staged attachment thumbnail strip.
    private WidgetSpec buildAttachmentStrip() {
        return Show.when(() -> !store.pendingAttachments().get().isEmpty(), () ->
                Switch.of(store.pendingAttachments(), list -> {
                    var chips = new ArrayList<WidgetSpec>(list.size());
                    for (var att : list) {
                        var thumb = Box.of(Image.of(att.imageId(),
                                new Size(Math.max(1, att.width()), Math.max(1, att.height())))
                                .fit(ImageFit.COVER))
                                .size(40f, 40f)
                                .clipContent(true)
                                .cornerRadius(6f);
                        var name = ChatUI.text(theme, att.label(), 11.5f, 500, false).maxLines(1);
                        var remove = ChatUI.iconButton(() -> ChatIcons.Icon.CLOSE, () -> false,
                                messages.tooltipRemoveAttachment(), () -> store.removeAttachment(att.id()));
                        var chip = Box.of(Flex.inline(thumb, name, remove)
                                .gap(6f)
                                .crossAxisAlignment(CrossAxisAlignment.CENTER))
                                .cornerRadius(8f)
                                .padding(6f, 4f)
                                .borderWidth(BorderWidth.dp(1f))
                                .background(Signal.computed(() -> Brush.solid(theme.get().palette().surfaceSubtle())))
                                .borderColor(Signal.computed(() -> theme.get().palette().borderSubtle()));
                        chips.add(chip);
                    }
                    return ScrollView.horizontal(Flex.inline(chips).gap(8f));
                }));
    }

    /// Leaf spec hosting the shared chromeless {@link TextEditorWidget} with Enter-to-send and image paste hooks.
    @NotNullByDefault
    private record ComposerEditorSpec(PieceTableDocument doc, Callbacks callbacks) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var editor = new TextEditorWidget(doc).showLineNumbers(false).chromeless(true);
            callbacks.onEditorCreated().accept(editor);
            editor.onKey(EventPhase.CAPTURING, cx -> {
                var e = cx.event();
                if (e.action() != KeyAction.DOWN) return;
                int mods = e.modifiersMask();
                boolean shift = (mods & 1) != 0;
                boolean ctrlOrMeta = (mods & (2 | 8)) != 0;
                if (e.physicalKey() == PhysicalKey.ENTER && !shift && !ctrlOrMeta && !editor.hasPreedit()) {
                    callbacks.onSubmit().run();
                    cx.preventDefault();
                    cx.stopPropagation();
                } else if (e.physicalKey() == PhysicalKey.V && ctrlOrMeta && !editor.hasPreedit()) {
                    if (callbacks.onTryPasteClipboardImage().getAsBoolean()) {
                        cx.preventDefault();
                        cx.stopPropagation();
                    }
                }
            });
            return editor;
        }
    }
}
