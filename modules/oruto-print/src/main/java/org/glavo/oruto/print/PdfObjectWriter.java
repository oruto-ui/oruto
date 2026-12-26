package org.glavo.oruto.print;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.Deflater;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Low-level PDF 1.7 binary serializer managing indirect object offsets, FlateDecode streams, xref, and trailer.
@NotNullByDefault
final class PdfObjectWriter {
    /// Standard PDF 1.7 header followed by 4 high-bit bytes identifying a binary file.
    private static final byte[] HEADER = {
            '%', 'P', 'D', 'F', '-', '1', '.', '7', '\n',
            '%', (byte) 0xe2, (byte) 0xe3, (byte) 0xcf, (byte) 0xd3, '\n'
    };
    /// UTC timestamp formatter matching PDF date syntax.
    private static final DateTimeFormatter PDF_DATE =
            DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'").withZone(ZoneOffset.UTC);

    /// Underlying output stream receiving serialized bytes.
    private final OutputStream out;
    /// Cumulative bytes written so far for exact xref offsets.
    private long position;
    /// Byte offset of indirect object {@code i} at index {@code i} (index 0 unused).
    private final List<Long> offsets = new ArrayList<>();
    /// Whether to apply FlateDecode compression to emitted streams.
    private final boolean compress;

    /// Initializes the writer and emits the PDF 1.7 binary header.
    PdfObjectWriter(OutputStream out, boolean compress) throws IOException {
        this.out = out;
        this.compress = compress;
        this.offsets.add(0L);
        writeRaw(HEADER);
    }

    /// Reserves an indirect object number whose body will be written later via {@link #writeObject}.
    int allocateObject() {
        int id = offsets.size();
        offsets.add(-1L);
        return id;
    }

    /// Writes a pre-allocated indirect object body encoded as ISO-8859-1 / ASCII.
    void writeObject(int id, String body) throws IOException {
        beginObject(id);
        writeAscii(body);
        writeAscii("\nendobj\n");
    }

    /// Allocates and immediately writes an indirect object body.
    int addObject(String body) throws IOException {
        int id = allocateObject();
        writeObject(id, body);
        return id;
    }

    /// Allocates and writes a stream object, optionally compressed with FlateDecode.
    int addStream(String dictEntries, byte[] rawBytes) throws IOException {
        int id = allocateObject();
        writeStream(id, dictEntries, rawBytes);
        return id;
    }

    /// Writes a stream object for a pre-allocated indirect object ID.
    void writeStream(int id, String dictEntries, byte[] rawBytes) throws IOException {
        byte[] payload = compress ? deflate(rawBytes) : rawBytes;
        boolean compressed = compress && payload.length < rawBytes.length;
        if (!compressed) payload = rawBytes;
        beginObject(id);
        writeAscii("<< ");
        if (!dictEntries.isEmpty()) {
            writeAscii(dictEntries);
            writeAscii(" ");
        }
        if (compressed) writeAscii("/Filter /FlateDecode ");
        writeAscii("/Length ");
        writeAscii(Integer.toString(payload.length));
        writeAscii(" >>\nstream\n");
        writeRaw(payload);
        writeAscii("\nendstream\nendobj\n");
    }

    /// Writes the cross-reference table, trailer dictionary, startxref offset, and EOF marker.
    void finish(int catalogId, @Nullable Integer infoId) throws IOException {
        long xrefOffset = position;
        int size = offsets.size();
        writeAscii("xref\n0 ");
        writeAscii(Integer.toString(size));
        writeAscii("\n0000000000 65535 f \n");
        for (int i = 1; i < size; i++) {
            long off = offsets.get(i);
            if (off < 0) throw new IllegalStateException("Unwritten PDF object " + i);
            writeAscii(String.format(Locale.ROOT, "%010d 00000 n \n", off));
        }
        writeAscii("trailer\n<< /Size ");
        writeAscii(Integer.toString(size));
        writeAscii(" /Root ");
        writeAscii(ref(catalogId));
        if (infoId != null) {
            writeAscii(" /Info ");
            writeAscii(ref(infoId));
        }
        writeAscii(" >>\nstartxref\n");
        writeAscii(Long.toString(xrefOffset));
        writeAscii("\n%%EOF\n");
        out.flush();
    }

