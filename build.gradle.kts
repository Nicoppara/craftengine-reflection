import org.gradle.api.attributes.java.TargetJvmVersion

plugins {
    `java-library`
    `maven-publish`
}

group = "cn.nicoppa.minecraft"
version = "0.3.0-SNAPSHOT"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
    withSourcesJar()
}

dependencies {
    implementation("org.ow2.asm:asm:9.9.1")
    compileOnly("io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT")
    compileOnly("io.netty:netty-transport:4.2.7.Final")
    compileOnly("org.jetbrains:annotations:26.1.0")
}

val smokeTest = providers.gradleProperty("smokeFixture").orNull?.let { directory ->
    sourceSets.create("smokeTest") {
        java.setSrcDirs(listOf(file("$directory/src")))
        resources.setSrcDirs(listOf(file("$directory/resources")))
        compileClasspath += sourceSets.main.get().output
    }.also {
        configurations[it.compileOnlyConfigurationName].extendsFrom(configurations.compileOnly.get())
    }
}

for (sourceSet in listOfNotNull(sourceSets.main.get(), smokeTest)) {
    configurations[sourceSet.compileClasspathConfigurationName].attributes {
        attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 21)
    }
}

if (smokeTest != null) {
    tasks.register<Jar>("smokeJar") {
        archiveClassifier.set("smoke")
        from(sourceSets.main.get().output, smokeTest.output)
        from(configurations.runtimeClasspath.map { jars -> jars.map { zipTree(it) } }) {
            include("org/objectweb/asm/**")
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(17)
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])
        }
    }
}
