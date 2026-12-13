package io.github.pyrlyn.natigen.clang

import io.github.pyrlyn.natigen.clang.TargetTriple.TargetOs
import io.github.pyrlyn.natigen.discovery.CompilerFlags
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

class SysrootException(message: String) : Exception(message)

/**
 * The sysroot clang parses against. [path] is null when clang should use the host's own
 * headers. [source] says which rule chose it; [warning] explains a missing sysroot that will
 * probably make parsing fail, and how to fix it.
 */
data class Sysroot(val path: String?, val source: String, val warning: String? = null)

/**
 * Chooses the sysroot. The first rule that applies wins:
 *
 * 1. `--sysroot` (or `sysroot` in natigen.toml); it must exist.
 * 2. `-isysroot`/`--sysroot` among the compiler flags.
 * 3. Apple targets (and no target on a macOS host): `SDKROOT`, then
 *    `xcrun --show-sdk-path` for macOS, `xcrun --sdk <sdk> --show-sdk-path` for the SDK of
 *    other targets (`iphoneos`, `iphonesimulator`, ...). libclang does not find the SDK on its own.
 * 4. A Linux target that is not the host: the sysroot Kotlin/Native itself uses for that target,
 *    from `~/.konan/dependencies` (or `$KONAN_DATA_DIR/dependencies`), newest first. cinterop
 *    parses against the same headers.
 * 5. A non-MSVC Windows target that is not the host: the MinGW-w64 sysroot Kotlin/Native itself uses for
 *    `mingwX64`, from `~/.konan/dependencies/msys2-mingw-w64-x86_64-*` (or
 *    `$KONAN_DATA_DIR/dependencies`), newest first. It carries the Win32 API headers (`windows.h`,
 *    `winuser.h`, ...) that cinterop parses for `mingwX64`. Only x86_64 exists: Kotlin/Native has
 *    no Windows ARM64 target.
 * 6. Otherwise the host's headers.
 *
 * The sysroot is used for parsing only and is never written to the `.def`: cinterop brings
 * its own for every target.
 */
