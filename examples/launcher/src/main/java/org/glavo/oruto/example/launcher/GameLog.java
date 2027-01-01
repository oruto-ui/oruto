package org.glavo.oruto.example.launcher;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.stream.Collectors;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.terminal.ANSILogTransport;
import org.glavo.oruto.terminal.TerminalSession;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;

/// Bounded, replayable ANSI output for one simulated client.
@NotNullByDefault
final class GameLog implements AutoCloseable {
    /// Shared instance and runtime settings.
    private final LauncherStore store;
    /// Push-only transport, with no shell or subprocess.
    private final ANSILogTransport transport = new ANSILogTransport();
    /// Borrowed by the terminal widget.
    final TerminalSession session = new TerminalSession(transport);
    /// Active crash signature.
    final Signal<String> failure = Signal.of("");
    /// Renderer override for subsequent launches.
    final Signal<Boolean> compatibility = Signal.of(false);
    /// Text search.
    final Signal<String> search = Signal.of("");
    /// Selected minimum view subset, or all levels.
    final Signal<String> level = Signal.of("*");
    /// Freeze the viewport without dropping output.
    final Signal<Boolean> paused = Signal.of(false);
    /// Retained lines for replay after filtering.
    private final ArrayDeque<Line> history = new ArrayDeque<>();
    /// Virtual uptime of the running game.
    private double uptime;
    /// Last published telemetry second.
    private int emitted;
    /// Stable log clock.
    private int sequence;

    /// A color-independent line for searching and copying.
    @NotNullByDefault
    private record Line(String level, String text) {
        /// Formats the line for the terminal emulator.
        String ansi() {
            String code = switch (level) {
                case "WARN" -> "33";
                case "ERROR" -> "1;31";
                default -> "36";
            };
            return "\033[" + code + "m" + text + "\033[0m\r\n";
        }
    }

    /// No visible cursor is needed on a read-only stream.
    GameLog(LauncherStore store) {
        this.store = store;
        transport.append("\033[?25l");
    }

    /// Starts a new run with effective JVM options.
    void begin() {
        failure.set("");
        uptime = 0;
        emitted = 0;
        var game = store.instance();
        log("INFO", store.messages().verifyLog() + " · " + game.name() + " · " + game.badge());
    }

    /// Emits all crossed milestones even when reduced motion skips frames.
    void milestones(double before, double after) {
        var m = store.messages();
        if (before < 1 && after >= 1) log("INFO", m.librariesLog());
        if (before < 2 && after >= 2) {
            var config = store.instance().config();
            var prefs = store.settings.peek();
            String java = config.javaPath().isBlank() ? prefs.selectedJavaPath() : config.javaPath();
            String args = config.jvmArgs().isBlank() ? prefs.jvmArgs() : config.jvmArgs();
            log("INFO", m.runtimeLog() + " · " + java + " -Xmx" + store.memoryMB() + "M " + args);
            log("INFO", store.directory() + " · " + config.windowWidth() + "×" + config.windowHeight()
                    + (config.fullscreen() ? " " + m.fullscreen() : "") + (compatibility.peek() ? " · " + m.compat() : " · OpenGL"));
        }
        if (before < 3 && after >= 3) {
            long enabled = store.library.current().mods().peek().stream().filter(ModEntry::enabled).count();
            log("INFO", m.modsLog() + " · " + enabled);
            log("INFO", m.readyLog() + " · " + store.account().name());
        }
    }

    /// Emits one bounded-rate sample per virtual second.
    void step(double deltaSeconds) {
        if (store.launchPhase.peek() != LaunchPhase.RUNNING) return;
        uptime += deltaSeconds;
        while (emitted < (int) uptime) {
            emitted++;
            if (emitted % 7 == 0) log("WARN", store.messages().warningLog() + " · 87 ms");
            else log("INFO", (94 + emitted * 7 % 43) + " FPS · " + store.messages().chunkLog() + " " + emitted * 12);
        }
    }

