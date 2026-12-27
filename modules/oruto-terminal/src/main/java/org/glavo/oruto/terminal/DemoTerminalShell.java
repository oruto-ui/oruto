package org.glavo.oruto.terminal;

import org.glavo.oruto.terminal.spi.TerminalTransport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.function.Consumer;
import java.util.function.Function;

/// A local, synchronous VT demonstration. Only built-in commands and explicitly registered
/// callbacks are executed. No process, network connection, worker or polling loop is needed.
@SuppressWarnings("exports")
@NotNullByDefault
public final class DemoTerminalShell implements TerminalTransport {
    /// Prompt boundaries allow clients to distinguish command output from user input.
    private static final String PROMPT = "\033]133;A\007\033[1;38;2;69;197;174moruto\033[0m › \033]133;B\007";
    /// Resets a terminal that was previously showing a different program.
    private static final String GREETING = "\033]2;Oruto Demo Shell\007\033]7;file:///demo\007"
            + "\033[1mOruto Demo Shell\033[0m  ·  Type \033[36mhelp\033[0m for commands.\r\n" + PROMPT;
    /// A small limit keeps a pasted line from growing without bound.
    private final byte[] line = new byte[4096];
    /// Number of UTF-8 input bytes in the current line.
    private int length;
    /// Input escape framing persists across writes, including split arrow sequences.
    private int escape;
    /// Suppresses a redundant LF after a carriage return.
    private boolean carriageReturn;
    /// Extension commands in registration order.
    private final Map<String, Function<String, String>> commands = new LinkedHashMap<>();
    /// Synchronous session sink for commands and prompts.
    private @Nullable Consumer<byte[]> output;
    /// Notification of normal shell termination.
    private @Nullable Runnable eof;
    /// Whether the shell has already terminated.
    private boolean closed;

    /// Creates a new offline shell.
    public DemoTerminalShell() {}

    /// Registers or replaces a named command. The callback takes the remaining input and returns VT text.
    public DemoTerminalShell command(String name, Function<String, String> callback) {
        if (name.isBlank() || name.chars().anyMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException("Expected a single command name");
        }
        commands.put(name, Objects.requireNonNull(callback));
        return this;
    }

    /// Delivers the initial prompt immediately and replies inline on the caller's thread.
    @Override public boolean startPush(Consumer<byte[]> output, Runnable eof) {
        if (this.output != null || closed) throw new IllegalStateException("Shell already attached or closed");
        this.output = Objects.requireNonNull(output);
        this.eof = Objects.requireNonNull(eof);
        print(GREETING);
        return true;
    }

    /// This transport produces output exclusively through [#startPush].
    @Override public int read(byte[] buffer, int offset, int length) {
        Objects.checkFromIndexSize(offset, length, buffer.length);
        return length == 0 ? 0 : -1;
    }

    /// Accepts UTF-8 input, including fragmented keys and multiline paste.
    @Override public void write(byte[] data, int offset, int count) throws IOException {
        Objects.checkFromIndexSize(offset, count, data.length);
        if (closed || output == null) throw new IOException("Shell is not active");
        for (int i = offset; i < offset + count && !closed; i++) {
            int b = Byte.toUnsignedInt(data[i]);
            if (escape != 0) {
                if (escape == 1 && (b == '[' || b == 'O')) escape = 2;
                else if (escape == 1 || b >= 0x40 && b <= 0x7e) escape = 0;
                continue;
            }
            switch (b) {
                case 27 -> escape = 1;
                case 3 -> {
                    length = 0;
                    print("^C\r\n\033]133;D;130\007" + PROMPT);
                }
                case 4 -> {
                    if (length == 0) close();
                }
                case 8, 127 -> erase();
                case 21 -> {
                    while (length > 0) erase();
                }
                case 10, 13 -> {
                    if (b != 10 || !carriageReturn) execute();
                }
                default -> {
                    if (b >= 32 && length < line.length) {
                        int start = i;
                        while (i + 1 < offset + count && length + i - start + 1 < line.length
                                && Byte.toUnsignedInt(data[i + 1]) >= 32 && data[i + 1] != 127) i++;
                        int size = i - start + 1;
                        System.arraycopy(data, start, line, length, size);
                        length += size;
                        output.accept(Arrays.copyOfRange(data, start, i + 1));
                    }
                }
            }
            carriageReturn = b == 13;
        }
    }

