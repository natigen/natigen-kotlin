package io.github.pyrlyn.natigen.worker

import io.github.pyrlyn.natigen.ExitCode
import io.github.pyrlyn.natigen.Invocation
import io.github.pyrlyn.natigen.clang.SysrootResolver
import io.github.pyrlyn.natigen.discovery.CompilerFlags
import io.github.pyrlyn.natigen.model.Language

/** A request the worker refuses, with the contract exit code to answer it with. */
class RequestException(val exitCode: Int, message: String) : Exception(message)

/** One platform to generate: what to call the generator with. */
class Job(val platform: String, val invocation: Invocation)

/**
 * A request in the shared natigen schema (vendored as contract/request.schema.json).
 * natigen-kotlin supports the c and objc drivers (cinterop .def) and the jvm driver (Java FFM
 * bindings of the same C headers). Every other driver, and every field it cannot
 * honour, is refused with exit code 3 and named in the diagnostic; nothing is ignored.
 */
class WorkerRequest(val baseDir: String, val name: String, val output: String, val jobs: List<Job>) {
    companion object {
        val TOP_LEVEL = setOf("contract_version", "base_dir", "name", "output", "facade", "platforms", "fixups", "verify")
        val REQUIRED = listOf("contract_version", "base_dir", "name", "output", "platforms")
        val PLATFORMS = listOf("android", "ios", "macos", "windows", "linux", "web")
        val DRIVERS = setOf("c", "objc", "swift", "jvm", "winmd", "dts", "dbus")
        val PLATFORM_FIELDS = setOf(
            "driver", "inherit", "headers", "compiler_options", "sysroot", "framework_paths", "xml", "deps",
            "include", "compile_sdk", "module", "sources", "kotlin", "wrapper", "build",
        )
        val SUPPORTED_PLATFORM_FIELDS = setOf("driver", "headers", "compiler_options", "sysroot", "framework_paths")
        val UNSUPPORTED_TOP_LEVEL = listOf("facade", "fixups", "verify")

        /**
         * The clang target a platform is parsed for when its compiler_options name none. Only
         * `windows` has one, Kotlin/Native's `mingwX64`: `windows.h` exists only in a MinGW-w64 or
         * Windows SDK sysroot, so a Windows platform must never fall back to the host's headers.
         * The sysroot then comes from Kotlin/Native's own MinGW-w64 distribution. Every other
         * platform keeps the host target, as before.
         */
        val PLATFORM_TARGETS = mapOf("windows" to SysrootResolver.MINGW_TRIPLE)

        /**
         * The clang targets of the objc driver, with the deployment targets of Kotlin/Native 2.5.0
         * (`minVersion.*` in its konan.properties): cinterop parses for the same ones, and natigen
         * compares API availability with them. `-target` in compiler_options overrides them.
         */
        val OBJC_TARGETS = mapOf("macos" to "arm64-apple-macos12.0", "ios" to "arm64-apple-ios15.0")

        /** natigen-kotlin's backend for each driver it supports, and the generated file's extension. */
        val BACKENDS = mapOf("c" to ("def" to ".def"), "objc" to ("def" to ".def"), "jvm" to ("jvm" to ".java"))

        private val BAD = ExitCode.USAGE.code
        private val UNSUPPORTED = ExitCode.UNSUPPORTED.code

        fun parse(input: String): WorkerRequest {
            if (input.startsWith("\uFEFF")) throw RequestException(BAD, "the request starts with a byte order mark")
            val doc = try {
                Json.parse(input)
            } catch (e: JsonException) {
                throw RequestException(BAD, "the request is not JSON: ${e.message}")
            } as? Map<*, *> ?: throw RequestException(BAD, "the request is not a JSON object")
            (doc.keys - TOP_LEVEL).firstOrNull()?.let { throw RequestException(BAD, "unknown field '$it'") }
            REQUIRED.firstOrNull { it !in doc }?.let { throw RequestException(BAD, "missing required field '$it'") }
            if (doc["contract_version"] != CONTRACT_VERSION) {
                throw RequestException(BAD, "contract_version ${doc["contract_version"]} is not supported; natigen-kotlin speaks $CONTRACT_VERSION")
            }
            val baseDir = string(doc, "base_dir")
            if (!isAbsolute(baseDir) || '\\' in baseDir) throw RequestException(BAD, "base_dir must be an absolute path with forward slashes")
            val name = string(doc, "name")
            val output = string(doc, "output").trimEnd('/')
            if (name.isEmpty() || '/' in name || '\\' in name) throw RequestException(BAD, "name must be a non-empty file-name stem")
            if (output.isEmpty() || '\\' in output || isAbsolute(output) || output.split('/').any { it == ".." }) {
                throw RequestException(BAD, "output must be a relative path with forward slashes inside base_dir")
            }
            val platforms = doc["platforms"] as? Map<*, *> ?: throw RequestException(BAD, "platforms must be an object")
            (platforms.keys - PLATFORMS.toSet()).firstOrNull()?.let { throw RequestException(BAD, "unknown platform '$it'") }
            UNSUPPORTED_TOP_LEVEL.firstOrNull { it in doc }?.let {
                throw RequestException(UNSUPPORTED, "'$it' is not supported by natigen-kotlin")
            }
            val jobs = PLATFORMS.filter { it in platforms }.map { platform ->
                val entry = platforms[platform] as? Map<*, *> ?: throw RequestException(BAD, "platforms.$platform must be an object")
                job(platform, entry, baseDir, name, output)
            }
            return WorkerRequest(baseDir, name, output, jobs)
        }

        private fun job(platform: String, entry: Map<*, *>, baseDir: String, name: String, output: String): Job {
            val at = "platforms.$platform"
            (entry.keys - PLATFORM_FIELDS).firstOrNull()?.let { throw RequestException(BAD, "$at: unknown field '$it'") }
            val driver = entry["driver"] ?: throw RequestException(UNSUPPORTED, "$at: no driver; natigen-kotlin needs driver c, objc or jvm")
            if (driver !is String || driver !in DRIVERS) throw RequestException(BAD, "$at.driver: unknown driver '$driver'")
            val (backend, extension) = BACKENDS[driver]
                ?: throw RequestException(UNSUPPORTED, "$at.driver: driver '$driver' is not supported by natigen-kotlin (supported: c, objc, jvm)")
            val objc = driver == "objc"
            if (objc && platform !in OBJC_TARGETS) {
                throw RequestException(UNSUPPORTED, "$at.driver: driver 'objc' works only for ${OBJC_TARGETS.keys.joinToString(" and ")}")
            }
            (entry.keys - SUPPORTED_PLATFORM_FIELDS).firstOrNull()?.let {
                throw RequestException(UNSUPPORTED, "$at.$it is not supported by natigen-kotlin")
            }
            val headers = strings(entry, "headers", at)
            if (headers.isEmpty()) throw RequestException(BAD, "$at.headers: driver $driver needs at least one header")
            val resolve = { p: String -> if (isAbsolute(p)) p else "$baseDir/$p" }
            val frameworks = strings(entry, "framework_paths", at).map { "-F" + resolve(it) }
            val compilerOptions = frameworks + strings(entry, "compiler_options", at)
            val target = if (CompilerFlags(compilerOptions).target != null) null else (if (objc) OBJC_TARGETS else PLATFORM_TARGETS)[platform]
            val sysroot = entry["sysroot"]?.let { it as? String ?: throw RequestException(BAD, "$at.sysroot must be a string") }
            return Job(
                platform,
                Invocation(
                    inputs = headers.map(resolve),
                    output = "$output/$platform/$name$extension",
                    backend = backend,
                    compilerOptions = compilerOptions,
                    target = target,
                    libclang = null,
                    language = if (objc) Language.OBJC else null,
                    include = emptyList(),
                    exclude = emptyList(),
                    check = false,
                    backendOptions = emptyMap(),
                    sysroot = sysroot?.let(resolve),
                ),
            )
        }

        private fun string(doc: Map<*, *>, key: String): String =
            doc[key] as? String ?: throw RequestException(BAD, "$key must be a string")

        private fun strings(entry: Map<*, *>, key: String, at: String): List<String> {
            val value = entry[key] ?: return emptyList()
            val list = value as? List<*> ?: throw RequestException(BAD, "$at.$key must be an array of strings")
            return list.map { it as? String ?: throw RequestException(BAD, "$at.$key must be an array of strings") }
        }

        fun isAbsolute(p: String): Boolean =
            p.startsWith("/") || (p.length >= 3 && p[0].isLetter() && p[1] == ':' && p[2] == '/')
    }
}
