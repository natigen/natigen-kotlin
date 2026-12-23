// End-to-end check: natigen-kotlin's worker writes .def files for real system libraries, cinterop
// binds them, and a Kotlin/Native test program calls into each library.
import groovy.json.JsonSlurper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.inject.Inject

plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

val hostOs: String = System.getProperty("os.name")
val isMacOs = hostOs.startsWith("Mac")
val hostTarget = if (isMacOs) "macosArm64" else "linuxX64"
val hostPlatform = if (isMacOs) "macos" else "linux"
val natigen = rootProject.layout.projectDirectory.file("cli/build/bin/$hostTarget/debugExecutable/natigen.kexe")

val sdkInclude: Provider<String> = if (isMacOs) {
    providers.exec { commandLine("xcrun", "--show-sdk-path") }.standardOutput.asText.map { "${it.trim()}/usr/include" }
} else {
    provider { "/usr/include" }
}

// Debian keeps some headers (curl) in a multiarch directory.
val multiarch = "x86_64-linux-gnu"

data class Library(val name: String, val header: String, val linkerOpt: String)

val libraries = listOf(
    Library("zlib", "zlib.h", "-lz"),
    Library("sqlite3", "sqlite3.h", "-lsqlite3"),
    Library("curl", "curl/curl.h", "-lcurl"),
)

fun headerPath(include: String, header: String): String =
    listOf("$include/$header", "$include/$multiarch/$header").firstOrNull { file(it).exists() } ?: "$include/$header"

/**
 * Sends one worker request to natigen-kotlin and writes the returned .def file. The worker contract
 * has no field for the cinterop package or linker options, so the task sets the package and appends
 * the linker lines itself, as a Gradle build would for any generated .def.
 */
abstract class GenerateDef @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFile abstract val worker: RegularFileProperty
    @get:Input abstract val request: Property<String>
    @get:Input abstract val libraryName: Property<String>
    @get:Input abstract val platform: Property<String>
    @get:Input abstract val packageName: Property<String>
    @get:Input abstract val extraLines: ListProperty<String>
    @get:OutputFile abstract val output: RegularFileProperty

    @TaskAction
    fun generate() {
        val out = ByteArrayOutputStream()
        exec.exec {
            commandLine(worker.get().asFile.path, "--worker")
            standardInput = ByteArrayInputStream(request.get().toByteArray(Charsets.UTF_8))
            standardOutput = out
        }
        @Suppress("UNCHECKED_CAST")
        val response = JsonSlurper().parseText(out.toString(Charsets.UTF_8)) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val files = response["files"] as List<Map<String, String>>
        val wanted = "gen/${platform.get()}/${libraryName.get()}.def"
        // The extra lines go next to the package: a .def for C++ ends with C++ code.
        val lines = listOf("package = ${packageName.get()}") + extraLines.get()
        val def = files.single { it["path"] == wanted }["content"]!!
            .replace(Regex("(?m)^package = .*$")) { lines.joinToString("\n") }
        output.get().asFile.apply {
            parentFile.mkdirs()
            writeText(def)
        }
    }
}

/** Builds the test framework in src/objc as a static framework, laid out as Xcode does. */
abstract class BuildFramework @Inject constructor(private val exec: ExecOperations, private val files: FileSystemOperations) : DefaultTask() {
    @get:InputDirectory abstract val source: DirectoryProperty
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun build() {
        val framework = output.dir("Kit.framework").get()
        files.sync {
            from(source) { include("*.h") }
            into(framework.dir("Headers"))
        }
        val objectFile = temporaryDir.resolve("Kit.o").path
        exec.exec {
            commandLine(
                "xcrun", "clang", "-c", "-fobjc-arc", "-target", "arm64-apple-macos12.0", "-F", output.get().asFile.path,
                source.file("Kit.m").get().asFile.path, "-o", objectFile,
            )
        }
        exec.exec { commandLine("xcrun", "libtool", "-static", "-o", framework.file("Kit").asFile.path, objectFile) }
    }
}

