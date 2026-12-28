plugins {
    id("oruto.java-library")
}

dependencies {
    testImplementation(project(":oruto-svg"))
    api(project(":oruto-base"))
    api(project(":oruto-scene"))
    api(project(":oruto-font"))
    api(project(":oruto-spi"))
}
