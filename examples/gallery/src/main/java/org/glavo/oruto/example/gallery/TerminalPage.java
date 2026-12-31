package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.terminal.DemoTerminalShell;
import org.glavo.oruto.terminal.TerminalColorScheme;
import org.glavo.oruto.terminal.TerminalProgress;
import org.glavo.oruto.terminal.TerminalSession;
import org.glavo.oruto.terminal.TerminalWidget;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.theme.ControlVariant;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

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
            controls.children(restart, launch);
        } else {
            controls.children(restart);
        }
        var panel = SwitchWidget.of(guest, this::workspace);
        return BoxWidget.create().style(s -> s.paddingBlock(10))
                .child(column().children(controls, FlexLayoutData.grow(1).applyTo(panel)));
    }

    /// Binds metadata and command buttons to the current guest only.
    private Widget workspace(Guest guest) {
        var m = state.messages();
        var session = guest.session();
        var view = TerminalWidget.of(session).owned(true).colorScheme(colors.peek()).onLinkClick(state::notifyUser);
        view.testTag("terminal-view");
        var palette = row().children(swatch(view, m.termDark(), "dark", TerminalColorScheme.DARK),
                swatch(view, m.termLight(), "light", TerminalColorScheme.LIGHT),
                swatch(view, m.termContrast(), "contrast", TerminalColorScheme.HIGH_CONTRAST));
        var title = boundText(() -> {
            if (!session.running().get()) return m.termClosed();
            var name = session.title().get();
            var directory = session.workingDirectory().get();
            if (name.isBlank()) name = guest.local() ? m.termNative() : m.termDemo();
            return directory.isBlank() ? name : name + "   ·   " + directory;
        }, 14, 600, false).maxLines(1);
        title.testTag("terminal-status");
        var header = row().children(FlexLayoutData.grow(1).applyTo(title), palette);
        var progress = SwitchWidget.of(session.progress(), TerminalPage::progress);
        var hint = text(guest.local() ? m.termLocal() : m.termInfo(), 13, 400, true);
        var body = column();
        if (guest.local()) {
            body.children(header, progress, FlexLayoutData.grow(1).applyTo(view), hint);
        } else {
            var commands = row().children(sample(view, session, m.termColors(), "colors"),
                    sample(view, session, m.termStyles(), "styles"),
                    sample(view, session, m.termLinks(), "links"),
                    sample(view, session, m.termProgress(), "progress"),
                    sample(view, session, m.termChart(), "chart"),
                    sample(view, session, m.termClear(), "clear"));
            body.children(header, progress, FlexLayoutData.grow(1).applyTo(view), commands, hint);
        }
        var panel = surfaceCard(body);
        runtime().scheduleAfterCommit(() -> {
            if (pending == session && view.isMounted()) pending = null;
        });
        return panel;
    }

    /// The guest controls visibility, determinate percentage and indeterminate state via OSC 9;4.
    private static Widget progress(TerminalProgress progress) {
        if (progress.state() == TerminalProgress.State.HIDDEN) return BoxWidget.create().height(0);
        var bar = progress.state() == TerminalProgress.State.INDETERMINATE
                ? ProgressBarWidget.indeterminate() : ProgressBarWidget.of(progress.percent() / 100f);
        bar.testTag("terminal-progress-bar");
        return bar;
    }

    /// Changes the palette without replacing the terminal, selection or scrollback.
    private Widget swatch(TerminalWidget view, String label, String id, TerminalColorScheme scheme) {
        var chip = new FilterChip(Signal.computed(() -> colors.get() == scheme), label, () -> {
            colors.set(scheme);
            view.colorScheme(scheme);
            view.requestFocus();
        });
        chip.testTag("terminal-" + id);
        return chip;
    }

    /// Cancels a partially typed demo command before running the selected sample.
    private static Widget sample(TerminalWidget view, TerminalSession session, String title, String command) {
        return command(title, command, () -> {
            if (session.running().peek()) {
                session.sendInput("\025" + command + "\r");
                view.requestFocus();
            }
        });
    }

    /// Keyboard-accessible toolbar command.
    private static ActionButtonWidget command(String label, String id, Runnable action) {
        var button = ActionButtonWidget.of(label, action).variant(ControlVariant.SECONDARY);
        button.testTag("terminal-" + id);
        return button;
    }

    /// Inline group of related controls.
    private static FlexWidget row() {
        return FlexWidget.create(FlexDirection.INLINE).gap(8).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Keeps the terminal stretched across the workspace.
    private static FlexWidget column() {
        return FlexWidget.create(FlexDirection.COLUMN).gap(10).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }
}
