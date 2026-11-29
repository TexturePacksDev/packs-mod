// NeoForge nodes of the Stonecutter tree ("<mc>-neoforge"): the same sources as the Fabric nodes
// (mod/src, Stonecutter-processed for this version, `//? if neoforge` where the loaders differ)
// without the Fabric glue, plus gg/texturepacks/mod/neoforge (the NeoForge glue). ModDevGradle.
plugins {
    id("net.neoforged.moddev")
}

val mcVersion: String = sc.current.version
val javaVersion: Int = if (sc.current.parsed >= "26.1") 25 else 21

version = "${property("mod.version")}+$mcVersion"
base.archivesName = "${property("mod.id")}-neoforge"

repositories {
    mavenCentral()
}

sourceSets.main {
    java {
        // The core's sources compile into the mod (on NeoForge a plain library jar on the dev
        // classpath is not visible to mods; this also merges the core into the release jar).
        srcDir(rootProject.file("core/src/main/java"))
        // Fabric only: the Fabric entrypoint and the Mod Menu entry.
        exclude("gg/texturepacks/mod/PacksMod.java", "gg/texturepacks/mod/compat/**")
    }
    resources {
        srcDir(rootProject.file("core/src/main/resources"))
        exclude("fabric.mod.json")
    }
}

neoForge {
    version = property("deps.neoforge").toString()
    if (project.hasProperty("deps.parchment")) {
        parchment {
            mappingsVersion = property("deps.parchment").toString()
            minecraftVersion = property("deps.parchment_mc").toString()
        }
    }
    runs {
        register("client") {
            client()
            gameDirectory = project.file("run")
            // Machine rule: game clients get a 2 GB heap.
            jvmArguments.add("-Xmx2G")
            // Dev and test runs keep their sign-in in the run folder, never in the real per-user
            // ~/.texturepacks/mod/auth.json (fixture tokens must not land next to a real sign-in).
            jvmArguments.add("-Dpacks.authFile=packs/dev-auth.json")
            // ./gradlew :mod:26.3-neoforge:runClient -Ppacks.fixtures[=<dir>] runs against the fixtures;
            // -Ppacks.smoke=<dir> runs the scripted screenshot walk (DevSmoke), then quits.
            providers.gradleProperty("packs.fixtures").orNull?.let { dir ->
                val fixtures = if (dir.isEmpty() || dir == "true") rootProject.file("fixtures").absolutePath else dir
                systemProperty("packs.api", "fixtures:" + fixtures.replace('\\', '/'))
            }
            providers.gradleProperty("packs.fixtures.account").orNull?.let { systemProperty("packs.fixtures.account", it) }
            providers.gradleProperty("packs.smoke").orNull?.let {
                systemProperty("packs.smoke", it.replace('\\', '/'))
                // The smoke walk quits the game: no audio device (OpenAL fails on this PC).
                environment("ALSOFT_DRIVERS", "null")
            }
            providers.gradleProperty("packs.smoke.prefix").orNull?.let { systemProperty("packs.smoke.prefix", it) }
            // -Ppacks.walk=full|main: the P3 button walk (dev/walk) instead of the screenshot walk.
            providers.gradleProperty("packs.walk").orNull?.let { systemProperty("packs.walk", it) }
            providers.gradleProperty("packs.walk.only").orNull?.let { systemProperty("packs.walk.only", it) }
            providers.gradleProperty("packs.width").orNull?.let { programArguments.addAll("--width", it) }
            providers.gradleProperty("packs.height").orNull?.let { programArguments.addAll("--height", it) }
        }
    }
    mods {
        register("packs") {
            sourceSet(sourceSets.main.get())
        }
    }
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(javaVersion)
    sourceCompatibility = JavaVersion.toVersion(javaVersion)
    targetCompatibility = JavaVersion.toVersion(javaVersion)
}

tasks.withType<JavaCompile>().configureEach {
    dependsOn(rootProject.tasks.named("checkCompatBoundary"))
    options.release = javaVersion
    options.encoding = "UTF-8"
    // Jar budget (600 KB): line numbers and source names stay for stack traces, local variable
    // tables are left out.
    options.debugOptions.debugLevel = "source,lines"
}

val resourceProps: Map<String, String> = mapOf(
    "version" to project.version.toString(),
    "minecraft" to project.property("mod.mc_range").toString(),
    "neoforge" to project.property("mod.neoforge_range").toString(),
    // NeoForge 26.x warns about `logoFile` (a warning screen at start); it reads `iconFile` there.
    "logoKey" to if (sc.current.parsed >= "26.1") "iconFile" else "logoFile",
)

tasks.processResources {
    val props = resourceProps
    inputs.properties(props)
    filesMatching("META-INF/neoforge.mods.toml") { expand(props) }
}

tasks.named<Jar>("jar") {
    // The fixture server is a development tool: release jars leave it out (-Ppacks.jar.fixtures keeps it).
    if (!providers.gradleProperty("packs.jar.fixtures").isPresent) exclude("gg/texturepacks/mod/core/fixtures/**", "gg/texturepacks/mod/dev/**")
    from(rootProject.file("LICENSE")) { rename { "LICENSE_packs" } }
}

// Copies the release jar of this node into <root>/build/libs/<mod version>/.
tasks.register<Copy>("collectJar") {
    group = "build"
    from(tasks.named<Jar>("jar").flatMap { it.archiveFile })
    into(rootProject.layout.buildDirectory.dir("libs/${property("mod.version")}"))
}
