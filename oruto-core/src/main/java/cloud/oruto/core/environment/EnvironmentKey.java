package cloud.oruto.core.environment;

import java.util.Objects;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;

/// Typed key compared by identity. The fallback is evaluated only when absent.
@SuppressWarnings("exports")
@NotNullByDefault
public final class EnvironmentKey<T> {
    /// Supplier for unbound lookups.
    private final Supplier<? extends T> fallback;

    /// Creates a distinct key.
    public EnvironmentKey(Supplier<? extends T> fallback) {
        this.fallback = Objects.requireNonNull(fallback);
    }

    /// Creates a key with a lazy default.
    public static <T> EnvironmentKey<T> of(Supplier<? extends T> fallback) {
        return new EnvironmentKey<>(fallback);
    }

    /// Resolves the default outside the retained snapshot.
    T defaultValue() {
        return Objects.requireNonNull(fallback.get());
    }
}
