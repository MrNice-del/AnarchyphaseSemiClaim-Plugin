plugins {
    java
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.22"
}

group = "de.vigil"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

dependencies {
    paperweight.paperDevBundle("26.3.build.+")
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(25))
}

tasks {
    compileJava {
        options.encoding = "UTF-8"
        options.release.set(25)
    }
    jar {
        archiveBaseName.set("VigilLagFixer")
        archiveVersion.set(project.version.toString())
    }
}