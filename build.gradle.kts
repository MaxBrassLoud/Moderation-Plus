plugins {
    java
    id("com.gradleup.shadow") version "8.3.6"
}
group = "de.maxbrassloud"
version = "0.1.4"
description = "Moderation-Plus – Minecraft and Discord moderation bridge"
repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://m2.dv8tion.net/releases")
    maven("https://maven.maxhenkel.de/repository/public")
    maven("https://jitpack.io")
}
dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.3-R0.1-SNAPSHOT")
    implementation("net.kyori:adventure-api:4.17.0")
    implementation("net.kyori:adventure-text-serializer-legacy:4.17.0")
    implementation("net.kyori:adventure-text-serializer-gson:4.17.0")
    implementation("net.dv8tion:JDA:5.2.1") { exclude(module = "opus-java") }
    implementation("org.xerial:sqlite-jdbc:3.47.0.0")
    implementation("com.mysql:mysql-connector-j:9.1.0")
    implementation("org.slf4j:slf4j-api:2.0.16")
    implementation("org.slf4j:slf4j-simple:2.0.16")
    compileOnly("org.jetbrains:annotations:26.0.1")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1")
    compileOnly("org.checkerframework:checker-qual:3.48.3")
}
java { toolchain.languageVersion = JavaLanguageVersion.of(21) }
tasks {
    compileJava { options.encoding = "UTF-8"; options.release = 21 }
    processResources {
        val props = mapOf("version" to version, "description" to description, "name" to "Moderation-Plus")
        inputs.properties(props)
        filesMatching("plugin.yml") { expand(props) }
    }
    shadowJar {
        archiveBaseName.set("Moderation-Plus")
        archiveClassifier.set("")
        exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "module-info.class")
        mergeServiceFiles()
    }
    build { dependsOn(shadowJar) }
}
