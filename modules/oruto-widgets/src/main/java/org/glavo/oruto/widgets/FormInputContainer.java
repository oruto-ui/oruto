package org.glavo.oruto.widgets;

import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;

/// Implemented by composite form fields whose focusable and semantically named input lives inside a wrapper widget.
@FunctionalInterface
@NotNullByDefault
public interface FormInputContainer {
    /// Returns the inner input widget that receives semantic labels from {@link FormFieldWidget}.
    Widget formInputTarget();
}