    /// Records the exact start offset and emits {@code <id> 0 obj\n}.
    private void beginObject(int id) throws IOException {
        offsets.set(id, position);
        writeAscii(Integer.toString(id));
        writeAscii(" 0 obj\n");
    }

    /// Writes ASCII bytes directly to the stream.
    private void writeAscii(String value) throws IOException {
        writeRaw(value.getBytes(StandardCharsets.ISO_8859_1));
    }

    /// Writes raw bytes while updating the cumulative byte offset.
    private void writeRaw(byte[] bytes) throws IOException {
        out.write(bytes);
        position += bytes.length;
    }

    /// Formats an indirect object reference.
    static String ref(int id) {
        return id + " 0 R";
    }

    /// Formats a finite floating-point number cleanly without scientific notation.
    static String num(double value) {
        if (!Double.isFinite(value)) return "0";
        if (Math.abs(value) < 1e-6) return "0";
        double rounded = Math.rint(value);
        if (Math.abs(value - rounded) < 1e-6 && Math.abs(rounded) < 1e12) {
            return Long.toString((long) rounded);
        }
        String formatted = String.format(Locale.ROOT, "%.4f", value);
        int end = formatted.length();
        while (end > 0 && formatted.charAt(end - 1) == '0') end--;
        if (end > 0 && formatted.charAt(end - 1) == '.') end--;
        return end == 0 || "-".equals(formatted.substring(0, end)) ? "0" : formatted.substring(0, end);
    }

    /// Encodes an arbitrary string as a PDF literal string (ASCII) or UTF-16BE BOM hex string (Unicode).
    static String pdfString(String text) {
        boolean ascii = true;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch < 0x20 || ch > 0x7e) {
                ascii = false;
                break;
            }
        }
        if (ascii) {
            var sb = new StringBuilder(text.length() + 4);
            sb.append('(');
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                if (ch == '\\' || ch == '(' || ch == ')') sb.append('\\');
                sb.append(ch);
            }
            sb.append(')');
            return sb.toString();
        }
        byte[] utf16 = text.getBytes(StandardCharsets.UTF_16BE);
        var sb = new StringBuilder(6 + utf16.length * 2);
        sb.append("<FEFF");
        appendHex(sb, utf16);
        sb.append('>');
        return sb.toString();
    }

    /// Formats a UTC instant as a PDF date string.
    static String pdfDate(Instant instant) {
        return "(D:" + PDF_DATE.format(instant) + ")";
    }

    /// Sanitizes an arbitrary label into a valid PDF name token body (without leading slash).
    static String sanitizeName(String raw) {
        var sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')
                    || (ch >= '0' && ch <= '9') || ch == '_' || ch == '-' || ch == '+') {
                sb.append(ch);
            }
        }
        return sb.isEmpty() ? "OrutoFont" : sb.toString();
    }

    /// Appends uppercase hexadecimal representation of {@code bytes}.
    static void appendHex(StringBuilder sb, byte[] bytes) {
        char[] hex = "0123456789ABCDEF".toCharArray();
        for (byte b : bytes) {
            sb.append(hex[(b >>> 4) & 0xf]);
            sb.append(hex[b & 0xf]);
        }
    }

    /// Compresses raw bytes using zlib/FlateDecode.
    static byte[] deflate(byte[] input) {
        var deflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
        deflater.setInput(input);
        deflater.finish();
        var out = new ByteArrayOutputStream(Math.max(64, input.length / 2));
        byte[] buffer = new byte[4096];
        while (!deflater.finished()) {
            int count = deflater.deflate(buffer);
            out.write(buffer, 0, count);
        }
        deflater.end();
        return out.toByteArray();
    }
}