kotlin {
    val target = if (isMacOs) macosArm64() else linuxX64()
    target.apply {
        for (library in libraries) {
            val title = library.name.replaceFirstChar(Char::uppercase)
            val output = layout.buildDirectory.file("natigen/${library.name}.def")
            val header = provider { headerPath(sdkInclude.get(), library.header) }
            val roots = provider {
                listOf(sdkInclude.get()) + if (isMacOs) emptyList() else listOf("/usr/include/$multiarch")
            }
            val generate = tasks.register<GenerateDef>("generate${title}Def") {
                dependsOn(":cli:linkDebugExecutable${hostTarget.replaceFirstChar(Char::uppercase)}")
                worker.set(natigen)
                libraryName.set(library.name)
                platform.set(hostPlatform)
                packageName.set("e2e.${library.name}")
                request.set(
                    provider {
                        val options = roots.get().joinToString(",") { "\"-I$it\"" }
                        """{"contract_version":1,"base_dir":"${layout.buildDirectory.get().asFile.path}/natigen","name":"${library.name}","output":"gen",""" +
                            """"platforms":{"$hostPlatform":{"driver":"c","headers":["${header.get()}"],"compiler_options":[$options]}}}"""
                    },
                )
                extraLines.set(
                    buildList {
                        add("linkerOpts = ${library.linkerOpt}")
                        if (!isMacOs) {
                            add("linkerOpts.linux = -L/usr/lib/$multiarch --allow-shlib-undefined")
                            add("compilerOpts.linux = -I/usr/include/$multiarch -I/usr/include")
                        }
                    },
                )
                this.output.set(output)
            }
            compilations.getByName("main").cinterops.create(library.name) {
                definitionFile.set(generate.map { layout.buildDirectory.file("natigen/${library.name}.def").get() })
                // Kotlin/Native ships platform.zlib (and platform.sqlite3 on macOS); without this,
                // cinterop would reuse those and the test would not exercise natigen's .def.
                extraOpts("-no-default-libs")
            }
        }
        /** Binds the headers in `src/<directory>`. */
        fun bind(name: String, packageName: String, directory: String, driver: String, header: String, requestName: String) {
            val generate = tasks.register<GenerateDef>("generate${name.replaceFirstChar(Char::uppercase)}Def") {
                dependsOn(":cli:linkDebugExecutable${hostTarget.replaceFirstChar(Char::uppercase)}")
                inputs.dir(layout.projectDirectory.dir("src/$directory"))
                worker.set(natigen)
                libraryName.set(name)
                platform.set(hostPlatform)
                this.packageName.set(packageName)
                request.set(
                    """{"contract_version":1,"base_dir":"${layout.projectDirectory.dir("src/$directory").asFile.path}","name":"$requestName","output":"gen",""" +
                        """"platforms":{"$hostPlatform":{"driver":"$driver","headers":["$header"],"compiler_options":["-std=c++17"]}}}""",
                )
                extraLines.set(emptyList())
                output.set(layout.buildDirectory.file("natigen/$name.def"))
            }
            compilations.getByName("main").cinterops.create(name) {
                definitionFile.set(generate.map { layout.buildDirectory.file("natigen/$name.def").get() })
            }
        }
        /**
         * Compiles the library behind those headers with the Kotlin/Native toolchain of the target.
         * cinterop does that only in its legacy call mode, so it is a library apart from the bindings.
         */
        fun compile(name: String, source: String, options: List<String>) {
            compilations.getByName("main").cinterops.create(name) {
                definitionFile.set(layout.projectDirectory.file("src/native.def"))
                packageName("e2e.native.$name")
                extraOpts("-Xccall-mode", "indirect", "-Xcompile-source", layout.projectDirectory.file("src/$source").asFile.path)
                for (option in options) extraOpts("-Xsource-compiler-option", option)
            }
        }
        bind("shapes", "e2e.shapes", "cpp", "c", "shapes.hpp", "shapes")
        compile("shapesLibrary", "cpp/shapes.cpp", listOf("-std=c++17"))
        if (isMacOs) {
            val frameworks = layout.buildDirectory.dir("objc")
            val buildKit = tasks.register<BuildFramework>("buildKitFramework") {
                source.set(layout.projectDirectory.dir("src/objc"))
                output.set(frameworks)
            }
            val generateKit = tasks.register<GenerateDef>("generateKitDef") {
                dependsOn(":cli:linkDebugExecutable${hostTarget.replaceFirstChar(Char::uppercase)}", buildKit)
                worker.set(natigen)
                libraryName.set("kit")
                platform.set(hostPlatform)
                packageName.set("e2e.kit")
                request.set(
                    provider {
                        """{"contract_version":1,"base_dir":"${frameworks.get().asFile.path}","name":"kit","output":"gen",""" +
                            """"platforms":{"macos":{"driver":"objc","headers":["Kit.framework/Headers/Kit.h"]}}}"""
                    },
                )
                // Nothing is added: the generated .def alone must find and link the framework.
                extraLines.set(emptyList())
                output.set(layout.buildDirectory.file("natigen/kit.def"))
            }
            compilations.getByName("main").cinterops.create("kit") {
                definitionFile.set(generateKit.map { layout.buildDirectory.file("natigen/kit.def").get() })
            }
            // Objective-C++ headers give two files: the Objective-C API and the C++ behind it.
            bind("garage", "e2e.garage", "objcpp", "objc", "Garage.hh", "garage")
            bind("garage_cpp", "e2e.garage.cpp", "objcpp", "objc", "Garage.hh", "garage")
            compile("garageLibrary", "objcpp/Garage.mm", listOf("-std=c++17", "-fobjc-arc"))
        }
    }
    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
    compilerOptions {
        optIn.add("kotlinx.cinterop.ExperimentalForeignApi")
    }
}
