package org.glavo.oruto.widgets.document;

import java.nio.charset.StandardCharsets;
import java.util.function.Function;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.widgets.document.codec.DocumentHTMLCodec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Package-private lazy HTML, plain-text, and PNG image clipboard helper for {@link RichDocumentEditorWidget}.
@NotNullByDefault
final class RichDocumentClipboard {
    /// Utility holder only.
    private RichDocumentClipboard() {}

    /// Copies the active selection to the host clipboard as lazy HTML and plain text.
    static boolean copy(RichDocumentEditorWidget editor) {
        if (!editor.environment().containsLocal(Environment.CLIPBOARD)) return false;
        var doc = editor.controller().document().peek();
        var sel = editor.controller().selection().peek().clampTo(doc);
        if (sel.isCollapsed()) return false;
        var transfer = DataTransfer.builder()
                .putLazy(DataTransfer.TEXT_HTML,
                        () -> DocumentHTMLCodec.encodeSelection(doc, sel).getBytes(StandardCharsets.UTF_8))
                .putLazy(DataTransfer.TEXT_PLAIN,
                        () -> doc.extractPlainText(sel).getBytes(StandardCharsets.UTF_8))
                .build();
        editor.environment().get(Environment.CLIPBOARD).write(transfer);
        return true;
    }

    /// Cuts the active selection to the host clipboard and removes it from the document.
    static boolean cut(RichDocumentEditorWidget editor, boolean editingBlocked) {
        if (editingBlocked) return false;
        boolean copied = copy(editor);
        if (copied) {
            editor.controller().session().deleteSelection();
        }
        return copied;
    }

    /// Pastes rich HTML, optional PNG image, or plain text from the host clipboard.
    static boolean paste(RichDocumentEditorWidget editor, boolean plainTextOnly, boolean editingBlocked,
                         @Nullable Function<byte[], @Nullable ImageResourceId> imagePasteHandler) {
        if (editingBlocked || !editor.environment().containsLocal(Environment.CLIPBOARD)) return false;
        var future = editor.environment().get(Environment.CLIPBOARD).readAsync();
        if (future.isDone()) {
            return applyClipboardData(editor, future.getNow(DataTransfer.empty()), plainTextOnly, imagePasteHandler);
        }
        var guard = editor.mountGuard();
        future.thenAcceptAsync(data -> {
            if (guard.isAlive() && !editor.isEditingBlocked()) {
                applyClipboardData(editor, data, plainTextOnly, imagePasteHandler);
            }
        }, editor.environment().get(Environment.UI_EXECUTOR));
        return true;
    }

    /// Applies decoded clipboard data to the active session.
    private static boolean applyClipboardData(
            RichDocumentEditorWidget editor,
            DataTransfer data,
            boolean plainTextOnly,
            @Nullable Function<byte[], @Nullable ImageResourceId> imagePasteHandler
    ) {
        if (!plainTextOnly && imagePasteHandler != null && data.hasMime(DataTransfer.IMAGE_PNG)) {
            byte @Nullable [] png = data.getBytes(DataTransfer.IMAGE_PNG);
            if (png != null) {
                @Nullable var imageId = imagePasteHandler.apply(png);
                if (imageId != null) {
                    var block = new DocumentBlock.ImageBlock(DocumentNodeId.next(), imageId,
                            320f, 200f, null, DocumentBlock.ImageBlockAlign.INLINE_CENTER);
                    editor.controller().session().apply(tx -> tx.insertImageBlock(block));
                    return true;
                }
            }
        }
        if (!plainTextOnly && data.hasMime(DataTransfer.TEXT_HTML)) {
            @Nullable String html = data.getHTML();
            if (html != null && !html.isBlank()) {
                var fragment = DocumentHTMLCodec.decodeFragment(html);
                editor.controller().session().apply(tx -> tx.insertFragment(fragment));
                return true;
            }
        }
        @Nullable String text = data.getText();
        if (text != null && !text.isEmpty()) {
            if (plainTextOnly) {
                editor.controller().session().apply(tx -> tx.deleteSelection()
                        .setSelection(editor.controller().session().selection().peek()
                                .clampTo(editor.controller().document().peek())
                                .withStoredMarks(TextMarkStyle.DEFAULT))
                        .insertText(text)
                        .label("Paste Plain Text")
                        .mergeId(-1));
            } else {
                editor.controller().session().insertText(text);
            }
            return true;
        }
        return false;
    }
}
