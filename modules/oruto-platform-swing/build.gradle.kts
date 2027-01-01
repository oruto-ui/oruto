plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-app"))
    testRuntimeOnly(project(":oruto-render-cpu"))
}

val internalAccess = "--add-exports=org.glavo.oruto.platform.swing/org.glavo.oruto.platform.swing.internal=org.glavo.oruto.platform.swing.tests"
tasks.compileTestJava { options.compilerArgs.add(internalAccess) }
tasks.test {
    jvmArgs(internalAccess)
    systemProperty("java.awt.headless", providers.systemProperty("java.awt.headless").getOrElse("true"))
}
