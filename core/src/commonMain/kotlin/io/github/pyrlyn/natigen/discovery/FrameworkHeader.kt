package io.github.pyrlyn.natigen.discovery

/** Directories the compiler already searches for frameworks: the user's `-F` and the SDK's own. */
class FrameworkSearch(val directories: List<String>) {
    companion object {
        /**
         * The SDK links WebKit, JavaScriptCore and other separately updated frameworks into its
         * `Cryptexes`, so their resolved paths are outside the usual directory.
         */
        fun sdkDirectories(sysroot: String): List<String> =
            listOf("$sysroot/System/Library/Frameworks", "$sysroot/System/Cryptexes/OS/System/Library/Frameworks")
    }
}

/**
 * A header inside an Apple framework bundle. Umbrella frameworks nest others
 * (`ApplicationServices.framework/.../HIServices.framework/Headers/X.h`): headers are included by
 * the inner name, but only the outer framework may be linked.
 */
data class FrameworkHeader(
    /** `HIServices/X.h`. */
    val includeName: String,
    /** The name for `-framework`: `ApplicationServices`. */
    val linkName: String,
    /** The directory that holds the outer framework. */
    val directory: String,
) {
    companion object {
        private val OUTER = Regex("""^(.*?)/([^/]+)\.framework/""")
        private val INNER = Regex("""^.*/([^/]+)\.framework/(?:Versions/[^/]+/)?(?:Private)?Headers/(.*)$""")

        /** Null when [path] is not in a framework's `Headers` directory. */
        fun parse(path: String): FrameworkHeader? {
            val inner = INNER.find(path) ?: return null
            val outer = OUTER.find(path) ?: return null
            val (name, header) = inner.destructured
            return FrameworkHeader("$name/$header", outer.groupValues[2], outer.groupValues[1].ifEmpty { "/" })
        }
    }
}
