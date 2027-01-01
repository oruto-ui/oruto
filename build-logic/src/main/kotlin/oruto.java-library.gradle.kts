plugins {
    id("oruto.java-base")
    `java-library`
}

// Examples and internal tools also use this convention.
if (projectDir.parentFile == rootProject.file("modules")) {
    java.withSourcesJar()
    pluginManager.apply("oruto.maven-publish")
}

tasks.withType<Jar>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

configurations.consumable("architectureClasses") {
    outgoing.artifact(tasks.compileJava.flatMap { it.destinationDirectory })
}

configurations.consumable("architectureResources") {
    outgoing.artifact(tasks.processResources.map { it.destinationDir }) {
        builtBy(tasks.processResources)
    }
}
