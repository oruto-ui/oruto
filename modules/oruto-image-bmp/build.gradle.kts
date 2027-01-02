plugins {
    id("oruto.java-library")
}

description = "Pure-Java BMP and DIB image codec plugin"

dependencies {
    api(project(":oruto-image"))
}
