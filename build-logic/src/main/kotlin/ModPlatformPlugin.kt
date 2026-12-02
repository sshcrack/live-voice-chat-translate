@file:Suppress("unused", "DuplicatedCode")


import dev.kikugie.stonecutter.StonecutterExperimentalAPI
import dev.kikugie.stonecutter.build.StonecutterBuildExtension
import org.gradle.api.DefaultTask
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.dsl.RepositoryHandler
import org.gradle.api.artifacts.repositories.MavenArtifactRepository
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.internal.extensions.stdlib.toDefaultLowerCase
import org.gradle.jvm.tasks.Jar
import org.gradle.kotlin.dsl.*
import org.gradle.language.jvm.tasks.ProcessResources
import org.gradle.plugins.ide.idea.model.IdeaModel
import javax.inject.Inject
import org.gradle.jvm.toolchain.JavaLanguageVersion
import xyz.wagyourtail.jvmdg.gradle.task.DowngradeJar
import xyz.wagyourtail.jvmdg.gradle.task.ShadeJar

val Project.sc: StonecutterBuildExtension
	get() = extensions.getByType<StonecutterBuildExtension>()

@OptIn(StonecutterExperimentalAPI::class)
fun Project.prop(name: String): String = (project.sc.properties.get<String>(name))

fun Project.env(variable: String): String? = providers.environmentVariable(variable).orNull

fun Project.envTrue(variable: String): Boolean = env(variable)?.toDefaultLowerCase() == "true"

fun RepositoryHandler.strictMaven(
	url: String, vararg groups: String, configure: MavenArtifactRepository.() -> Unit = {}
) = exclusiveContent {
	forRepository { maven(url) { configure() } }
	filter { groups.forEach(::includeGroup) }
}

abstract class GenerateModManifestTask : DefaultTask() {
	@get:Input
	abstract val content: Property<String>

	@get:OutputFile
	abstract val outputFile: RegularFileProperty

	@TaskAction
	fun generate() {
		val file = outputFile.get().asFile
		file.parentFile.mkdirs()
		file.writeText(content.get())
	}
}

/** Targets the Gemini Live Library publishes a mod jar for. */
val GEMINI_LIB_TARGETS = setOf("1.20.1-forge", "1.21.1-neoforge")
/** Loader-agnostic jar that the other targets compile against. */
const val GEMINI_LIB_COMPILE_TARGET = "1.20.1-forge"

abstract class ModPlatformPlugin @Inject constructor() : Plugin<Project> {
	override fun apply(project: Project) = with(project) {
		val inferredLoader = Loader.of(project.buildFile.name.substringAfter('.').replace(".gradle.kts", ""))

		val extension = extensions.create("platform", ModPlatformExtension::class.java).apply {
			loader.convention(inferredLoader.id)
			jarTask.convention(inferredLoader.jarTask)
			sourcesJarTask.convention(inferredLoader.sourcesJarTask)
		}

		listOf("org.jetbrains.kotlin.jvm", "com.google.devtools.ksp", "dev.kikugie.fletching-table").forEach {
			apply(
				plugin = it
			)
		}

		afterEvaluate {
			val ctx = Context(
				project = this,
				extension = extension,
				loader = Loader.of(extension.loader.get()),
				stonecutter = project.sc
			)
			configureProject(ctx)
		}
	}

	private fun Project.configureProject(ctx: Context) {
		listOf("java", "me.modmuss50.mod-publish-plugin", "idea").forEach { apply(plugin = it) }

		version = ctx.fullVersion
		ctx.extension.requiredJava.set(ctx.javaVersion)

		if (ctx.loader.isFabricLike) {
			ctx.extension.dependencies {
				required("java") { fabricLikeVersionRange = ">=${ctx.targetJavaVersion.majorVersion}" }
			}
		}

		registerGenerateManifestTask(ctx)
		configureJarTask(ctx)
		configureGeminiLib(ctx)
		configureIdea()
		configureProcessResources(ctx)
		configureJava(ctx)
		configureTests()
		configureDowngrade(ctx)
		registerBuildAndCollectTask(ctx)

		configureModPublishing(ctx)

		if (envTrue("PUB_MAVEN_ENABLE")) {
			configureMavenPublishing(ctx)
		}

		if (name !in releaseTargets()) {
			// Not tested in game (no Gemini Live Library build or no setup screens), so never collected or published.
			tasks.matching {
				it.name == "buildAndCollect" || it.name.startsWith("publishMods") ||
					it.name.startsWith("publishModrinth") || it.name.startsWith("publishCurseforge") ||
					(it.name.startsWith("publish") && it.name.contains("Publication"))
			}.configureEach { enabled = false }
		}
	}

	/** Loader/version targets verified in game and released, from `live_voice_translate.release_targets`. */
	private fun Project.releaseTargets(): Set<String> =
		providers.gradleProperty("live_voice_translate.release_targets").orElse("").get()
			.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

