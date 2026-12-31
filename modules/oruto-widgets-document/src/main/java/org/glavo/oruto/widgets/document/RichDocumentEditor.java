package org.glavo.oruto.widgets.document;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link RichDocumentEditorWidget}.
@NotNullByDefault
public final class RichDocumentEditor extends AbstractWidgetSpec<RichDocumentEditor> {
    /// Bound imperative controller.
    private final RichDocumentEditorController controller;
    /// Optional reactive read-only signal.
    private final @Nullable ReadableBooleanSignal readOnlySignal;
    /// Static read-only value when {@link #readOnlySignal} is null.
    private final boolean readOnly;
    /// Placeholder text shown when document is empty.
    private final String placeholder;
    /// Maximum readable measure in logical px.
    private final float contentMaxWidth;
    /// Horizontal outer viewport padding.
    private final float paddingInline;
    /// Vertical outer viewport padding.
    private final float paddingBlock;
    /// Optional PNG paste converter.
    private final @Nullable Function<byte[], @Nullable ImageResourceId> imagePasteHandler;
    /// Optional link click listener.
    private final @Nullable Consumer<String> onLinkClick;
    /// Optional diagnostic underline provider.
    private final @Nullable Function<DocumentBlock, List<DiagnosticUnderline>> spellCheckProvider;

    /// Full immutable constructor.
    private RichDocumentEditor(
            WidgetModifiers modifiers,
            RichDocumentEditorController controller,
            @Nullable ReadableBooleanSignal readOnlySignal,
            boolean readOnly,
            String placeholder,
            float contentMaxWidth,
            float paddingInline,
            float paddingBlock,
            @Nullable Function<byte[], @Nullable ImageResourceId> imagePasteHandler,
            @Nullable Consumer<String> onLinkClick,
            @Nullable Function<DocumentBlock, List<DiagnosticUnderline>> spellCheckProvider) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
        this.readOnlySignal = readOnlySignal;
        this.readOnly = readOnly;
        this.placeholder = Objects.requireNonNull(placeholder, "placeholder");
        this.contentMaxWidth = contentMaxWidth;
        this.paddingInline = paddingInline;
        this.paddingBlock = paddingBlock;
        this.imagePasteHandler = imagePasteHandler;
        this.onLinkClick = onLinkClick;
        this.spellCheckProvider = spellCheckProvider;
    }

    /// Creates a rich document editor bound to {@code controller}.
    public static RichDocumentEditor of(RichDocumentEditorController controller) {
        return new RichDocumentEditor(WidgetModifiers.EMPTY, controller, null, false, "",
                816f, 32f, 24f, null, null, null);
    }

    @Override protected RichDocumentEditor withModifiers(WidgetModifiers next) {
        return new RichDocumentEditor(next, controller, readOnlySignal, readOnly, placeholder,
                contentMaxWidth, paddingInline, paddingBlock, imagePasteHandler, onLinkClick, spellCheckProvider);
    }

    /// Returns a copy with static read-only mode.
    public RichDocumentEditor readOnly(boolean value) {
        return new RichDocumentEditor(modifiers, controller, null, value, placeholder,
                contentMaxWidth, paddingInline, paddingBlock, imagePasteHandler, onLinkClick, spellCheckProvider);
    }

    /// Returns a copy with reactive read-only mode.
    public RichDocumentEditor readOnly(ReadableBooleanSignal signal) {
        return new RichDocumentEditor(modifiers, controller, Objects.requireNonNull(signal), false, placeholder,
                contentMaxWidth, paddingInline, paddingBlock, imagePasteHandler, onLinkClick, spellCheckProvider);
    }

    /// Returns a copy with placeholder text.
    public RichDocumentEditor placeholder(String text) {
        return new RichDocumentEditor(modifiers, controller, readOnlySignal, readOnly, text,
                contentMaxWidth, paddingInline, paddingBlock, imagePasteHandler, onLinkClick, spellCheckProvider);
    }

    /// Returns a copy with maximum readable measure ({@code Float.POSITIVE_INFINITY} for full-bleed).
    public RichDocumentEditor contentMaxWidth(float width) {
        return new RichDocumentEditor(modifiers, controller, readOnlySignal, readOnly, placeholder,
                width, paddingInline, paddingBlock, imagePasteHandler, onLinkClick, spellCheckProvider);
    }

    /// Returns a copy with outer inline and block viewport padding.
    public RichDocumentEditor contentPadding(float inline, float block) {
        return new RichDocumentEditor(modifiers, controller, readOnlySignal, readOnly, placeholder,
                contentMaxWidth, inline, block, imagePasteHandler, onLinkClick, spellCheckProvider);
    }

    /// Returns a copy installing an image paste converter.
    public RichDocumentEditor imagePasteHandler(
            @Nullable Function<byte[], @Nullable ImageResourceId> handler) {
        return new RichDocumentEditor(modifiers, controller, readOnlySignal, readOnly, placeholder,
                contentMaxWidth, paddingInline, paddingBlock, handler, onLinkClick, spellCheckProvider);
    }

    /// Returns a copy installing a hyperlink click listener.
    public RichDocumentEditor onLinkClick(@Nullable Consumer<String> listener) {
        return new RichDocumentEditor(modifiers, controller, readOnlySignal, readOnly, placeholder,
                contentMaxWidth, paddingInline, paddingBlock, imagePasteHandler, listener, spellCheckProvider);
    }

    /// Returns a copy installing a diagnostic/spellcheck underline overlay hook.
    public RichDocumentEditor spellCheckOverlay(
            @Nullable Function<DocumentBlock, List<DiagnosticUnderline>> provider) {
        return new RichDocumentEditor(modifiers, controller, readOnlySignal, readOnly, placeholder,
                contentMaxWidth, paddingInline, paddingBlock, imagePasteHandler, onLinkClick, provider);
    }

    @Override protected Widget createWidget() {
        var w = new RichDocumentEditorWidget(controller)
                .placeholder(placeholder)
                .contentMaxWidth(contentMaxWidth)
                .contentPadding(paddingInline, paddingBlock)
                .imagePasteHandler(imagePasteHandler)
                .onLinkClick(onLinkClick)
                .spellCheckOverlay(spellCheckProvider);
        if (readOnlySignal != null) w.readOnly(readOnlySignal);
        else w.readOnly(readOnly);
        return w;
    }
}
