plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-core"))
    api(project(":oruto-theme"))
    api(project(":oruto-svg"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-render-cpu"))
}

sourceSets.test {
    java.srcDir("src/parity/java")
}
