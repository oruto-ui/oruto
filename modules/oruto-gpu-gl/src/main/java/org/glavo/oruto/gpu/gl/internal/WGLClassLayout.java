package org.glavo.oruto.gpu.gl.internal;

import org.jetbrains.annotations.NotNullByDefault;

/// WNDCLASSEXW fields used by the hidden WGL window.
@NotNullByDefault
public record WGLClassLayout(int size, int align, int lpfnWndProcOffset, int hInstanceOffset,
                             int lpszClassNameOffset) {
    /// Returns the Windows SDK layout for the process pointer width.
    public static WGLClassLayout forPointerSize(int bytes) {
        return switch (bytes) {
            case 4 -> new WGLClassLayout(48, 4, 8, 20, 40);
            case 8 -> new WGLClassLayout(80, 8, 8, 24, 64);
            default -> throw new IllegalArgumentException("Invalid Windows pointer width");
        };
    }

    /// Some drivers signal missing extensions with small integers or all bits set.
    public boolean isMissing(long address) {
        return (address >= 0 && address <= 3) || address == -1L || (align == 4 && address == 0xffff_ffffL);
    }
}