	private fun Project.configureTests() {
		dependencies.add("testImplementation", dependencies.platform("org.junit:junit-bom:5.14.1"))
		dependencies.add("testImplementation", "org.junit.jupiter:junit-jupiter")
		dependencies.add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
		// ModDevGradle's plain test classpath lacks the libraries Minecraft normally provides.
		dependencies.add("testImplementation", "com.google.code.gson:gson:2.10.1")
		dependencies.add("testRuntimeOnly", "org.slf4j:slf4j-simple:2.0.16")
		tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
			useJUnitPlatform()
			// Opt-in live smoke test (see LiveTranslateSmokeTest) reads these.
			listOf("LIVE_TRANSLATE_SMOKE_KEY_FILE", "LIVE_TRANSLATE_SMOKE_WAV", "LIVE_TRANSLATE_SMOKE_OUT", "LIVE_TRANSLATE_SMOKE_MODEL", "LIVE_TRANSLATE_SMOKE_TARGET", "LIVE_TRANSLATE_SMOKE_RESUMPTION").forEach { name ->
				env(name)?.let { environment(name, it) }
			}
			// Live runs must not be served from the build cache.
			if (env("LIVE_TRANSLATE_SMOKE_KEY_FILE") != null) outputs.upToDateWhen { false }
			testLogging { events("passed", "skipped", "failed"); showStandardStreams = env("LIVE_TRANSLATE_SMOKE_KEY_FILE") != null }
		}
	}

	private fun Project.configureJava(ctx: Context) {
		extensions.configure<JavaPluginExtension>("java") {
			withSourcesJar()
			sourceCompatibility = ctx.javaVersion
			targetCompatibility = ctx.javaVersion
			toolchain {
				languageVersion = JavaLanguageVersion.of(ctx.javaVersion.majorVersion.toInt())
			}
		}
	}

	private fun Project.registerGenerateManifestTask(ctx: Context) {
		val manifestOutputDir = layout.buildDirectory.dir("generated/modManifest")
		val generateTask = tasks.register<GenerateModManifestTask>("generateModManifest") {
			content.set(ctx.loader.generateManifest(ctx))
			outputFile.set(layout.buildDirectory.file("generated/modManifest/${ctx.loader.modManifestPath}"))
		}

		the<JavaPluginExtension>().sourceSets.named("main") { resources.srcDir(manifestOutputDir) }
		tasks.named<ProcessResources>("processResources") { dependsOn(generateTask) }
		tasks.withType<Jar>().configureEach {
			if (name == ctx.loader.sourcesJarTask) {
				dependsOn(generateTask)
			}
		}
	}

	private fun Project.configureProcessResources(ctx: Context) {
		tasks.named<ProcessResources>("processResources") {
			dependsOn(tasks.named("stonecutterGenerate"), "kspKotlin")
			exclude(ctx.loader.excludedResources)
		}
	}

	private fun Project.configureJarTask(ctx: Context) {
		val generateTask = tasks.named("generateModManifest")
		tasks.withType<Jar>().configureEach {
			archiveBaseName.set(ctx.modId)
			dependsOn(generateTask)
			// License and the MIT notice for template-derived material must ship with every copy.
			// Only the base jars: remapJar/remapSourcesJar copy them over from their input.
			if (name == "jar" || name == "sourcesJar") {
				from(rootProject.file("LICENSE")) { rename { "LICENSE_${ctx.modId}" } }
				from(rootProject.file("THIRD_PARTY_NOTICES.md")) { rename { "THIRD_PARTY_NOTICES_${ctx.modId}.md" } }
			}
		}
	}

	/**
	 * Adds the Gemini Live Library, which players install as a separate mod (`gemini_live_lib`).
	 *
	 * The library is only built for [GEMINI_LIB_TARGETS]. Apart from its loader entrypoint it is plain Java,
	 * so every other target compiles against the 1.20.1-forge jar (Java 17 bytecode, the lowest) without
	 * bundling it. Targets the library has no build for compile but can't run in dev until it publishes one.
	 */
	private fun Project.configureGeminiLib(ctx: Context) {
		val target = sc.current.project
		val version = prop("gemini_live_lib_version")
		if (target in GEMINI_LIB_TARGETS) {
			dependencies.add("implementation", "me.sshcrack:gemini_live_lib:$version-$target")
		} else {
			val coordinate = "me.sshcrack:gemini_live_lib:$version-$GEMINI_LIB_COMPILE_TARGET"
			dependencies.add("compileOnly", coordinate)
			dependencies.add("testImplementation", coordinate)
		}
	}

	private fun Project.configureIdea() {
		extensions.configure<IdeaModel>("idea") {
			module {
				isDownloadJavadoc = true
				isDownloadSources = true
			}
		}
	}

	private fun Project.configureDowngrade(ctx: Context) {
		if (!ctx.needsDowngrade) return

		apply(plugin = "xyz.wagyourtail.jvmdowngrader")

		val jarTaskName = ctx.extension.jarTask.get()
		tasks.register("downgradeModJar", DowngradeJar::class.java) {
			val jarTask = tasks.named(jarTaskName, Jar::class.java)
			inputFile.set(jarTask.flatMap { it.archiveFile })
			archiveClassifier.set("downgraded")
			downgradeTo.set(ctx.targetJavaVersion)
		}

		tasks.register("shadeModJar", ShadeJar::class.java) {
			val dgTask = tasks.named("downgradeModJar", DowngradeJar::class.java)
			inputFile.set(dgTask.flatMap { it.archiveFile })
			archiveClassifier.set("")
			downgradeTo.set(ctx.targetJavaVersion)
			shadeInlining.set(true)
		}
	}

	private fun Project.registerBuildAndCollectTask(ctx: Context) {
		tasks.register<Copy>("buildAndCollect") {
			val jarSrc = if (ctx.needsDowngrade) {
				dependsOn("shadeModJar")
				tasks.named("shadeModJar")
			} else {
				tasks.named(ctx.extension.jarTask.get())
			}
			from(jarSrc)
			from(tasks.named(ctx.extension.sourcesJarTask.get()))
			into(rootProject.layout.buildDirectory.file("libs/${ctx.basicVersion}"))
			dependsOn("build")
			group = "build"
		}
	}
}
