package org.glavo.oruto.theme;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.input.KeyEvent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Platform conventions for shortcuts and command ordering.
@NotNullByDefault
public record PlatformEtiquette(int primaryModifierMask, boolean confirmButtonFirst, boolean windowControlsOnRight) {
    /// Desktop convention with leading confirmation.
    public static final PlatformEtiquette WINDOWS_LINUX = new PlatformEtiquette(KeyEvent.CTRL, true, true);
    /// Command-key convention with trailing confirmation.
    public static final PlatformEtiquette MACOS = new PlatformEtiquette(KeyEvent.META, false, false);
    /// Hosts can override the local platform, including for remote windows.
    public static final EnvironmentKey<PlatformEtiquette> KEY = EnvironmentKey.of(PlatformEtiquette::current);

    /// Returns the convention of this process.
    public static PlatformEtiquette current() {
        return System.getProperty("os.name", "").startsWith("Mac") ? MACOS : WINDOWS_LINUX;
    }

    /// Leading and trailing groups produced by {@link #partitionActions(List, Function)}.
    @NotNullByDefault
    public record OrderedButtonBar<T>(@Unmodifiable List<T> leading, @Unmodifiable List<T> trailing) {
        /// Defensively freezes both action groups.
        public OrderedButtonBar {
            leading = List.copyOf(leading);
            trailing = List.copyOf(trailing);
        }
    }

    /// Partitions multi-role actions into leading and trailing button bar groups following platform conventions.
    ///
    /// Windows and Linux place {@code HELP} on the leading edge and
    /// {@code [PRIMARY/DESTRUCTIVE, SECONDARY, DEFAULT, CANCEL, APPLY]} on the trailing edge.
    /// macOS places {@code [HELP, SECONDARY]} on the leading edge and
    /// {@code [DEFAULT, APPLY, CANCEL, PRIMARY/DESTRUCTIVE]} on the trailing edge.
    public <T> OrderedButtonBar<T> partitionActions(List<T> actions, Function<T, ActionRole> roleExtractor) {
        Objects.requireNonNull(actions, "actions");
        Objects.requireNonNull(roleExtractor, "roleExtractor");
        var helps = new ArrayList<T>(1);
        var secondaries = new ArrayList<T>(1);
        var defaults = new ArrayList<T>(actions.size());
        var applies = new ArrayList<T>(1);
        var cancels = new ArrayList<T>(1);
        var confirms = new ArrayList<T>(1);
        for (var action : actions) {
            var role = Objects.requireNonNull(roleExtractor.apply(action), "actionRole");
            switch (role) {
                case HELP -> helps.add(action);
                case SECONDARY -> secondaries.add(action);
                case DEFAULT -> defaults.add(action);
                case APPLY -> applies.add(action);
                case CANCEL -> cancels.add(action);
                case PRIMARY, DESTRUCTIVE -> confirms.add(action);
            }
        }
        var leading = new ArrayList<T>(helps.size() + secondaries.size());
        var trailing = new ArrayList<T>(actions.size());
        if (confirmButtonFirst) {
            leading.addAll(helps);
            trailing.addAll(confirms);
            trailing.addAll(secondaries);
            trailing.addAll(defaults);
            trailing.addAll(cancels);
            trailing.addAll(applies);
        } else {
            leading.addAll(helps);
            leading.addAll(secondaries);
            trailing.addAll(defaults);
            trailing.addAll(applies);
            trailing.addAll(cancels);
            trailing.addAll(confirms);
        }
        return new OrderedButtonBar<>(leading, trailing);
    }

    /// Orders confirmation and cancellation actions according to {@link #confirmButtonFirst()}.
    /// Preserves caller order among ordinary actions and among affirmative actions.
    public <T> @Unmodifiable List<T> orderActions(List<T> actions, Function<T, ActionRole> roleExtractor) {
        Objects.requireNonNull(actions, "actions");
        Objects.requireNonNull(roleExtractor, "roleExtractor");
        if (actions.size() <= 1) return List.copyOf(actions);
        var others = new ArrayList<T>(actions.size());
        var cancels = new ArrayList<T>(1);
        var confirms = new ArrayList<T>(1);
        for (var action : actions) {
            var role = Objects.requireNonNull(roleExtractor.apply(action), "actionRole");
            switch (role) {
                case CANCEL -> cancels.add(action);
                case PRIMARY, DESTRUCTIVE -> confirms.add(action);
                case DEFAULT, SECONDARY, APPLY, HELP -> others.add(action);
            }
        }
        if (cancels.isEmpty() && confirms.isEmpty()) return List.copyOf(actions);
        var result = new ArrayList<T>(actions.size());
        result.addAll(others);
        if (confirmButtonFirst) {
            result.addAll(confirms);
            result.addAll(cancels);
        } else {
            result.addAll(cancels);
            result.addAll(confirms);
        }
        return List.copyOf(result);
    }
}
