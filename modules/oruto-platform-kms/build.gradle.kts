plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    testImplementation(project(":oruto-base"))
}

val access = "--add-exports=cloud.oruto.platform.kms/cloud.oruto.platform.kms.internal=cloud.oruto.platform.kms.tests"
tasks.compileTestJava { options.compilerArgs.add(access) }
tasks.test {
    classpath = classpath.minus(sourceSets.main.get().output).plus(files(tasks.jar))
    jvmArgs(access, "--enable-native-access=cloud.oruto.platform.kms")
}
