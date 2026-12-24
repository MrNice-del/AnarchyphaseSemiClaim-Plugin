import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import com.github.spotbugs.snom.SpotBugsTask
import org.gradle.api.plugins.jvm.JvmTestSuite
import java.text.SimpleDateFormat
import java.util.Date
import java.util.TimeZone

plugins {
    checkstyle
    alias(libs.plugins.spotbugs)
    alias(libs.plugins.shadow)
    alias(libs.plugins.run.paper)
    java
}

group = "de.semiclaim"

fun getTime(): String {
    val sdf = SimpleDateFormat("yyMMdd-HHmm")
    sdf.timeZone = TimeZone.getTimeZone("UTC")
    return sdf.format(Date())
}

version = (if (!hasProperty("ver")) {
    "${getTime()}-SNAPSHOT"
} else {
    val ver = property("ver") as String
    val base = if (ver.startsWith("v")) ver.drop(1) else ver.replace('/', '-')
    if (ver.startsWith("v") && !ver.lowercase().contains("-rc-")) base else "$base-SNAPSHOT"
}).uppercase()

java.toolchain.languageVersion = JavaLanguageVersion.of(25)

// Drives both the local development server and plugin.yml's declared minimum API.
val supportedMinecraftVersion = libs.versions.minecraft.get()
val spigotLibraries = configurations.create("spigotLibraries")
val paperLibraries = configurations.create("paperLibraries")

repositories {
    maven {
        name = "papermc"
        url = uri("https://repo.papermc.io/repository/maven-public/")
        content {
            includeModule("io.papermc.paper", "paper-api")
            includeModule("net.md-5", "bungeecord-chat")
            includeGroup("io.papermc.adventure")
        }
    }

    maven {
        name = "minecraft"
        url = uri("https://libraries.minecraft.net")
        content {
            includeModule("com.mojang", "brigadier")
        }
    }

    mavenCentral()

    maven {
        name = "enginehub"
        url = uri("https://maven.enginehub.org/repo/")
    }

    maven {
        name = "placeholderapi"
        url = uri("https://repo.helpch.at/releases")
        content { includeGroup("me.clip") }
    }

}

dependencies {
    // Paper supplies Adventure itself. Compile against it without bundling a second copy.
    compileOnly(libs.adventure.api)
    compileOnly(libs.adventure.minimessage)
    compileOnly(libs.adventure.legacy)
    compileOnly(libs.adventure.plain)
    compileOnly(libs.adventure.gson) { isTransitive = false }
    // Spigot needs a separate shaded/relocated Adventure runtime; Paper must not get it.
    spigotLibraries(libs.adventure.api)
    spigotLibraries(libs.adventure.minimessage)
    spigotLibraries(libs.adventure.legacy)
    spigotLibraries(libs.adventure.plain)
    spigotLibraries(libs.adventure.gson) { isTransitive = false }
    compileOnly(libs.paper.api)
    compileOnly(libs.worldguard.bukkit)
    compileOnly(libs.worldedit.bukkit)
    compileOnly(libs.placeholderapi)
    compileOnly(libs.commandapi) { isTransitive = false }

    // Code quality and unit testing. Not required for code functionality.
    compileOnly(libs.spotbugs.annotations)
    spotbugsPlugins(libs.findsecbugs)
    testCompileOnly(libs.spotbugs.annotations)
    testImplementation(libs.paper.api)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    paperLibraries(libs.commandapiPaper) {
        // These Paper modules are intentionally unpublished; the shade artifact is self-contained.
        // https://github.com/CommandAPI/CommandAPI/issues/704
        exclude(group = "dev.jorel", module = "commandapi-paper-vh")
        exclude(group = "dev.jorel", module = "commandapi-paper-mojang-mapped")
        exclude(group = "dev.jorel", module = "commandapi-paper-nms-dependency")
    }
    spigotLibraries(libs.commandapi) { isTransitive = false }
}

tasks.test {
    useJUnitPlatform()
}

tasks.runServer {
    minecraftVersion(supportedMinecraftVersion)
}

// An explicitly supplied candidate must be tested as-is, without building a replacement.
val candidatePath = providers.gradleProperty("artifactUnderTest")
val artifactUnderTest = if (candidatePath.isPresent) {
    files(candidatePath.map { file(it) })
} else {
    files(tasks.named<ShadowJar>("shadowJar").flatMap { it.archiveFile })
}

