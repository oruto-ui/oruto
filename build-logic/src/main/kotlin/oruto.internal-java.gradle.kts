plugins {
    java
}

group = "org.glavo.oruto"
version = "0.1.0-SNAPSHOT"

java.toolchain.languageVersion.set(JavaLanguageVersion.of(25))

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(25)
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-serial,-processing,-exports", "-Xpkginfo:always"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    jvmArgs("--illegal-native-access=deny")
}
