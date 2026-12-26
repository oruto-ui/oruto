package org.glavo.oruto.platform.xdg.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.tray.TrayIconImage;

/// StatusNotifier network-order ARGB32.
@NotNullByDefault
public final class XdgTrayPixmap {
    /// Static conversion.
    private XdgTrayPixmap() {}
    /// Converts a detached snapshot.
    public static byte[] argb(TrayIconImage image) {
        byte[] bytes = image.rgba8Pixels();
        for (int i=0;i<bytes.length;i+=4) {
            byte a=bytes[i+3];
            System.arraycopy(bytes,i,bytes,i+1,3);
            bytes[i]=a;
        }
        return bytes;
    }
}
