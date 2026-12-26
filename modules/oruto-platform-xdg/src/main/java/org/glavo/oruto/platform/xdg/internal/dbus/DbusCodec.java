package org.glavo.oruto.platform.xdg.internal.dbus;

import org.jetbrains.annotations.*;

import java.io.EOFException;
import java.io.IOException;
import java.nio.*;
import java.nio.channels.SocketChannel;
import java.nio.charset.CharacterCodingException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.glavo.oruto.platform.xdg.internal.dbus.DbusValue.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/// D-Bus version 1 framing with alignment relative to the start of each message.
@NotNullByDefault
public final class DbusCodec {
    /// Maximum total wire size.
    private static final int LIMIT = 128 << 20;
    /// Message-local storage.
    private ByteBuffer data;

    /// Starts at the fixed header.
    private DbusCodec(ByteBuffer data) { this.data = data; }

    /// Encodes a complete message.
    public static byte[] encode(DbusMessage message, ByteOrder order) {
        var codec = new DbusCodec(ByteBuffer.allocate(512).order(order));
        codec.header(message);
        return java.util.Arrays.copyOf(codec.data.array(), codec.data.position());
    }

    /// Rejects trailing bytes, incomplete messages and malformed lengths.
    public static DbusMessage decode(byte[] bytes) {
        try {
            var buffer = ByteBuffer.wrap(bytes);
            if (length(buffer) != bytes.length) throw invalid();
            return new DbusCodec(buffer).message();
        } catch (BufferUnderflowException | IndexOutOfBoundsException | ClassCastException e) {
            throw new IllegalArgumentException("Malformed D-Bus frame", e);
        }
    }

    /// Reads exactly one message without acquiring the channel blocking lock.
    public static DbusMessage read(SocketChannel channel) throws IOException {
        var header = ByteBuffer.allocate(16);
        receive(channel, header);
        var buffer = ByteBuffer.allocate(length(header)).put(header.array());
        receive(channel, buffer);
        return decode(buffer.array());
    }

    /// Waits until every requested byte arrives.
    private static void receive(SocketChannel channel, ByteBuffer buffer) throws IOException {
        while (buffer.hasRemaining()) if (channel.read(buffer) < 0) throw new EOFException();
    }

    /// Bounds allocations before reading the variable-size fields.
    private static int length(ByteBuffer header) {
        if (header.limit() < 16 || header.get(3) != 1) throw invalid();
        header.order(switch (header.get(0)) {
            case 'l' -> ByteOrder.LITTLE_ENDIAN;
            case 'B' -> ByteOrder.BIG_ENDIAN;
            default -> throw invalid();
        });
        int fields = header.getInt(12), body = header.getInt(4);
        if (fields < 0 || fields > LIMIT / 2 || body < 0 || body > LIMIT) throw invalid();
        int length = 16 + ((fields + 7) & ~7) + body;
        if (length > LIMIT) throw invalid();
        return length;
    }

