package org.glavo.oruto.widgets.editor;

import org.jetbrains.annotations.NotNullByDefault;

/// Restored revision and directional selection.
@NotNullByDefault
public record EditResult(DocumentSnapshot snapshot, int selectionStartUtf16, int selectionEndUtf16) {}
