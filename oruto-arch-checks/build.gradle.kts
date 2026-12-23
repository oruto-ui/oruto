plugins {
    java
}

group = "cloud.oruto"
version = "0.1.0-SNAPSHOT"

java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))

val coreClasses = configurations.create("coreClasses") {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    for (module in listOf("base", "spi", "font", "text", "image", "scene", "render-cpu", "core", "test")) {
        coreClasses(project(path = ":oruto-$module", configuration = "architectureClasses"))
    }
    testCompileOnly(libs.jetbrains.annotations)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

abstract class CoreClassPaths : CommandLineArgumentProvider {
    @get:Classpath
    abstract val directories: ConfigurableFileCollection

    override fun asArguments() = listOf("-Doruto.classes=${directories.asPath}")
}

val classPaths = objects.newInstance<CoreClassPaths>()
classPaths.directories.from(coreClasses)

tasks.test {
    useJUnitPlatform()
    jvmArgs("--illegal-native-access=deny")
    jvmArgumentProviders.add(classPaths)
}
