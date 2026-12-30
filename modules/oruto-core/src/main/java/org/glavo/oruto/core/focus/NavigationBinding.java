package org.glavo.oruto.core.focus;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable binding connecting a matching device channel to a declarative {@link NavigationGroupId}.
@NotNullByDefault
public record NavigationBinding(
        DeviceMatcher matcher,
        NavigationInputChannel channel,
        NavigationGroupId group,
        @Nullable FocusVisualStyle ringStyle,
        RightStickBindingMode rightStickMode,
        boolean promoteTextInputToPrimaryFocus
) {
    /// Validates required matcher, channel, group, and right-stick mode.
    public NavigationBinding {
        Objects.requireNonNull(matcher, "matcher");
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(rightStickMode, "rightStickMode");
    }

    /// Binds a device's primary input stream to {@code group}.
    public static NavigationBinding primary(DeviceMatcher matcher, NavigationGroupId group) {
        return new NavigationBinding(matcher, NavigationInputChannel.PRIMARY, group,
                null, RightStickBindingMode.SCROLL_VIEWPORT, true);
    }

    /// Binds a gamepad's right stick to scroll the visible viewport inside {@code group}.
    public static NavigationBinding rightStickScroll(DeviceMatcher matcher, NavigationGroupId group) {
        return new NavigationBinding(matcher, NavigationInputChannel.RIGHT_STICK, group,
                null, RightStickBindingMode.SCROLL_VIEWPORT, true);
    }

    /// Binds a gamepad's right stick to navigate {@code group} with R3 as confirm.
    public static NavigationBinding rightStickNavigate(DeviceMatcher matcher, NavigationGroupId group) {
        return new NavigationBinding(matcher, NavigationInputChannel.RIGHT_STICK, group,
                null, RightStickBindingMode.NAVIGATE_WITH_R3, true);
    }

    /// Binds a gamepad's shoulder buttons ({@code LB}/{@code RB}) to {@code group}.
    public static NavigationBinding shoulders(DeviceMatcher matcher, NavigationGroupId group) {
        return new NavigationBinding(matcher, NavigationInputChannel.SHOULDERS, group,
                null, RightStickBindingMode.SCROLL_VIEWPORT, true);
    }

    /// Returns a copy specifying a distinct unclipped focus ring style for {@link #group()}.
    public NavigationBinding ringStyle(@Nullable FocusVisualStyle style) {
        return new NavigationBinding(matcher, channel, group, style, rightStickMode, promoteTextInputToPrimaryFocus);
    }

    /// Returns a copy controlling whether confirming a text input promotes it to primary keyboard/IME focus.
    public NavigationBinding promoteTextInputToPrimaryFocus(boolean promote) {
        return new NavigationBinding(matcher, channel, group, ringStyle, rightStickMode, promote);
    }
}
