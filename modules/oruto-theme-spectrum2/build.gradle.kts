plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-widgets"))
    testImplementation(project(":oruto-widgets-editor"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
}

sourceSets.test {
    java.srcDir("../oruto-widgets/src/parity/java")
}
