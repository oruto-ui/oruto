plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-app"))
    testRuntimeOnly(project(":oruto-render-cpu"))
}

exportInternalsToTests("org.glavo.oruto.platform.swing/org.glavo.oruto.platform.swing.internal=org.glavo.oruto.platform.swing.tests")

tasks.test {
    systemProperty("java.awt.headless", providers.systemProperty("java.awt.headless").getOrElse("true"))
}
