package org.glavo.oruto.i18n.compiler;

import org.jetbrains.annotations.*;
import java.util.*;

/// Verifies that all translations can share the base Java API.
@NotNullByDefault
@SuppressWarnings("exports")
public final class CatalogValidator {
    private CatalogValidator() {}

    /// Checks keys and parameter contracts. Translations may omit unused parameters.
    public static void validate(MessageCatalog base, MessageCatalog target, MissingKeyPolicy policy) {
        for (var entry : target.entries().values()) {
            @Nullable var expected = base.entries().get(entry.id());
            if (expected == null) throw entry.error("Unknown message " + entry.id());
            for (var param : entry.parameters().entrySet()) {
                @Nullable var type = expected.parameters().get(param.getKey());
                if (type == null) throw entry.error("Unknown variable $" + param.getKey());
                if (type != param.getValue() && (param.getValue() != ParamType.STRING
                        || constrained(entry.parts(), param.getKey()))) throw entry.error("Type conflict for $" + param.getKey());
            }
        }
        if (policy == MissingKeyPolicy.ERROR) for (var id : base.entries().keySet()) {
            if (!target.entries().containsKey(id)) throw new I18nCompileException(target.file(), 1, 1, "Missing message " + id);
        }
    }

    /// Implicit placeholders can inherit a numeric or temporal type from the base.
    private static boolean constrained(List<MessagePart> parts, String name) {
        for (var part : parts) if (part instanceof MessagePart.Select select) {
            if (select.selector().name().equals(name)) return true;
            for (var variant : select.variants()) if (constrained(variant.parts(), name)) return true;
        }
        return false;
    }
}
