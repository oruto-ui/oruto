plugins {
    id("oruto.example-app")
}

dependencies {
    api(project(":examples:common"))
    implementation(project(":oruto-widgets"))
    implementation(project(":oruto-widgets-editor"))
    implementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
}

exampleApp {
    mainModule.set("org.glavo.oruto.example.chat")
    mainClass.set("org.glavo.oruto.example.chat.ChatAppMain")
    i18nClass.set("ChatMessages")
}

