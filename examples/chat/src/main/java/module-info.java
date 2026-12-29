/// Standalone QQ/Telegram-style desktop chat example with screenshot capture and annotation.
module org.glavo.oruto.example.chat {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.example.common;
    requires org.glavo.oruto.widgets;
    requires org.glavo.oruto.widgets.editor;
    requires org.glavo.oruto.render.cpu;

    exports org.glavo.oruto.example.chat;
}
