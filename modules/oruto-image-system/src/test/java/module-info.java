module org.glavo.oruto.image.system.tests {
    requires org.glavo.oruto.image;
    requires org.glavo.oruto.image.png;
    requires org.glavo.oruto.image.system;
    requires org.junit.jupiter.api;
    requires static org.jetbrains.annotations;

    opens org.glavo.oruto.image.system.tests to org.junit.platform.commons;
}
