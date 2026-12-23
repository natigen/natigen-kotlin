package io.github.pyrlyn.natigen.clang

import kotlin.experimental.ExperimentalNativeApi

/** Operating systems natigen knows how to look for libclang and SDKs on. */
enum class HostOs(
    /** The cinterop `.def` suffix for this OS, as in `compilerOpts.osx`. */
    val defPlatform: String,
) {
    MACOS("osx"),
    LINUX("linux"),
    WINDOWS("mingw"),
}

/** The OS and CPU natigen runs on; tests pass their own. */
data class HostPlatform(val os: HostOs, val arch: String) {
    /** True when [triple] names this host's operating system. */
    fun sameOs(triple: TargetTriple): Boolean = when (os) {
        HostOs.MACOS -> triple.os == TargetTriple.TargetOs.MACOS
        HostOs.LINUX -> triple.os == TargetTriple.TargetOs.LINUX
        HostOs.WINDOWS -> triple.os == TargetTriple.TargetOs.WINDOWS
    }

    companion object {
        @OptIn(ExperimentalNativeApi::class)
        fun current(): HostPlatform {
            val os = when (Platform.osFamily) {
                OsFamily.MACOSX -> HostOs.MACOS
                OsFamily.WINDOWS -> HostOs.WINDOWS
                else -> HostOs.LINUX
            }
            val arch = when (Platform.cpuArchitecture) {
                CpuArchitecture.ARM64 -> "aarch64"
                CpuArchitecture.X64 -> "x86_64"
                else -> Platform.cpuArchitecture.name.lowercase()
            }
            return HostPlatform(os, arch)
        }
    }
}

/** The parts of a clang target triple natigen cares about. */
data class TargetTriple(val arch: String, val os: TargetOs, val simulator: Boolean) {
    enum class TargetOs { MACOS, IOS, TVOS, WATCHOS, VISIONOS, LINUX, WINDOWS, ANDROID, OTHER }

    val isApple: Boolean get() = os in APPLE

    /** The platform name in clang's availability attributes; null outside Apple targets. */
    val availabilityPlatform: String? get() = os.name.lowercase().takeIf { isApple }

    companion object {
        private val APPLE = setOf(TargetOs.MACOS, TargetOs.IOS, TargetOs.TVOS, TargetOs.WATCHOS, TargetOs.VISIONOS)

        /** Reads `arm64-apple-ios17.0-simulator`, `x86_64-unknown-linux-gnu`, `x86_64-w64-mingw32` and friends. */
        fun parse(triple: String): TargetTriple {
            val parts = triple.lowercase().split('-')
            val arch = when (val first = parts.first()) {
                "arm64" -> "aarch64"
                "amd64" -> "x86_64"
                else -> first
            }
            val rest = parts.drop(1)
            val os = when {
                rest.any { it.startsWith("macos") || it.startsWith("darwin") } -> TargetOs.MACOS
                rest.any { it.startsWith("ios") } -> TargetOs.IOS
                rest.any { it.startsWith("tvos") } -> TargetOs.TVOS
                rest.any { it.startsWith("watchos") } -> TargetOs.WATCHOS
                rest.any { it.startsWith("xros") || it.startsWith("visionos") } -> TargetOs.VISIONOS
                rest.any { it.startsWith("android") } -> TargetOs.ANDROID
                rest.any { it.startsWith("linux") } -> TargetOs.LINUX
                rest.any { it.startsWith("windows") || it.startsWith("mingw") || it.startsWith("w64") } -> TargetOs.WINDOWS
                else -> TargetOs.OTHER
            }
            return TargetTriple(arch, os, simulator = rest.lastOrNull() == "simulator")
        }
    }
}
