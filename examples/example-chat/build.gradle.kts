plugins {
    id("oruto.example-app")
}

exampleApp {
    mainModule.set("cloud.oruto.example.chat")
    mainClass.set("cloud.oruto.example.chat.ChatAppMain")
    i18nClass.set("ChatMessages")
}

