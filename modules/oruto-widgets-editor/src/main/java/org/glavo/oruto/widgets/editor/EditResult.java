package org.glavo.oruto.widgets.editor;

import org.jetbrains.annotations.NotNullByDefault;

/// Restored revision and directional selection.
@NotNullByDefault
public record EditResult(DocumentSnapshot snapshot, int selectionStartUTF16, int selectionEndUTF16) {}