    /// Reports invalid framing or unsupported wire types.
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("Invalid D-Bus encoding"); }

    /// Grows the output without changing byte order or cursor.
    private void reserve(int bytes) {
        if (bytes > LIMIT - data.position()) throw invalid();
        if (bytes <= data.remaining()) return;
        data = ByteBuffer.allocate(Math.min(LIMIT, Math.max(data.capacity() * 2, data.position() + bytes)))
                .order(data.order()).put(data.flip());
    }

    /// Writes header fields in numeric order and patches the payload length.
    private void header(DbusMessage m) {
        data.put((byte) (data.order() == ByteOrder.LITTLE_ENDIAN ? 'l' : 'B'))
                .put((byte) m.type()).put((byte) m.flags()).put((byte) 1).putInt(0).putInt(m.serial());
        var fields = new ArrayList<DbusValue>();
        if (!m.path().isEmpty()) fields.add(struct(y(1), v(o(m.path()))));
        if (!m.iface().isEmpty()) fields.add(struct(y(2), v(s(m.iface()))));
        if (!m.member().isEmpty()) fields.add(struct(y(3), v(s(m.member()))));
        if (!m.errorName().isEmpty()) fields.add(struct(y(4), v(s(m.errorName()))));
        if (m.replySerial() != 0) fields.add(struct(y(5), v(u(m.replySerial()))));
        if (!m.destination().isEmpty()) fields.add(struct(y(6), v(s(m.destination()))));
        if (!m.sender().isEmpty()) fields.add(struct(y(7), v(s(m.sender()))));
        StringBuilder body = new StringBuilder();
        for (var value : m.body()) body.append(value.signature());
        if (!body.isEmpty()) fields.add(struct(y(8), v(g(body.toString()))));
        write(array("(yv)", fields));
        pad('(');
        int start = data.position();
        for (var value : m.body()) write(value);
        data.putInt(4, data.position() - start);
    }

    /// Padding required before the next value.
    private int padding(char kind) {
        int alignment = switch (kind) {
            case 'y', 'g', 'v' -> 1;
            case 'n', 'q' -> 2;
            case 'a', 's', 'o', 'i', 'u', 'b' -> 4;
            case '(', '{', 'x', 't', 'd' -> 8;
            default -> throw invalid();
        };
        return -data.position() & (alignment - 1);
    }

    /// Emits zero padding and reserves room for a scalar.
    private void pad(char kind) {
        reserve(16);
        for (int n = padding(kind); n > 0; n--) data.put((byte) 0);
    }

    /// Encodes one scalar or container.
    private void write(DbusValue value) {
        char kind = value.signature().charAt(0);
        pad(kind);
        switch (kind) {
            case 'y' -> data.put(value.number().byteValue());
            case 'n', 'q' -> data.putShort(value.number().shortValue());
            case 'b' -> data.putInt(value.bool() ? 1 : 0);
            case 'i', 'u' -> data.putInt(value.number().intValue());
            case 'x', 't' -> data.putLong(value.number().longValue());
            case 'd' -> data.putDouble(value.number().doubleValue());
            case 'g', 'o', 's' -> {
                byte[] bytes = value.text().getBytes(UTF_8);
                if (value.text().indexOf(0) >= 0 || kind == 'g' && bytes.length > 255) throw invalid();
                reserve(bytes.length + 5);
                if (kind == 'g') data.put((byte) bytes.length);
                else data.putInt(bytes.length);
                data.put(bytes).put((byte) 0);
            }
            case 'v' -> {
                write(g(value.unwrap().signature()));
                write(value.unwrap());
            }
            case 'a' -> {
                int lengthPosition = data.position();
                data.putInt(0);
                pad(value.signature().charAt(1));
                int start = data.position();
                for (var child : value.items()) write(child);
                int size = data.position() - start;
                if (size > LIMIT / 2) throw invalid();
                data.putInt(lengthPosition, size);
            }
            case '(', '{' -> value.items().forEach(this::write);
            default -> throw invalid();
        }
    }

    /// Reads optional header fields and exactly the declared body types.
    private DbusMessage message() {
        data.position(12);
        var fields = new HashMap<Integer, DbusValue>();
        for (var field : read("a(yv)", 0).items()) {
            int index = field.items().getFirst().number().intValue();
            if (index == 0 || fields.put(index, field.items().getLast().unwrap()) != null) throw invalid();
        }
        align('(');
        String signature = fields.getOrDefault(8, g("")).text();
        List<DbusValue> values = fields(signature, 0);
        if (data.hasRemaining()) throw invalid();
        return new DbusMessage(data.get(1), data.get(2), data.getInt(8),
                fields.getOrDefault(5, u(0)).number().intValue(),
                fields.getOrDefault(7, s("")).text(), fields.getOrDefault(6, s("")).text(),
                fields.getOrDefault(1, o("")).text(), fields.getOrDefault(2, s("")).text(),
                fields.getOrDefault(3, s("")).text(), fields.getOrDefault(4, s("")).text(), values);
    }

    /// Requires zero alignment bytes.
    private void align(char kind) {
        for (int n = padding(kind); n > 0; n--) if (data.get() != 0) throw invalid();
    }

    /// Returns the exclusive end of one complete type in a signature.
    private static int end(String sig, int start, int depth) {
        if (depth > 64 || start >= sig.length()) throw invalid();
        int p = start;
        char c = sig.charAt(p++);
        if (c == 'a') return end(sig, p, depth + 1);
        if (c == '(' || c == '{') {
            if (c == '{' && (start == 0 || sig.charAt(start - 1) != 'a' || "ybnqiuxtdsog".indexOf(sig.charAt(p)) < 0)) throw invalid();
            int count = 0;
            while (sig.charAt(p) != (c == '(' ? ')' : '}')) {
                p = end(sig, p, depth + 1);
                count++;
            }
            if (count == 0 || c == '{' && count != 2) throw invalid();
            return p + 1;
        }
        if ("ybnqiuxtdsogv".indexOf(c) < 0) throw invalid();
        return p;
    }

    /// Reads a sequence of complete values.
    private List<DbusValue> fields(String sig, int depth) {
        var values = new ArrayList<DbusValue>();
        for (int p = 0; p < sig.length();) {
            int next = end(sig, p, depth);
            values.add(read(sig.substring(p, next), depth));
            p = next;
        }
        return values;
    }

    /// Decodes a length-prefixed, NUL-terminated UTF-8 string.
    private String string(int length) {
        if (length < 0 || length >= data.remaining()) throw invalid();
        try {
            String value = UTF_8.newDecoder().decode(data.slice(data.position(), length)).toString();
            data.position(data.position() + length);
            if (data.get() != 0 || value.indexOf(0) >= 0) throw invalid();
            return value;
        } catch (CharacterCodingException e) {
            throw invalid();
        }
    }

    /// Enforces both static signature depth and dynamic variant nesting.
    private DbusValue read(String sig, int depth) {
        if (depth > 64) throw invalid();
        char kind = sig.charAt(0);
        align(kind);
        return switch (kind) {
            case 'y' -> y(data.get());
            case 'n' -> n(data.getShort());
            case 'q' -> q(Short.toUnsignedInt(data.getShort()));
            case 'b' -> switch (data.getInt()) {
                case 0 -> b(false);
                case 1 -> b(true);
                default -> throw invalid();
            };
            case 'i' -> i(data.getInt());
            case 'u' -> u(data.getInt());
            case 'x' -> x(data.getLong());
            case 't' -> t(data.getLong());
            case 'd' -> d(data.getDouble());
            case 's' -> s(string(data.getInt()));
            case 'o' -> o(string(data.getInt()));
            case 'g' -> g(string(Byte.toUnsignedInt(data.get())));
            case 'v' -> {
                String type = read("g", depth + 1).text();
                if (end(type, 0, 0) != type.length()) throw invalid();
                yield v(read(type, depth + 1));
            }
            case 'a' -> {
                int size = data.getInt();
                align(sig.charAt(1));
                if (size < 0 || size > LIMIT / 2 || size > data.remaining()) throw invalid();
                int limit = data.limit();
                data.limit(data.position() + size);
                var children = new ArrayList<DbusValue>();
                String element = sig.substring(1);
                while (data.hasRemaining()) children.add(read(element, depth + 1));
                data.limit(limit);
                yield array(element, children);
            }
            case '(', '{' -> new Group(sig, fields(sig.substring(1, sig.length() - 1), depth + 1));
            default -> throw invalid();
        };
    }
}
