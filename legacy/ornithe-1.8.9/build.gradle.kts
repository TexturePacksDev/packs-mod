import groovy.json.JsonSlurper

plugins {
    id("net.fabricmc.fabric-loom-remap")
    id("ploceus")
}

val mcVersion = "1.8.9"
val modVersion = property("mod.version").toString()

version = "$modVersion+ornithe-$mcVersion"
group = property("mod.group").toString()
base.archivesName = property("mod.id").toString()

repositories {
    maven("https://maven.ornithemc.net/releases/") { name = "Ornithe" }
    maven("https://maven.fabricmc.net/") { name = "Fabric" }
    mavenCentral()
}

ploceus {
    setIntermediaryGeneration(2)
}

val bundled: Configuration = configurations.create("bundled") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}

dependencies {
    minecraft("com.mojang:minecraft:$mcVersion")
    "mappings"(ploceus.featherMappings("2"))
    modImplementation("net.fabricmc:fabric-loader:0.20.1")
    ploceus.dependOsl("0.22.2")

    implementation(project(":core"))
    bundled(project(":core"))
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 8
    options.encoding = "UTF-8"
    options.debugOptions.debugLevel = "source,lines"
}

loom {
    runConfigs.configureEach {
        jvmArguments.add("-Xmx2G")
        jvmArguments.add("-Dpacks.authFile=packs/dev-auth.json")
    }
    if (providers.gradleProperty("packs.fixtures").isPresent) {
        runConfigs.matching { it.name == "client" }.configureEach {
            providers.gradleProperty("packs.smoke").orNull?.let { jvmArguments.add("-Dpacks.smoke=" + it.replace('\\', '/')) }
            if (providers.gradleProperty("packs.smoke").isPresent) environmentVariable("ALSOFT_DRIVERS", "null")
            providers.gradleProperty("packs.fixtures.account").orNull?.let { jvmArguments.add("-Dpacks.fixtures.account=$it") }
            providers.gradleProperty("packs.width").orNull?.let { programArguments.addAll(listOf("--width", it)) }
            providers.gradleProperty("packs.height").orNull?.let { programArguments.addAll(listOf("--height", it)) }
            jvmArguments.add("-Dpacks.api=fixtures:" + rootProject.file("fixtures").absolutePath.replace('\\', '/'))
        }
    }
}

val generateLang = tasks.register("generateLang") {
    val modernLang = rootProject.file("mod/src/main/resources/assets/packs/lang/en_us.json")
    val legacyLang = rootProject.file("legacy/forge-1.8.9/src/main/lang/en_us.json")
    val outFile = layout.buildDirectory.file("generated/lang/assets/packs/lang/en_US.lang")
    inputs.files(modernLang, legacyLang)
    outputs.file(outFile)
    doLast {
        @Suppress("UNCHECKED_CAST")
        val merged = LinkedHashMap<String, Any>()
        merged.putAll(JsonSlurper().parse(modernLang, "UTF-8") as Map<String, Any>)
        if (legacyLang.exists()) {
            merged.putAll(JsonSlurper().parse(legacyLang, "UTF-8") as Map<String, Any>)
        }
        val out = outFile.get().asFile
        out.parentFile.mkdirs()
        val sb = StringBuilder()
        sb.append("# Generated from mod/src/main/resources/assets/packs/lang/en_us.json and legacy/forge-1.8.9/src/main/lang/en_us.json\n")
        for ((k, v) in merged) {
            val text = v.toString().replace("…", "...").replace("\n", " ")
            sb.append(k).append('=').append(text).append('\n')
        }
        out.writeText(sb.toString(), Charsets.UTF_8)
    }
}

tasks.processResources {
    dependsOn(generateLang)
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    filesMatching("fabric.mod.json") { expand(props) }
    from(rootProject.file("mod/src/main/resources")) {
        include("assets/packs/icon.png")
        include("assets/packs/textures/font/icons.png")
        include("assets/packs/textures/gui/sprites/icon/packs.png")
    }
    from(rootProject.file("legacy/forge-1.8.9/src/main/resources")) {
        include("gg/texturepacks/mod/core/install/solid-blocks.txt")
        include("packs-certs/**")
        exclude("packs-certs/README.md")
    }
    from(layout.buildDirectory.dir("generated/lang"))
}

tasks.named<Jar>("jar") {
    dependsOn(bundled)
    from(bundled.elements.map { files -> files.map { zipTree(it.asFile) } }) {
        exclude("META-INF/MANIFEST.MF")
        // 1.8.9 uses legacy solid-blocks.txt, not the modern one from :core.
        exclude("gg/texturepacks/mod/core/install/solid-blocks.txt")
        if (!providers.gradleProperty("packs.jar.fixtures").isPresent) {
            exclude("gg/texturepacks/mod/core/fixtures/**")
        }
    }
    if (!providers.gradleProperty("packs.jar.fixtures").isPresent) {
        exclude("gg/texturepacks/mod/ornithe/dev/**")
    }
    from(rootProject.file("LICENSE")) { rename { "LICENSE_packs" } }
}