    /// Records a clean stop.
    void stopped() {
        log("INFO", store.messages().stopLog());
        failure.set("");
    }

    /// Adds a line to the bounded history and optionally the viewport.
    private void log(String severity, String message) {
        String time = LocalTime.of(19, 42).plusSeconds(sequence++).format(DateTimeFormatter.ISO_LOCAL_TIME);
        var line = new Line(severity, "[" + time + "] [main/" + severity + "] " + message);
        history.addLast(line);
        if (history.size() > 500) history.removeFirst();
        if (!paused.peek() && matches(line)) transport.append(line.ansi());
    }

    /// Applies both active filters.
    private boolean matches(Line line) {
        return (level.peek().equals("*") || level.peek().equals(line.level()))
                && line.text().toLowerCase(Locale.ROOT).contains(search.peek().toLowerCase(Locale.ROOT));
    }

    /// Plain filtered output for the clipboard.
    String text() {
        return history.stream().filter(this::matches).map(Line::text).collect(Collectors.joining("\n"));
    }

    /// Replays the visible subset and clears stale scrollback.
    void replay() {
        var buffer = new StringBuilder("\033[3J\033[2J\033[H");
        history.stream().filter(this::matches).forEach(line -> buffer.append(line.ansi()));
        transport.append(buffer.toString());
    }

    /// Forgets retained output.
    void clear() {
        history.clear();
        replay();
    }

    /// Simulates a known failure and ends the running clock.
    void crash(CrashScenario scenario) {
        String error = switch (scenario) {
            case OUT_OF_MEMORY -> "java.lang.OutOfMemoryError: Java heap space";
            case MISSING_DEPENDENCY -> "MissingDependencyException: ShaderBridge requires Render API";
            case OPENGL_CONTEXT -> "GraphicsException: OpenGL context creation failed";
        };
        store.launchPhase.set(LaunchPhase.CRASHED);
        log("ERROR", error);
        log("ERROR", "    at demo.client.RenderLoop.start(RenderLoop.java:87)");
        failure.set(error);
    }

    /// Identifies the cause from the diagnostic signature.
    CrashDiagnosis diagnose(String error) {
        var m = store.messages();
        if (error.contains("OutOfMemoryError")) {
            return new CrashDiagnosis(m.memoryError(), m.memoryCause(), "-Xmx", m.raise(), CrashScenario.OUT_OF_MEMORY);
        }
        if (error.contains("ShaderBridge")) {
            return new CrashDiagnosis(m.dependencyError(), m.dependencyCause(), "ShaderBridge", m.disableBridge(),
                    CrashScenario.MISSING_DEPENDENCY);
        }
        if (error.contains("OpenGL")) {
            return new CrashDiagnosis(m.gpuError(), m.gpuCause(), "OpenGL", m.compat(), CrashScenario.OPENGL_CONTEXT);
        }
        throw new IllegalArgumentException(error);
    }

    /// Applies a repair to the actual launch target and restarts it.
    void fix() {
        var game = store.instance();
        switch (diagnose(failure.peek()).fixActionId()) {
            case OUT_OF_MEMORY -> {
                var c = game.config();
                store.updateSettings(d -> {
                    d.memoryMB = Math.max(4096, d.memoryMB);
                    d.autoMemory = false;
                });
                if (c.memoryMB() > 0) store.library.update(game, game.modCount(), new InstanceConfig(
                        Math.max(c.memoryMB(), 4096), c.javaPath(), c.gameDir(), c.jvmArgs(),
                        c.windowWidth(), c.windowHeight(), c.fullscreen()));
            }
            case MISSING_DEPENDENCY -> store.library.setMods(game.id(), store.library.current().mods().peek()
                    .stream().map(mod -> mod.name().equals("ShaderBridge") ? mod.change(false, false) : mod).toList());
            case OPENGL_CONTEXT -> compatibility.set(true);
        }
        store.startSimulatedLaunch();
    }

    /// Releases the push transport when the window closes.
    @Override public void close() { session.close(); }
}
