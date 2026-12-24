val kotlin_version: String by project
val logback_version: String by project
val koog_agents_version: String by project
val koog_beta_version: String by project
val dotenv_kotlin_version: String by project
val ktor_version: String by project

plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
    id("io.ktor.plugin") version "3.6.3"
}

group = "io.github.maikotrindade"
version = "0.0.1"

application {
    mainClass = "io.ktor.server.netty.EngineMain"
}

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation("io.ktor:ktor-server-core:3.6.3")
    implementation("io.ktor:ktor-server-call-logging:3.6.3")
    implementation("io.ktor:ktor-server-netty:3.6.3")
    implementation("io.ktor:ktor-server-config-yaml:3.6.3")
    implementation("io.ktor:ktor-server-content-negotiation:3.6.3")
    implementation("io.ktor:ktor-serialization-kotlinx-json:3.6.3")

    implementation("ch.qos.logback:logback-classic:${logback_version}")

    implementation("ai.koog:koog-agents:$koog_agents_version")
    implementation("ai.koog:prompt-executor-llms-all:$koog_beta_version")
    implementation("ai.koog:prompt-executor-google-client:$koog_beta_version")
    implementation("ai.koog:prompt-executor-deepseek-client:$koog_beta_version")
    implementation("ai.koog:prompt-executor-openrouter-client:$koog_agents_version")
    implementation("ai.koog:prompt-executor-mistralai-client:$koog_beta_version")

    implementation("io.github.cdimascio:dotenv-kotlin:$dotenv_kotlin_version")

    testImplementation(kotlin("test"))
    testImplementation("io.ktor:ktor-server-test-host:$ktor_version")
    testImplementation("io.ktor:ktor-client-content-negotiation:$ktor_version")
}

tasks.test {
    useJUnitPlatform()
}
