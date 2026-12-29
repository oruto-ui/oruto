plugins {
    id("oruto.java-library")
}

description = "Design-system-neutral theme tokens, skin registry, platform etiquette, and adaptive policies"

dependencies {
    api(project(":oruto-core"))
    testImplementation(project(":oruto-test"))
}
