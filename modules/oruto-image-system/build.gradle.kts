plugins {
    id("oruto.java-library")
}

description = "Optional OS-native FFM image codecs (AVIF, HEIF, WebP, JXL, GIF, BMP, ICO)"

dependencies {
    api(project(":oruto-image"))
    testImplementation(project(":oruto-image-png"))
}

val internals = "org.glavo.oruto.image.system/org.glavo.oruto.image.system.internal=org.glavo.oruto.image.system.tests"
tasks.compileTestJava {
    options.compilerArgs.addAll(listOf("--add-exports", internals))
}

tasks.test {
    jvmArgs("--add-exports", internals, "--enable-native-access=org.glavo.oruto.image.system")
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
}
