plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-spi"))
    api(project(":oruto-scene"))
    api(project(":oruto-core"))
    testImplementation(project(":oruto-print"))
    testImplementation(project(":oruto-test"))
}