class SysrootResolver(
    private val host: HostPlatform = HostPlatform.current(),
    private val environment: (String) -> String? = ::environment,
    private val isDirectory: (String) -> Boolean = { SystemFileSystem.metadataOrNull(Path(it))?.isDirectory == true },
    private val listDirectory: (String) -> List<String> = { directory ->
        runCatching { SystemFileSystem.list(Path(directory)).map { it.name } }.getOrDefault(emptyList())
    },
    private val xcrunSdkPath: (sdk: String) -> String? = { sdk -> runForOutput(xcrunCommand(sdk)) },
) {
    fun resolve(explicit: String?, flags: CompilerFlags, target: String?): Sysroot {
        explicit?.let {
            if (!isDirectory(it)) throw SysrootException("--sysroot: no such directory: $it")
            return Sysroot(it, "--sysroot")
        }
        flags.sysroot?.let { return Sysroot(it, "-isysroot in the compiler flags") }
        val effectiveTarget = target ?: flags.target
        val triple = effectiveTarget?.let(TargetTriple::parse)
        if (triple?.isApple ?: (host.os == HostOs.MACOS)) return apple(triple)
        val isHost = triple != null && triple.arch == host.arch && host.sameOs(triple)
        if (triple != null && triple.os == TargetOs.LINUX && !isHost) return kotlinNativeLinux(triple)
        if (triple != null && triple.os == TargetOs.WINDOWS && !isHost) {
            if (effectiveTarget.substringAfterLast('-').matches(MSVC_ENVIRONMENT)) {
                return Sysroot(null, "explicit MSVC target", "pass --sysroot or supply Microsoft SDK include paths for MSVC")
            }
            return kotlinNativeMingw(triple)
        }
        return Sysroot(null, "host headers")
    }

    private fun apple(triple: TargetTriple?): Sysroot {
        environment(SDKROOT)?.let { return Sysroot(it, SDKROOT) }
        val sdk = triple?.let(::appleSdk) ?: MACOS_SDK
        if (host.os != HostOs.MACOS) {
            return Sysroot(null, "host headers", "Apple SDKs exist only on macOS; pass --sysroot <SDK directory> to parse for $sdk")
        }
        val path = xcrunSdkPath(sdk)
            ?: return Sysroot(null, "host headers", "xcrun found no $sdk SDK; install Xcode or the command line tools (`xcode-select --install`), or pass --sysroot")
        return Sysroot(path, xcrunCommand(sdk).removeSuffix(" --show-sdk-path"))
    }

    private fun appleSdk(triple: TargetTriple): String = when (triple.os) {
        TargetOs.IOS -> if (triple.simulator) "iphonesimulator" else "iphoneos"
        TargetOs.TVOS -> if (triple.simulator) "appletvsimulator" else "appletvos"
        TargetOs.WATCHOS -> if (triple.simulator) "watchsimulator" else "watchos"
        TargetOs.VISIONOS -> if (triple.simulator) "xrsimulator" else "xros"
        else -> MACOS_SDK
    }

    private fun kotlinNativeLinux(triple: TargetTriple): Sysroot {
        val gnuTriple = "${triple.arch}-unknown-linux-gnu"
        val dependencies = (environment(KONAN_DATA_DIR) ?: environment("HOME")?.let { "$it/.konan" })?.let { "$it/dependencies" }
        val sysroot = dependencies?.let { directory ->
            listDirectory(directory).filter { it.startsWith("$gnuTriple-gcc-") }
                .sortedWith(LibclangLocator.VERSION_DESCENDING)
                .map { "$directory/$it/$gnuTriple/sysroot" }
                .firstOrNull(isDirectory)
        }
        return if (sysroot != null) {
            Sysroot(sysroot, "Kotlin/Native sysroot for $gnuTriple")
        } else {
            Sysroot(
                null,
                "host headers",
                "no sysroot for $gnuTriple: pass --sysroot, or build any Kotlin/Native target for it once so that it " +
                    "downloads one into ~/.konan/dependencies",
            )
        }
    }

    private fun kotlinNativeMingw(triple: TargetTriple): Sysroot {
        if (triple.arch != MINGW_ARCH) {
            return Sysroot(null, "host headers", "Kotlin/Native has no ${triple.arch} Windows target; pass --sysroot <MinGW-w64 sysroot> to parse for it")
        }
        val sysroot = konanDependencies()?.let { directory ->
            listDirectory(directory).filter { it.startsWith(MINGW_SYSROOT_PREFIX) }
                .sortedWith(LibclangLocator.VERSION_DESCENDING)
                .map { "$directory/$it" }
                .firstOrNull { isDirectory("$it/$MINGW_TRIPLE/include") }
        }
        return if (sysroot != null) {
            Sysroot(sysroot, "Kotlin/Native MinGW-w64 sysroot for $MINGW_TRIPLE")
        } else {
            Sysroot(
                null,
                "host headers",
                "no MinGW-w64 sysroot for $MINGW_TRIPLE: pass --sysroot, or build any Kotlin/Native mingwX64 target once so that it " +
                    "downloads ${MINGW_SYSROOT_PREFIX}* into ~/.konan/dependencies",
            )
        }
    }

    private fun konanDependencies(): String? =
        (environment(KONAN_DATA_DIR) ?: environment("HOME")?.let { "$it/.konan" } ?: environment("USERPROFILE")?.let { "$it/.konan" })
            ?.let { "$it/dependencies" }

    companion object {
        private const val SDKROOT = "SDKROOT"
        private const val KONAN_DATA_DIR = "KONAN_DATA_DIR"
        private const val MACOS_SDK = "macosx"

        /** The clang triple of Kotlin/Native's `mingwX64` target. */
        const val MINGW_TRIPLE = "x86_64-w64-mingw32"
        private val MSVC_ENVIRONMENT = Regex("msvc[0-9.]*")
        private const val MINGW_ARCH = "x86_64"
        private const val MINGW_SYSROOT_PREFIX = "msys2-mingw-w64-x86_64-"

        /**
         * The macOS SDK is asked for without `--sdk`: that is the SDK `xcode-select` and the clang
         * driver use, while `--sdk macosx` may pick another installed Xcode and then headers taken
         * from the active SDK no longer look like system headers.
         */
        private fun xcrunCommand(sdk: String): String =
            if (sdk == MACOS_SDK) "xcrun --show-sdk-path" else "xcrun --sdk $sdk --show-sdk-path"
    }
}
