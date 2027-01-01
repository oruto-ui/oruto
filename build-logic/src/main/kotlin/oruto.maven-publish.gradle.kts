plugins {
    `maven-publish`
}

val componentName = if (pluginManager.hasPlugin("java-platform")) "javaPlatform" else "java"
val releaseBuild = providers.gradleProperty("oruto.release").map { it.toBooleanStrict() }.orElse(false)
val enableSigning = providers.gradleProperty("oruto.signing").map { it.toBooleanStrict() }.orElse(releaseBuild)

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components[componentName])
            pom {
                name.set(project.name)
                description.set(providers.provider {
                    project.description ?: "Oruto UI framework module ${project.name}"
                })
                url.set("https://github.com/oruto-ui/oruto")
                licenses {
                    license {
                        name.set("The Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
                developers {
                    developer {
                        id.set("Glavo")
                        name.set("Glavo")
                        url.set("https://github.com/Glavo")
                    }
                }
                scm {
                    url.set("https://github.com/oruto-ui/oruto")
                    connection.set("scm:git:https://github.com/oruto-ui/oruto.git")
                    developerConnection.set("scm:git:ssh://git@github.com/oruto-ui/oruto.git")
                }
            }
        }
    }

    val versionText = project.version.toString()
    if (versionText.matches(Regex("[0-9a-f]{7,}")) || versionText.endsWith("-SNAPSHOT")) {
        repositories.maven {
            name = "cnb"
            url = uri("https://maven.cnb.cool/Glavo/snapshot/-/packages/")
            credentials(PasswordCredentials::class)
            authentication { create<BasicAuthentication>("basic") }
        }
    }
}

if (enableSigning.get()) {
    pluginManager.apply("signing")
    extensions.configure(org.gradle.plugins.signing.SigningExtension::class.java) {
        useGpgCmd()
        sign(publishing.publications["maven"])
    }
}
