plugins {
    `java-library`
}

// The core is shared by every Minecraft version, including 1.8.9 on Java 8:
// Java 8 bytecode and API (javac --release 8), Gson 2.2.4 API surface only, no Minecraft.
base.archivesName = "packs-core"
version = providers.gradleProperty("mod.version").get()

repositories {
    mavenCentral()
}

dependencies {
    // Minecraft bundles Gson on every version (2.2.4 on 1.8.9). Compiling against 2.2.4 keeps us
    // on the API that exists everywhere. Never shaded.
    compileOnly("com.google.code.gson:gson:${property("deps.gson_api")}")

    testImplementation("com.google.code.gson:gson:${property("deps.gson_api")}")
    testImplementation(platform("org.junit:junit-bom:${property("deps.junit")}"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 8
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:-options", "-Xlint:deprecation", "-Xlint:unchecked"))
    // Jar budget (600 KB): line numbers and source names stay for stack traces, local variable
    // tables are left out.
    options.debugOptions.debugLevel = "source,lines"
}

tasks.test {
    useJUnitPlatform()
    maxParallelForks = 1
    maxHeapSize = "512m"
    systemProperty("java.awt.headless", "true")
    // -Ppacks.live=true runs LiveApiTest against https://api.texturepacks.gg (skipped otherwise).
    systemProperty("packs.live", providers.gradleProperty("packs.live").orNull ?: "false")
    if (providers.gradleProperty("packs.live").orNull == "true") outputs.upToDateWhen { false }
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Build check: core must never reference Minecraft, Mojang libraries or a mod loader.
val checkNoMinecraft by tasks.registering {
    group = "verification"
    description = "Fails when core sources import Minecraft, Mojang or loader classes."
    val sources = fileTree("src/main/java") { include("**/*.java") }
    inputs.files(sources)
    val marker = layout.buildDirectory.file("checkNoMinecraft.ok")
    outputs.file(marker)
    doLast {
        val forbidden = Regex("""\b(net\.minecraft|com\.mojang|net\.fabricmc|net\.neoforged|net\.minecraftforge|cpw\.mods|org\.lwjgl|org\.spongepowered)\.""")
        val offenders = sources.files.flatMap { file ->
            file.readLines().mapIndexedNotNull { index, line ->
                if (forbidden.containsMatchIn(line)) "${file.relativeTo(projectDir)}:${index + 1}: ${line.trim()}" else null
            }
        }
        if (offenders.isNotEmpty()) {
            throw GradleException("core must not reference Minecraft or loader classes:\n" + offenders.joinToString("\n"))
        }
        marker.get().asFile.apply { parentFile.mkdirs(); writeText("ok\n") }
    }
}

tasks.compileJava { dependsOn(checkNoMinecraft) }
