package org.glavo.oruto.widgets.editor;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Synchronizes committed edits without echoing external resets or preedit changes.
@NotNullByDefault
final class DocumentBinding {
    /// Document shared with the mounted editor.
    private final PieceTableDocument document;
    /// Last committed revision delivered to the field.
    private long revision;
    /// Suppresses user callbacks during an external reset.
    private boolean resetting;
    /// Source value superseded by a local edit before the next post-commit flush.
    private @Nullable String superseded;

    /// Observes document revisions until the owning mount is disposed.
    DocumentBinding(EffectScope scope, PieceTableDocument document, @Nullable ReadableSignal<String> source,
                    Consumer<String> change, IntConsumer lengthChanged) {
        this.document = document;
        revision = document.snapshot().editRevision();
        scope.onDispose(document.onChange(() -> {
            var snapshot = document.snapshot();
            if (revision == snapshot.editRevision()) return;
            revision = snapshot.editRevision();
            lengthChanged.accept(snapshot.length());
            if (!resetting) {
                superseded = source == null ? null : source.peek();
                change.accept(snapshot.fullText());
                if (source != null && !source.peek().equals(superseded)) superseded = null;
            }
        }));
    }

    /// Applies the latest external value unless the user has since edited the document.
    void synchronize(ReadableSignal<String> source) {
        String value = source.get();
        Signal.untracked(() -> apply(value));
    }

    /// Avoid tracking other signals read by document listeners during reset.
    private void apply(String value) {
        boolean stale = value.equals(superseded);
        superseded = null;
        if (stale || value.equals(document.snapshot().fullText())) return;
        resetting = true;
        try {
            document.resetContent(value);
        } finally {
            resetting = false;
        }
    }
}
