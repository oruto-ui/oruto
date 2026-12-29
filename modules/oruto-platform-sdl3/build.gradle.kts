plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-base"))
}

val access = "--add-exports=org.glavo.oruto.platform.sdl3/org.glavo.oruto.platform.sdl3.internal=org.glavo.oruto.platform.sdl3.tests"
tasks.compileTestJava { options.compilerArgs.add(access) }
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(access, "--enable-native-access=org.glavo.oruto.platform.sdl3")
}
