package io.github.pyrlyn.natigen.discovery

/** Reads the include-related settings out of a list of clang flags (both `-Idir` and `-I dir` forms). */
class CompilerFlags(val flags: List<String>) {
    val includeDirectories: List<String> get() = values(INCLUDE)

    val systemIncludeDirectories: List<String> get() = values(SYSTEM_INCLUDE)

    val frameworkDirectories: List<String> get() = values(FRAMEWORK)

    val sysroot: String? get() = (values(SYSROOT) + values(SYSROOT_LONG)).lastOrNull()

    val target: String? get() = (values(TARGET) + values(TARGET_LONG)).lastOrNull()

    /** [flags] without the ones clang accepts for C++ only and rejects in an Objective-C `.def`. */
    val withoutCpp: List<String> get() = flags.filterNot { it.startsWith("-std=c++") || it.startsWith("-std=gnu++") || it.startsWith("-stdlib=") }

    private fun values(flag: String): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < flags.size) {
            val current = flags[i]
            when {
                current == flag && i + 1 < flags.size -> {
                    result += flags[i + 1]
                    i++
                }
                current.startsWith("$flag=") -> result += current.removePrefix("$flag=")
                flag.length == SHORT_FLAG_LENGTH && current.startsWith(flag) && current.length > flag.length ->
                    result += current.removePrefix(flag)
            }
            i++
        }
        return result
    }

    companion object {
        private const val INCLUDE = "-I"
        private const val FRAMEWORK = "-F"
        private const val SYSTEM_INCLUDE = "-isystem"
        private const val SYSROOT = "-isysroot"
        private const val SYSROOT_LONG = "--sysroot"
        private const val TARGET = "-target"
        private const val TARGET_LONG = "--target"

        /** One-letter flags such as `-I` also accept the value glued on: `-Iinclude`. */
        private const val SHORT_FLAG_LENGTH = 2

        /** [base] followed by the single-token [extra] flags it does not already contain, in order. */
        fun merge(base: List<String>, extra: List<String>): List<String> {
            val result = base.toMutableList()
            for (flag in extra) if (flag !in result) result += flag
            return result
        }
    }
}