testing {
    suites {
        register<JvmTestSuite>("artifactTest") {
            useJUnitJupiter(libs.versions.junit.get())
            // No main output, project dependency or inheritance from implementation/test.
            dependencies {
                implementation(artifactUnderTest)
                implementation(libs.paper.api)
            }
            targets.all {
                testTask.configure {
                    jvmArgs("--enable-native-access=ALL-UNNAMED")
                    systemProperty("artifact.jar", artifactUnderTest.singleFile.absolutePath)
                    systemProperty("artifact.name", rootProject.name)
                    systemProperty("artifact.package", project.group.toString())
                    systemProperty("artifact.version", project.version.toString())
                    systemProperty("artifact.api", supportedMinecraftVersion)
                }
            }
        }
    }
}

tasks.processResources {
    val pluginProperties = mapOf(
        "NAME" to rootProject.name,
        "VERSION" to project.version.toString(),
        "PACKAGE" to project.group.toString(),
        "MINECRAFT_VERSION" to supportedMinecraftVersion,
    )
    inputs.properties(pluginProperties)
    filesMatching("**/plugin.yml") {
        expand(pluginProperties)
    }
}

checkstyle {
    toolVersion = libs.versions.checkstyle.get()
    maxWarnings = 0
}

configurations.named("checkstyle") {
    resolutionStrategy.capabilitiesResolution
        .withCapability("com.google.collections:google-collections") {
            select("com.google.guava:guava:23.0")
        }
}

tasks.withType<Checkstyle>().configureEach {
    reports {
        xml.required.set(false)
        html.required.set(true)
    }
}

tasks.withType<SpotBugsTask>().configureEach {
    reports.create("html") {
        required.set(true)
    }
    reports.create("xml") {
        required.set(false)
    }
}

val spigotPluginDescriptor = layout.buildDirectory.file("generated/spigot/plugin.yml")
val generateSpigotPluginDescriptor = tasks.register("generateSpigotPluginDescriptor") {
    dependsOn(tasks.processResources)
    val paperDescriptor = layout.buildDirectory.file("resources/main/plugin.yml")
    inputs.file(paperDescriptor)
    outputs.file(spigotPluginDescriptor)
    doLast {
        val source = paperDescriptor.get().asFile.readText()
        val destination = spigotPluginDescriptor.get().asFile
        destination.parentFile.mkdirs()
        destination.writeText(source.replace("folia-supported: true", "folia-supported: false"))
    }
}

val shadowJar = tasks.named<ShadowJar>("shadowJar") {
    archiveFileName.set("SemiClaim-Paper-Folia-MC26.1-26.3-v${project.version}.jar")
    configurations = listOf(project.configurations.runtimeClasspath.get(), paperLibraries)
    filesMatching("META-INF/services/**") {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }
    mergeServiceFiles()
    relocate("dev.jorel.commandapi", "${project.group}.commandapi")
    // Shadow otherwise scans every source set, making the JAR depend on its own tests and
    // allowing test-only references to keep classes alive during minimization.
    sourceSetsClassesDirs.setFrom(sourceSets.main.get().output.classesDirs)
    // These libs load classes via reflection or SPI and must not be minimized
    minimize {
        exclude(dependency("dev.jorel:commandapi-paper-shade:.*"))
        exclude(dependency("net.kyori:.*:.*"))
    }
}


// Standalone Spigot/Bukkit needs Adventure serializers. Relocate them to avoid
// colliding with Paper's server-provided Adventure classes. The Paper-only dialog
// renderer is omitted; ServerInfoMenu automatically uses its inventory fallback.
val spigotShadowJar = tasks.register<ShadowJar>("shadowSpigotJar") {
    archiveFileName.set("SemiClaim-Bukkit-Spigot-MC26.1-26.3-v${project.version}.jar")
    dependsOn(generateSpigotPluginDescriptor)
    from(sourceSets.main.get().output) {
        exclude("plugin.yml")
    }
    from(spigotPluginDescriptor)
    configurations = listOf(project.configurations.runtimeClasspath.get(), spigotLibraries)
    exclude("de/semiclaim/menu/PaperServerInfoRenderer.class")
    filesMatching("META-INF/services/**") {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }
    mergeServiceFiles()
    relocate("dev.jorel.commandapi", "${project.group}.commandapi")
    relocate("net.kyori", "${project.group}.internal.kyori")
    relocate("org.checkerframework", "${project.group}.internal.checkerframework")
    minimize {
        exclude(dependency("dev.jorel:commandapi-spigot-shade:.*"))
    }
}
tasks.jar {
    enabled = false
}

tasks.assemble {
    dependsOn(shadowJar, spigotShadowJar)
}

tasks.register("printProjectName") {
    doLast {
        println(rootProject.name)
    }
}

tasks.register("release") {
    dependsOn("build", "artifactTest")
    doFirst {
        check(!candidatePath.isPresent) { "Use artifactTest to check an external candidate" }
    }
}
