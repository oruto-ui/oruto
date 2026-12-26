package org.glavo.oruto.font;

import org.jetbrains.annotations.NotNullByDefault;

/// Raw OS/2 embedding flags. Subsetting and embedding are independent checks.
@SuppressWarnings("exports")
@NotNullByDefault
public record FontEmbeddingLicense(int fsType) {
    /// No embedding level bit is set.
    public boolean isInstallable() {
        return (fsType & 15) == 0;
    }

    /// Restricted embedding.
    public boolean isRestrictedLicense() {
        return (fsType & 2) != 0;
    }

    /// Preview and print permission.
    public boolean isPreviewAndPrint() {
        return (fsType & 4) != 0;
    }

    /// Editable embedding.
    public boolean isEditable() {
        return (fsType & 8) != 0;
    }

    /// Subsetting is permitted.
    public boolean isSubsettingAllowed() {
        return (fsType & 256) == 0;
    }

    /// Only bitmaps may be embedded.
    public boolean isBitmapOnly() {
        return (fsType & 512) != 0;
    }

    /// Outline embedding is available at the indicated level.
    public boolean allowsEmbedding() {
        return !isRestrictedLicense() && !isBitmapOnly();
    }
}
