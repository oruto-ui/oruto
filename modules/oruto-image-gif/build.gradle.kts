plugins {
    id("oruto.java-library")
}

description = "Pure-Java animated GIF87a and GIF89a image codec plugin"

dependencies {
    api(project(":oruto-image"))
}
