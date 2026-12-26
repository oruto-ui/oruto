package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
/// Policy for absent translations.
@NotNullByDefault
@SuppressWarnings("exports")
public enum MissingKeyPolicy { FALLBACK_TO_BASE, ERROR }
