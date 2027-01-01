plugins {
    `maven-publish`
}

val componentName = if (pluginManager.hasPlugin("java-platform")) "javaPlatform" else "java"

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components[componentName])
        }
    }

    if (project.version.toString().matches(Regex("[0-9a-f]{7}"))) {
        repositories.maven {
            name = "cnb"
            url = uri("https://maven.cnb.cool/Glavo/snapshot/-/packages/")
            credentials(PasswordCredentials::class)
            authentication { create<BasicAuthentication>("basic") }
        }
    }
}
