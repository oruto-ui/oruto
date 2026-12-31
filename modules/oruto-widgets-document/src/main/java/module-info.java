/// Structured rich-text document model, editor, semantic paginator, and PDF export widgets.
module org.glavo.oruto.widgets.document {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.widgets;
    requires transitive org.glavo.oruto.print;

    exports org.glavo.oruto.widgets.document;
    exports org.glavo.oruto.widgets.document.codec;
}
