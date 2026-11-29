plugins {
    // Applies net.fabricmc.fabric-loom on 26.x (unobfuscated) and net.fabricmc.fabric-loom-remap
    // on 1.21.x and older, and aliases mod* configurations so one script serves every node.
    id("dev.kikugie.loom-back-compat")
}

val mcVersion: String = sc.current.version
val unobfuscated: Boolean = sc.current.parsed >= "26.1"
val javaVersion: Int = when {
    unobfuscated -> 25
    sc.current.parsed >= "1.20.5" -> 21
    else -> 17
}
// The Fabric client gametest API exists from 1.21.4 on.
val clientGameTests: Boolean = sc.current.parsed >= "1.21.4"

version = "${property("mod.version")}+$mcVersion"
base.archivesName = "${property("mod.id")}-fabric"

repositories {
    exclusiveContent {
        forRepository { maven("https://maven.parchmentmc.org") { name = "ParchmentMC" } }
        filter { includeGroupAndSubgroups("org.parchmentmc") }
    }
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") { name = "Modrinth" } }
        filter { includeGroup("maven.modrinth") }
    }
    mavenCentral()
}

// NeoForge only: its glue is built by build.neoforge.gradle.kts.
sourceSets.main {
    java.exclude("gg/texturepacks/mod/neoforge/**")
}

// The core jar is merged into the mod jar (no jar-in-jar, no relocation needed: pure Java 8, no deps).
val bundled: Configuration = configurations.create("bundled") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

