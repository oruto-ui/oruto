package org.glavo.oruto.terminal;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// OSC 8 link and its raw optional parameter list.
@SuppressWarnings("exports")
@NotNullByDefault
public record TerminalHyperlink(int id, String uri, @Nullable String params) {}
