import groovy.json.JsonSlurper
import java.util.zip.ZipFile

plugins {
    id("com.gtnewhorizons.retrofuturagradle")
}

val mcVersion = "1.7.10"
val modVersion = property("mod.version").toString()

version = "$modVersion+forge-$mcVersion"
group = property("mod.group").toString()
base.archivesName = property("mod.id").toString()

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(8))
    }
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}

minecraft {
    mcVersion.set("1.7.10")
    extraRunJvmArguments.addAll(listOf("-Xmx2G", "-Dfml.ignoreInvalidMinecraftCertificates=true", "-Dpacks.authFile=packs/dev-auth.json"))
}

evaluationDependsOn(":core")
val coreJar = project(":core").tasks.named<Jar>("jar")

dependencies {
    compileOnly(files(coreJar.map { it.archiveFile }) { builtBy(coreJar) })
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.debugOptions.debugLevel = "source,lines"
}

val generateLang = tasks.register("generateLang") {
    val modernLang = rootProject.file("mod/src/main/resources/assets/packs/lang/en_us.json")
    val legacyLang = file("src/main/lang/en_us.json")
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
        sb.append("# Generated from mod/src/main/resources/assets/packs/lang/en_us.json and legacy/forge-1.7.10/src/main/lang/en_us.json\n")
        for ((k, v) in merged) {
            val text = v.toString().replace("…", "...").replace("\n", " ")
            sb.append(k).append('=').append(text).append('\n')
        }
        out.writeText(sb.toString(), Charsets.UTF_8)
    }
}

tasks.processResources {
    dependsOn(generateLang)
    val props = mapOf("version" to project.version.toString(), "mcversion" to mcVersion)
    inputs.properties(props)
    filesMatching("mcmod.info") { expand(props) }
    from(rootProject.file("mod/src/main/resources")) {
        include("assets/packs/icon.png")
        include("assets/packs/textures/font/icons.png")
        include("assets/packs/textures/gui/sprites/icon/packs.png")
    }
    from(rootProject.file("legacy/forge-1.8.9/src/main/resources")) {
        include("packs-certs/**")
        exclude("packs-certs/README.md")
    }
    from(layout.buildDirectory.dir("generated/lang"))
}

// Forward Gradle properties to runClient and runObfClient for fixture / smoke testing.
listOf("runClient", "runObfClient").forEach { taskName ->
    tasks.matching { it.name == taskName }.configureEach {
        if (this is JavaExec) {
            val forwardKeys = listOf(
                "packs.smoke", "packs.smoke.entry", "packs.smoke.prefix", "packs.smoke.live", "packs.api",
                "packs.fixtures.account", "packs.fixtures.bandwidth",
                "packs.fixtures.linkAfterMs", "packs.fixtures.prepareMs", "packs.debug"
            )
            for (key in forwardKeys) {
                providers.gradleProperty(key).orNull?.let { value ->
                    val normalized = if (key == "packs.smoke") value.replace('\\', '/') else value
                    jvmArgs("-D$key=${if (normalized.isEmpty()) "true" else normalized}")
                }
            }
            if (providers.gradleProperty("packs.fixtures").isPresent) {
                val dir = providers.gradleProperty("packs.fixtures").orNull
                val fixturesPath = if (!dir.isNullOrEmpty()) file(dir).absolutePath else rootProject.file("fixtures").absolutePath
                jvmArgs("-Dpacks.api=fixtures:" + fixturesPath.replace('\\', '/'))
            }
            providers.gradleProperty("packs.truststore").orNull?.let { ts ->
                jvmArgs("-Djavax.net.ssl.trustStore=$ts", "-Djavax.net.ssl.trustStorePassword=changeit")
            }
            providers.gradleProperty("packs.width").orNull?.let { args("--width", it) }
            providers.gradleProperty("packs.height").orNull?.let { args("--height", it) }
        }
    }
}

val jarFixtures = providers.gradleProperty("packs.jar.fixtures").isPresent
val jarTask = tasks.named<Jar>("jar")

jarTask.configure {
    dependsOn(coreJar)
    archiveClassifier.set("dev")
    from(coreJar.map { zipTree(it.archiveFile.get().asFile) }) {
        exclude("META-INF/MANIFEST.MF")
        exclude("gg/texturepacks/mod/core/install/solid-blocks.txt")
    }
    exclude("META-INF/*.RSA", "META-INF/*.SF", "META-INF/*.DSA")
    from(rootProject.file("LICENSE")) { rename { "LICENSE_packs" } }
    manifest {
        attributes(
            "Specification-Title" to "packs",
            "Specification-Version" to project.version.toString(),
            "Implementation-Title" to "Packs",
            "Implementation-Version" to project.version.toString(),
            "Implementation-Vendor" to "texturepacks.gg"
        )
    }
}

gradle.taskGraph.whenReady {
    val devRun = allTasks.any { it.name == "runClient" || it.name == "runObfClient" }
    val keepDev = devRun || jarFixtures
    jarTask.configure {
        inputs.property("keepDevInJar", keepDev)
        if (!keepDev) {
            exclude("gg/texturepacks/mod/legacy/dev/**", "gg/texturepacks/mod/core/fixtures/**")
        }
    }
}

val checkSrgNames = tasks.register("checkSrgNames") {
    dependsOn("reobfJar")
    doLast {
        val reobfTask = tasks.named("reobfJar").get()
        val jarFile = reobfTask.outputs.files.singleFile
        val javaTool = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(8)) }.get()
        val binDir = javaTool.metadata.installationPath.asFile.resolve("bin")
        val javap = binDir.resolve("javap.exe").takeIf { it.exists() } ?: binDir.resolve("javap")
        val zip = ZipFile(jarFile)
        val classes = zip.entries().asSequence()
            .filter { it.name.endsWith(".class") && it.name.startsWith("gg/texturepacks/mod/legacy/") }
            .map { it.name.removeSuffix(".class").replace('/', '.') }
            .toList()
        zip.close()
        if (classes.isEmpty()) throw GradleException("reobfJar contains no gg.texturepacks.mod.legacy classes")
        val proc = ProcessBuilder(listOf(javap.absolutePath, "-c", "-p", "-classpath", jarFile.absolutePath) + classes)
            .redirectErrorStream(true)
            .start()
        val text = proc.inputStream.bufferedReader().readText()
        proc.waitFor()
        val devNames = listOf(
            "getMinecraft", "fontRenderer", "fontRendererObj", "drawString", "thePlayer", "theWorld",
            "drawScreen", "getTextureManager", "bindTexture", "refreshResources",
            "getResourcePackRepository", "drawRect", "getStringWidth"
        )
        val bad = devNames.filter { name -> Regex("net/minecraft/[A-Za-z0-9_/\$]+\\.$name:").containsMatchIn(text) }
        val srgCalls = Regex("func_\\d+_[a-zA-Z]+").findAll(text).count()
        println("checkSrgNames: ${classes.size} classes, $srgCalls SRG references, ${jarFile.length()} bytes (${jarFile.name})")
        if (bad.isNotEmpty()) throw GradleException("reobf jar still references dev names: $bad")
        if (srgCalls == 0) throw GradleException("reobf jar has no SRG references at all")
        if (jarFile.length() > 1024 * 1024) throw GradleException("jar is ${jarFile.length()} bytes, over the 1 MB budget")
        copy {
            from(jarFile)
            into(layout.buildDirectory.dir("dist"))
        }
        println("checkSrgNames: checked jar copied to build/dist/${jarFile.name}")
    }
}

tasks.named("build") {
    dependsOn("reobfJar")
    finalizedBy(checkSrgNames)
}
