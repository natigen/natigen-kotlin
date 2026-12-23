package io.github.pyrlyn.natigen.model

enum class ObjCKind(val description: String) {
    CLASS("class"),
    PROTOCOL("protocol"),
    CATEGORY("category"),
}

/**
 * An Objective-C class, protocol or category. A category's [name] is `Class(Category)`.
 * Nullability and ownership are not modelled: cinterop reads them from the headers itself.
 */
data class ObjCDeclaration(
    override val name: String,
    val kind: ObjCKind,
    val superclass: String?,
    val protocols: List<String>,
    val members: List<ObjCMember>,
    val availability: Availability,
    override val location: SourceLocation,
    override val documentation: Documentation? = null,
) : Declaration

enum class ObjCMemberKind(val prefix: String) {
    INSTANCE_METHOD("-"),
    CLASS_METHOD("+"),
    PROPERTY("@"),
}

/** A method, named by its selector, or a property, whose type is [result]. */
data class ObjCMember(
    val name: String,
    val kind: ObjCMemberKind,
    val result: TypeRef,
    val parameters: List<TypeRef>,
    val variadic: Boolean,
    /** Declared after `@optional` in a protocol. */
    val optional: Boolean,
    val availability: Availability,
    val location: SourceLocation,
)

/** An operating system version; missing parts are 0. */
data class OsVersion(val major: Int, val minor: Int = 0, val patch: Int = 0) : Comparable<OsVersion> {
    override fun compareTo(other: OsVersion): Int = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })

    override fun toString(): String = if (patch == 0) "$major.$minor" else "$major.$minor.$patch"

    companion object {
        private val IN_TRIPLE = Regex("""-(?:macosx?|ios|tvos|watchos|xros|visionos)(\d+)(?:\.(\d+))?(?:\.(\d+))?""")

        /** The deployment target in a clang triple such as `arm64-apple-macosx12.0.0`. */
        fun ofTarget(triple: String): OsVersion? = IN_TRIPLE.find(triple)?.groupValues?.drop(1)
            ?.map { it.toIntOrNull() ?: 0 }?.let { (major, minor, patch) -> OsVersion(major, minor, patch) }
    }
}

/** What `API_AVAILABLE`, `API_DEPRECATED` and `API_UNAVAILABLE` say about the platform being parsed. */
data class Availability(val introduced: OsVersion? = null, val deprecated: Boolean = false, val unavailable: Boolean = false) {
    companion object {
        val ALWAYS = Availability()
    }
}
