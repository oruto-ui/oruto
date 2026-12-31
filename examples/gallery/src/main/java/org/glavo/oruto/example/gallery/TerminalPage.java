package org.glavo.oruto.example.gallery;

import java.io.IOException;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.terminal.DemoTerminalShell;
import org.glavo.oruto.terminal.TerminalColorScheme;
import org.glavo.oruto.terminal.TerminalProgress;
import org.glavo.oruto.terminal.TerminalSession;
import org.glavo.oruto.terminal.TerminalWidget;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ProgressBar;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.example.gallery.GalleryComponents.*;

/// An offline terminal lab with an optional host shell supplied by the JVM launcher.
@NotNullByDefault
final class TerminalPage extends Component {
    /// Host service invoked only by the explicit native shell command.
    @FunctionalInterface
    @NotNullByDefault
    interface Launcher {
        /// Starts a new process with the platform shell and its default environment.
        TerminalSession launch() throws IOException;
    }

    /// Only the offline guest exposes demonstration commands.
    @NotNullByDefault
    private record Guest(TerminalSession session, boolean local) {}

    /// Active locale and notifications.
    private final GalleryState state;
    /// Absent when host shells are unavailable or disabled.
    private final @Nullable Launcher launcher;
    /// A newly launched process before the selected branch has a chance to mount.
    private @Nullable TerminalSession pending;
    /// Palette selection survives a guest replacement.
    private final Signal<TerminalColorScheme> colors = Signal.of(TerminalColorScheme.DARK);

    /// The default guest uses no host services.
    TerminalPage(GalleryState state, @Nullable Launcher launcher) {
        this.state = state;
        this.launcher = launcher;
    }

    /// A new shell owns its own history and progress state.
    private static Guest demo() {
        return new Guest(new TerminalSession(new DemoTerminalShell()), false);
    }

    /// Consecutive commands in a single input batch can replace a guest before a view owns it.
    private void select(Signal<Guest> guests, Guest next) {
        closePending();
        pending = next.session();
        guests.set(next);
    }

    /// Closes any guest that never reached a view mount.
    private void closePending() {
        if (pending != null) pending.close();
        pending = null;
    }

    /// Replaces only the terminal workspace when restarting a guest.
    @Override protected Widget build(BuildContext cx) {
        var m = state.messages();
        var guest = Signal.of(demo());
        cx.scope().onDispose(this::closePending);
        var restart = command(m.termDemo(), "demo", () -> select(guest, demo()));
        var controls = row();
        if (launcher != null) {
            var launch = command(m.termNative(), "native", () -> {
                try {
                    select(guest, new Guest(launcher.launch(), true));
                } catch (IOException | UnsupportedOperationException failure) {
                    state.notifyUser(m.termStartFailed() + " · " + failure.getMessage());
                }
            });
            controls = controls.children(restart, launch);
        } else {
            controls = controls.children(restart);
        }
        var panel = Switch.of(guest, this::workspace);
        return Box.of(column().children(controls, Flex.grow(1f, panel)))
                .paddingBlock(10f)
                .materialize();
    }

    /// Binds metadata and command buttons to the current guest only.
    private WidgetSpec workspace(Guest guest) {
        var m = state.messages();
        var session = guest.session();
        var view = TerminalWidget.of(session).owned(true).colorScheme(colors.peek()).onLinkClick(state::notifyUser);
        view.testTag("terminal-view");
        var palette = row().children(
                swatch(view, m.termDark(), "dark", TerminalColorScheme.DARK),
                swatch(view, m.termLight(), "light", TerminalColorScheme.LIGHT),
                swatch(view, m.termContrast(), "contrast", TerminalColorScheme.HIGH_CONTRAST));
        var title = boundText(state.theme, () -> {
            if (!session.running().get()) return m.termClosed();
            var name = session.title().get();
            var directory = session.workingDirectory().get();
            if (name.isBlank()) name = guest.local() ? m.termNative() : m.termDemo();
            return directory.isBlank() ? name : name + "   ·   " + directory;
        }, 14, 600, false).maxLines(1).testTag("terminal-status");
        var header = row().children(Flex.grow(1f, title), palette);
        var progress = Switch.of(session.progress(), TerminalPage::progress);
        var hint = text(state.theme, guest.local() ? m.termLocal() : m.termInfo(), 13, 400, true);
        Flex body;
        WidgetSpec terminalSpec = () -> view;
        if (guest.local()) {
            body = column().children(header, progress, Flex.grow(1f, terminalSpec), hint);
        } else {
            var commands = row().children(
                    sample(view, session, m.termColors(), "colors"),
                    sample(view, session, m.termStyles(), "styles"),
                    sample(view, session, m.termLinks(), "links"),
                    sample(view, session, m.termProgress(), "progress"),
                    sample(view, session, m.termChart(), "chart"),
                    sample(view, session, m.termClear(), "clear"));
            body = column().children(header, progress, Flex.grow(1f, terminalSpec), commands, hint);
        }
        var panel = surfaceCard(body);
        runtime().scheduleAfterCommit(() -> {
            if (pending == session && view.isMounted()) pending = null;
        });
        return panel;
    }

    /// The guest controls visibility, determinate percentage and indeterminate state via OSC 9;4.
    private static WidgetSpec progress(TerminalProgress progress) {
        if (progress.state() == TerminalProgress.State.HIDDEN) return Box.create().height(0);
        var bar = progress.state() == TerminalProgress.State.INDETERMINATE
                ? ProgressBar.indeterminate() : ProgressBar.of(progress.percent() / 100f);
        return bar.testTag("terminal-progress-bar");
    }

    /// Changes the palette without replacing the terminal, selection or scrollback.
    private WidgetSpec swatch(TerminalWidget view, String label, String id, TerminalColorScheme scheme) {
        return new FilterChip(Signal.computed(() -> colors.get() == scheme), label, () -> {
            colors.set(scheme);
            view.colorScheme(scheme);
            view.requestFocus();
        }).testTag("terminal-" + id);
    }

    /// Cancels a partially typed demo command before running the selected sample.
    private static WidgetSpec sample(TerminalWidget view, TerminalSession session, String title, String command) {
        return command(title, command, () -> {
            if (session.running().peek()) {
                session.sendInput("\025" + command + "\r");
                view.requestFocus();
            }
        });
    }

    /// Keyboard-accessible toolbar command.
    private static ActionButton command(String label, String id, Runnable action) {
        return ActionButton.of(label, action).variant(ControlVariant.SECONDARY).testTag("terminal-" + id);
    }

    /// Inline group of related controls.
    private static Flex row() {
        return Flex.inline().gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Keeps the terminal stretched across the workspace.
    private static Flex column() {
        return Flex.column().gap(10).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }
}
