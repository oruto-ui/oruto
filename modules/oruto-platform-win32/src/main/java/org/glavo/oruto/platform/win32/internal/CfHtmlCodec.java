package org.glavo.oruto.platform.win32.internal;

import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.nio.charset.StandardCharsets.UTF_8;

/// Windows HTML clipboard envelopes with absolute UTF-8 byte offsets.
@NotNullByDefault
public final class CfHtmlCodec {
    /// Fixed-width ASCII header.
    private static final String HEADER = "Version:1.0\r\nStartHTML:%010d\r\nEndHTML:%010d\r\n"
            + "StartFragment:%010d\r\nEndFragment:%010d\r\n";
    /// Context before the selected fragment.
    private static final String PREFIX = "<html><body><!--StartFragment-->";
    /// Context following the selected fragment.
    private static final String SUFFIX = "<!--EndFragment--></body></html>";

    /// Static utility.
    private CfHtmlCodec() {}

    /// Encodes a fragment and a trailing NUL outside the HTML range.
    public static byte[] encode(String fragment) {
        int html = HEADER.formatted(0, 0, 0, 0).length();
        int start = html + PREFIX.length();
        int end = Math.addExact(start, fragment.getBytes(UTF_8).length);
        String header = String.format(Locale.ROOT, HEADER, html, Math.addExact(end, SUFFIX.length()), start, end);
        return (header + PREFIX + fragment + SUFFIX + '\0').getBytes(UTF_8);
    }

    /// Extracts only the declared fragment, ignoring context and allocator padding.
    public static String decode(byte[] bytes) {
        String header = new String(bytes, 0, Math.min(4096, bytes.length), US_ASCII);
        int start = offset(header, "StartFragment:");
        int end = offset(header, "EndFragment:");
        if (start < 0 || end < start || end > bytes.length) throw new IllegalArgumentException("Invalid HTML offsets");
        return new String(bytes, start, end - start, UTF_8);
    }

    /// Accepts both CRLF and LF field endings.
    private static int offset(String header, String field) {
        int start = header.indexOf(field);
        if (start < 0) throw new IllegalArgumentException("Missing " + field);
        start += field.length();
        int end = header.indexOf('\n', start);
        return Integer.parseInt(header.substring(start, end < 0 ? header.length() : end).trim());
    }
}