    /// Removes the last UTF-8 scalar, skipping continuation bytes.
    private void erase() {
        if (length == 0) return;
        do length--; while (length > 0 && (line[length] & 0xc0) == 0x80);
        print("\b \b");
    }

    /// Sends a command response with OSC 133 execution boundaries and exit status.
    private void execute() {
        var text = new String(line, 0, length, StandardCharsets.UTF_8).strip();
        length = 0;
        print("\r\n\033]133;C\007");
        int split = text.indexOf(' ');
        var name = split < 0 ? text : text.substring(0, split);
        var args = split < 0 ? "" : text.substring(split + 1).stripLeading();
        int status = 0;
        @Nullable var custom = commands.get(name);
        if (custom != null) {
            print(custom.apply(args).replace("\r\n", "\n").replace("\n", "\r\n") + "\r\n");
        } else {
            switch (name) {
                case "" -> {}
                case "help" -> print("colors  styles  links  progress [0..100]  chart  clear  echo  exit\r\n"
                        + (commands.isEmpty() ? "" : String.join("  ", commands.keySet()) + "\r\n"));
                case "echo" -> print(args + "\r\n");
                case "clear" -> print("\033[2J\033[H\033]9;4;0;0\007");
                case "colors" -> colors();
                case "styles" -> print("\033[1mBold\033[0m  \033[3mItalic\033[0m  \033[9mDeleted\033[0m\r\n"
                        + "value = \033[4:3;58:2::255:92:115mundefined\033[0m  \033[91merror\033[0m\r\n"
                        + "\033[4:2mDouble\033[0m  \033[4:4mDotted\033[0m  \033[4:5mDashed\033[0m\r\n");
                case "links" -> print("Ctrl/Cmd + click: \033]8;;https://github.com/oruto-ui/oruto\007"
                        + "\033[4;36mOruto\033[0m\033]8;;\007\r\n");
                case "progress" -> {
                    int percent = 64;
                    try {
                        if (!args.isEmpty()) percent = Integer.parseInt(args);
                    } catch (NumberFormatException ignored) {
                        percent = -1;
                    }
                    if (percent < 0 || percent > 100) {
                        status = 2;
                        print("Usage: progress [0..100]\r\n");
                    } else {
                        print("\033]9;4;1;" + percent + "\007Progress " + percent + "%\r\n");
                    }
                }
                case "chart" -> print("┌────────────────────────┐\r\n"
                        + "│ CPU  \033[36m▁▂▃▅▇█▆▄▃▁▂▄▅▇▅▃\033[0m  │\r\n"
                        + "│ RAM  \033[35m▂▃▃▅▆▆▅▅▆▆▄▃▃▃▄▅\033[0m  │\r\n"
                        + "└────────────────────────┘\r\n");
                case "exit" -> {
                    print("\033]133;D;0\007");
                    close();
                    return;
                }
                default -> {
                    status = 127;
                    print("\033[91mUnknown command: " + name + "\033[0m\r\n");
                }
            }
        }
        print("\033]133;D;" + status + "\007" + PROMPT);
    }

    /// Demonstrates all sixteen ANSI swatches and a truecolor gradient.
    private void colors() {
        var palette = new StringBuilder();
        for (int i = 0; i < 16; i++) palette.append("\033[48;5;").append(i).append("m  ");
        palette.append("\033[0m\r\n");
        for (int i = 0; i < 32; i++) {
            palette.append("\033[48;2;").append(30 + 7 * i).append(";128;").append(245 - 6 * i).append("m ");
        }
        print(palette.append("\033[0m\r\n").toString());
    }

    /// Sends an entire VT response to the attached parser.
    private void print(String text) {
        Objects.requireNonNull(output).accept(text.getBytes(StandardCharsets.UTF_8));
    }

    /// Narrow screens wrap at the emulator's margins.
    @Override public void resize(int columns, int rows) {}

    /// Remains active until exit or close.
    @Override public boolean isAlive() { return !closed; }

    /// Successful termination after exit or close.
    @Override public OptionalInt exitCode() { return closed ? OptionalInt.of(0) : OptionalInt.empty(); }

    /// Releases the synchronous sinks once, including on an explicit exit command.
    @Override public void close() {
        if (closed) return;
        closed = true;
        @Nullable var end = eof;
        output = null;
        eof = null;
        if (end != null) end.run();
    }
}
