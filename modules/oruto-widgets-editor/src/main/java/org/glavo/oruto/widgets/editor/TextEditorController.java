package org.glavo.oruto.widgets.editor;

import java.util.Objects;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Formal imperative controller for a single mounted {@link TextEditorWidget}.
@NotNullByDefault
public final class TextEditorController {
    /// Transactional single-owner attachment manager.
    private final ControllerAttachment<TextEditorWidget> attachment =
            new ControllerAttachment<>("TextEditorController");

    /// Creates a detached editor controller.
    public TextEditorController() {}

    /// Attaches a mounted editor owner and returns its mount generation.
    public MountId attach(Widget owner, TextEditorWidget editor) {
        attachment.attach(Objects.requireNonNull(owner, "owner"), Objects.requireNonNull(editor, "editor"));
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and captured mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Returns the first selected UTF-16 offset, or {@code fallback} when detached.
    public int selectionStartUTF16(int fallback) {
        @Nullable TextEditorWidget editor = attachment.target();
        return editor != null && editor.isMounted() ? editor.selectionStartUTF16() : fallback;
    }

    /// Returns the exclusive selected UTF-16 offset, or {@code fallback} when detached.
    public int selectionEndUTF16(int fallback) {
        @Nullable TextEditorWidget editor = attachment.target();
        return editor != null && editor.isMounted() ? editor.selectionEndUTF16() : fallback;
    }

    /// Moves or extends the selection on the attached editor when mounted.
    public void select(int anchorUTF16, int caretUTF16) {
        attachment.checkThread();
        @Nullable TextEditorWidget editor = attachment.target();
        if (editor != null && editor.isMounted()) {
            editor.select(anchorUTF16, caretUTF16);
        }
    }

    /// Moves keyboard focus to the attached editor when mounted.
    public void requestFocus() {
        attachment.checkThread();
        @Nullable TextEditorWidget editor = attachment.target();
        if (editor != null && editor.isMounted()) {
            editor.focusManager().requestFocus(new FocusTarget(editor), FocusOrigin.PROGRAMMATIC);
        }
    }

    /// Reports whether the attached editor currently holds an uncommitted IME preedit.
    public boolean hasPreedit() {
        @Nullable TextEditorWidget editor = attachment.target();
        return editor != null && editor.isMounted() && editor.hasPreedit();
    }

    /// Reports whether a live editor is attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
