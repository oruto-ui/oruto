/// Unit tests for the Oruto application bootstrap layer.
module org.glavo.oruto.app.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires org.glavo.oruto.app;

    opens org.glavo.oruto.app.tests to org.junit.platform.commons;
}
