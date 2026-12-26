/// Unit tests for the Oruto application bootstrap layer.
module cloud.oruto.app.tests {
    requires static org.jetbrains.annotations;
    requires org.junit.jupiter.api;
    requires cloud.oruto.app;

    opens cloud.oruto.app.tests to org.junit.platform.commons;
}
