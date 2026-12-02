pluginManagement {
	repositories {
		mavenLocal()
		mavenCentral()
		gradlePluginPortal()
		maven("https://maven.fabricmc.net/") { name = "Fabric" }
		maven("https://maven.neoforged.net/releases/") { name = "NeoForged" }
		maven("https://maven.kikugie.dev/snapshots") { name = "KikuGie Snapshots" }
		maven("https://maven.kikugie.dev/releases") { name = "KikuGie Releases" }
		maven("https://maven.parchmentmc.org") { name = "ParchmentMC" }
		maven("https://maven.minecraftforge.net/") { name = "Forge" }
		maven("https://maven.wagyourtail.xyz/releases") { name = "WagYourMaven" }
	}
	includeBuild("build-logic")
}

plugins {
	id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
	id("dev.kikugie.stonecutter") version "0.9.2"
}

stonecutter {
	create(rootProject) {
		fun match(version: String, vararg loaders: String) =
			loaders.forEach { version("$version-$it", version).buildscript = getBuildscript(it, version) }

		match("26.1.2", "fabric", "neoforge")
		match("1.21.11", "fabric", "neoforge")
		match("1.21.10", "fabric", "neoforge")
		match("1.21.8", "fabric", "neoforge")
		match("1.21.5", "fabric", "neoforge")
		match("1.21.4", "fabric", "neoforge")
		match("1.21.1", "fabric", "neoforge")
		match("1.20.1", "fabric", "forge")
		match("1.19.2", "fabric", "forge")
		match("1.18.2", "fabric", "forge")
		match("1.16.5", "fabric")

		vcsVersion = "1.21.1-fabric"
	}
}

// Gemini Live Library (a separate mod). It is only built for 1.20.1-forge and 1.21.1-neoforge; other targets
// compile against the 1.20.1-forge jar (see ModPlatformPlugin.configureGeminiLib in build-logic). For a
// library version that isn't on maven.sshcrack.me yet, point GEMINI_LIVE_LIBRARY_DIR at a checkout
// (default: ../gemini-live-library) and Gradle builds it as a composite instead of downloading it.
val geminiLibVersion = Regex("""(?m)^gemini_live_lib_version\s*=\s*"([^"]+)"""")
	.find(file("stonecutter.properties.toml").readText())?.groupValues?.get(1)
	?: error("gemini_live_lib_version missing from stonecutter.properties.toml")
val libraryDir = System.getenv("GEMINI_LIVE_LIBRARY_DIR")?.let(::file) ?: file("../gemini-live-library")
if (libraryDir.resolve("settings.gradle.kts").exists()) {
	println("Including Gemini Live Library from $libraryDir")
	includeBuild(libraryDir) {
		dependencySubstitution {
			listOf("1.20.1-forge", "1.21.1-neoforge").forEach { target ->
				substitute(module("me.sshcrack:gemini_live_lib:$geminiLibVersion-$target")).using(project(":$target"))
			}
		}
	}
} else {
	println("Gemini Live Library checkout not found at $libraryDir; resolving gemini_live_lib $geminiLibVersion from Maven")
}

private fun getBuildscript(loader: String, version: String): String {
	if (loader == "fabric") {
		return if (version.startsWith("1.")) {
			"build.fabric-o.gradle.kts"
		} else {
			"build.fabric-m.gradle.kts"
		}
	}
	if (loader == "forge") {
		return when (version) {
			"26.1.2", "1.21.11", "1.21.10", "1.21.8", "1.21.5", "1.21.4", "1.21.1" -> "build.forge-modern.gradle.kts"
			else -> "build.forge.gradle.kts"
		}
	}
	return "build.$loader.gradle.kts"
}
