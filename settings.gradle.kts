import groovy.json.JsonSlurper

pluginManagement {
    repositories {
        exclusiveContent {
            forRepository { maven("https://maven.fabricmc.net/") { name = "Fabric" } }
            filter { includeGroupAndSubgroups("net.fabricmc") }
        }
        maven("https://maven.ornithemc.net/releases/") { name = "Ornithe" }
        exclusiveContent {
            forRepository { maven("https://nexus.gtnewhorizons.com/repository/public/") { name = "GTNH" } }
            filter {
                includeGroup("com.gtnewhorizons")
                includeGroupByRegex("com\\.gtnewhorizons\\..+")
            }
        }
        exclusiveContent {
            forRepository { maven("https://maven.kikugie.dev/releases") { name = "KikuGie Releases" } }
            filter { includeGroupAndSubgroups("dev.kikugie") }
        }
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        // NeoForge nodes (mod/build.neoforge.gradle.kts).
        id("net.neoforged.moddev") version "2.0.148"
        // Ornithe legacy Fabric toolchain (legacy/ornithe-1.8.9).
        id("ploceus") version "1.19.2"
        // RetroFuturaGradle for Minecraft 1.7.10 Forge (legacy/forge-1.7.10).
        id("com.gtnewhorizons.retrofuturagradle") version "2.0.10"
    }
}

plugins {
    // Multi-version source tree for the modern line (docs/ARCHITECTURE.md).
    id("dev.kikugie.stonecutter") version "0.9.8"
    // Picks fabric-loom (26.x, unobfuscated) or fabric-loom-remap (1.21.x, Mojang names) per node.
    id("dev.kikugie.loom-back-compat") version "0.4.3"
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "packs-mod"

// Pure Java 8 core: HTTP, API client, caches, installer, auth, presence, shared UI controllers. No Minecraft.
include("core")
// Ornithe 1.8.9 (Fabric Loader + Calamus Gen 2 + Ploceus + OSL), shares :core directly.
include("ornithe-1.8.9")
project(":ornithe-1.8.9").projectDir = file("legacy/ornithe-1.8.9")
// Forge 1.7.10 (RetroFuturaGradle 2.x + Forge 10.13.4.1614 + MCP stable_12), shares :core directly.
include("forge-1.7.10")
project(":forge-1.7.10").projectDir = file("legacy/forge-1.7.10")

// Declarative version/loader matrix loaded from versions.json (add new MC versions or loaders there).
@Suppress("UNCHECKED_CAST")
val manifest = JsonSlurper().parse(file("versions.json")) as Map<String, Any>
@Suppress("UNCHECKED_CAST")
val targets = manifest["targets"] as List<Map<String, Any>>

stonecutter {
    create("mod") {
        for (target in targets) {
            val node = target["node"] as String
            val mc = target["mc"] as String
            val script = target["buildscript"] as String?
            if (script != null) {
                version(node, mc).buildscript(script)
            } else {
                version(node, mc)
            }
        }
        vcsVersion = manifest["vcsVersion"] as String
    }
}
