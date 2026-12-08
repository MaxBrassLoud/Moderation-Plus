plugins {
    java
    id("com.gradleup.shadow") version "8.3.6"
}
group = "de.maxbrassloud"
version = "0.4.1"
description = "Moderation-Plus – Minecraft moderation tools"
repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://maven.maxhenkel.de/repository/public")
    maven("https://jitpack.io")
    maven("https://repo.codemc.io/repository/maven-releases/")
}
dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.3-R0.1-SNAPSHOT")
    implementation("net.kyori:adventure-api:4.17.0")
    implementation("net.kyori:adventure-text-serializer-legacy:4.17.0")
    implementation("net.kyori:adventure-text-serializer-gson:4.17.0")
    implementation("org.xerial:sqlite-jdbc:3.47.0.0")
    implementation("com.mysql:mysql-connector-j:9.1.0")
    implementation("org.slf4j:slf4j-api:2.0.16")
    implementation("org.slf4j:slf4j-simple:2.0.16")
    implementation("com.google.code.gson:gson:2.11.0")
    compileOnly("org.jetbrains:annotations:26.0.1")
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1")
    compileOnly("org.checkerframework:checker-qual:3.48.3")
    compileOnly("com.github.retrooper:packetevents-spigot:2.14.0")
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

val testServerJava = javaToolchains.launcherFor {
    languageVersion = JavaLanguageVersion.of(26)
}
val testPluginJar = tasks.shadowJar.flatMap { it.archiveFile }

class TestServerArguments(
    @get:Internal val pluginJar: Provider<RegularFile>,
    @get:Internal val javaLauncher: Provider<JavaLauncher>
) : org.gradle.process.CommandLineArgumentProvider {
    override fun asArguments() = listOf(
        "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "scripts/restart-test-server.ps1",
        "-PluginJar", pluginJar.get().asFile.absolutePath,
        "-Java", javaLauncher.get().executablePath.asFile.absolutePath
    )
}

tasks.register<Exec>("restartTestServer") {
    group = "development"
    description = "Builds the plugin, resets its local test data, and restarts Paper in run/."
    dependsOn(tasks.build)
    executable = "powershell.exe"
    argumentProviders.add(TestServerArguments(testPluginJar, testServerJava))
}
