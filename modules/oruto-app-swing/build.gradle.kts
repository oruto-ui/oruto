plugins {
    id("oruto.java-library")
}

description = "Application-level Swing embedding bridge (OrutoPanel, OrutoSwingContext) over oruto-app and oruto-platform-swing"

dependencies {
    api(project(":oruto-app"))
    api(project(":oruto-platform-swing"))
    testRuntimeOnly(project(":oruto-render-cpu"))
}

exportInternalsToTests("org.glavo.oruto.platform.swing/org.glavo.oruto.platform.swing.internal=org.glavo.oruto.app.swing.tests")

tasks.test {
    systemProperty("java.awt.headless", providers.systemProperty("java.awt.headless").getOrElse("true"))
}