dependencies {
    minecraft("com.mojang:minecraft:$mcVersion")
    if (!unobfuscated) {
        // Mojang names plus Parchment parameter names, so sources read the same as on 26.x.
        "mappings"(loom.layered {
            officialMojangMappings()
            parchment("org.parchmentmc.data:parchment-${property("deps.parchment_mc")}:${property("deps.parchment")}@zip")
        })
    }
    modImplementation("net.fabricmc:fabric-loader:${property("deps.fabric_loader")}")
    modImplementation("net.fabricmc.fabric-api:fabric-api:${property("deps.fabric_api")}")
    // Optional integration: Mod Menu config entry. Never required at runtime.
    modCompileOnly("maven.modrinth:modmenu:${property("deps.modmenu")}") { isTransitive = false }

    implementation(project(":core"))
    bundled(project(":core"))

    // -Ppacks.devmods=<dir>: extra mod jars in the dev runtime only (speed checks with Sodium and the
    // like), from <dir>/<node>/*.jar so each node only sees jars made for its version. The folder is
    // gitignored and nothing from it reaches a release jar.
    providers.gradleProperty("packs.devmods").orNull?.let { dir ->
        add(if (unobfuscated) "localRuntime" else "modLocalRuntime", fileTree(rootProject.file("$dir/${project.name}")) { include("*.jar") })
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

if (clientGameTests) {
    fabricApi {
        configureTests {
            createSourceSet = true
            modId = "packs-gametest"
            enableGameTests = false
            enableClientGameTests = true
            eula = true
        }
    }
}

loom {
    runConfigs.configureEach {
        // Machine rule: game clients get a 2 GB heap.
        jvmArguments.add("-Xmx2G")
        // Dev and test runs keep their sign-in in the run folder, never in the real per-user
        // ~/.texturepacks/mod/auth.json (fixture tokens must not land next to a real sign-in).
        jvmArguments.add("-Dpacks.authFile=packs/dev-auth.json")
    }
    runConfigs.matching { it.name == "clientGameTest" }.configureEach {
        // Fixture mode: the core serves /mod/v1 from recorded files, no network. -Ppacks.gametest.live
        // runs against the live API instead (anonymous; only the P2 live gallery check uses it).
        if (providers.gradleProperty("packs.gametest.live").isPresent) {
            jvmArguments.add("-Dpacks.gametest.live=true")
        } else {
            jvmArguments.add("-Dpacks.api=fixtures:" + rootProject.file("fixtures").absolutePath.replace('\\', '/'))
        }
        jvmArguments.add("-Dpacks.gametest=true")
        // Screenshots at 1920x1080: the gametest window takes its virtual size from these.
        programArguments.addAll(listOf("--width", "1920", "--height", "1080"))
        // No audio in tests. A failed OpenAL device crashed 1.21.11 at exit (0xC0000409) on this PC.
        environmentVariable("ALSOFT_DRIVERS", "null")
        // -Ppacks.shots=<dir> saves the screenshots straight into <dir> (review folder).
        providers.gradleProperty("packs.shots").orNull?.let { jvmArguments.add("-Dpacks.shots=" + it.replace('\\', '/')) }
        // -Ppacks.gametest.only=m2 skips the M1 screenshot pass (faster iterations on M2).
        providers.gradleProperty("packs.gametest.only").orNull?.let { jvmArguments.add("-Dpacks.gametest.only=$it") }
        // -Ppacks.walk.only=<part of a screen name>: only those walks of the P3 button walk.
        providers.gradleProperty("packs.walk.only").orNull?.let { jvmArguments.add("-Dpacks.walk.only=$it") }
    }
    // ./gradlew :mod:26.3:runClient -Ppacks.fixtures runs the dev client against the fixtures too.
    if (providers.gradleProperty("packs.fixtures").isPresent) {
        runConfigs.matching { it.name == "client" }.configureEach {
            // -Ppacks.smoke=<dir>: the scripted screenshot walk of DevSmoke (versions without gametests).
            providers.gradleProperty("packs.smoke").orNull?.let { jvmArguments.add("-Dpacks.smoke=" + it.replace('\\', '/')) }
            // The smoke walk quits the game: no audio device, which crashed 1.21.x at exit here (0xC0000409).
            if (providers.gradleProperty("packs.smoke").isPresent) environmentVariable("ALSOFT_DRIVERS", "null")
            // -Ppacks.walk=full|main: the P3 button walk (dev/walk) instead of the screenshot walk.
            providers.gradleProperty("packs.walk").orNull?.let { jvmArguments.add("-Dpacks.walk=$it") }
            providers.gradleProperty("packs.walk.only").orNull?.let { jvmArguments.add("-Dpacks.walk.only=$it") }
            providers.gradleProperty("packs.width").orNull?.let { programArguments.addAll(listOf("--width", it)) }
            providers.gradleProperty("packs.height").orNull?.let { programArguments.addAll(listOf("--height", it)) }
            jvmArguments.add("-Dpacks.api=fixtures:" + rootProject.file("fixtures").absolutePath.replace('\\', '/'))
        }
    }
}

val resourceProps: Map<String, String> = mapOf(
    "version" to project.version.toString(),
    "minecraft" to project.property("mod.mc_range").toString(),
    "java" to javaVersion.toString(),
    "loader" to project.property("deps.fabric_loader").toString(),
)

tasks.processResources {
    val props = resourceProps
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
    // Mixin's compatibility level follows the node's Java (17 on 1.20.1, 21 elsewhere).
    val mixinJava = if (javaVersion >= 21) "JAVA_21" else "JAVA_17"
    inputs.property("mixinJava", mixinJava)
    filesMatching("packs.mixins.json") { filter { line -> line.replace("JAVA_21", mixinJava) } }
    // NeoForge's metadata is not part of a Fabric jar.
    exclude("META-INF/neoforge.mods.toml")
}

tasks.named<Jar>("jar") {
    dependsOn(bundled)
    from(bundled.elements.map { files -> files.map { zipTree(it.asFile) } }) {
        exclude("META-INF/MANIFEST.MF")
        // The fixture server and fixture sign-in are development tools (fixture mode, gametests,
        // the smoke walk): release jars leave them out. -Ppacks.jar.fixtures keeps them in.
        if (!providers.gradleProperty("packs.jar.fixtures").isPresent) exclude("gg/texturepacks/mod/core/fixtures/**")
    }
    // The developer smoke walk (DevSmoke) is a development tool too.
    if (!providers.gradleProperty("packs.jar.fixtures").isPresent) exclude("gg/texturepacks/mod/dev/**")
    from(rootProject.file("LICENSE")) { rename { "LICENSE_packs" } }
}

// Copies the release jar of this node into <root>/build/libs/<mod version>/.
tasks.register<Copy>("collectJar") {
    group = "build"
    from(loomx.modJar.flatMap { it.archiveFile })
    into(rootProject.layout.buildDirectory.dir("libs/${property("mod.version")}"))
}
