package io.github.pyrlyn.natigen.clang

import io.github.pyrlyn.natigen.clang.native.CXCursor
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getRawCommentText
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getBriefCommentText
import io.github.pyrlyn.natigen.model.Documentation
import io.github.pyrlyn.natigen.clang.native.CXFileVar
import io.github.pyrlyn.natigen.clang.native.CXSourceLocation
import io.github.pyrlyn.natigen.clang.native.CXString
import io.github.pyrlyn.natigen.clang.native.CXTranslationUnit
import io.github.pyrlyn.natigen.clang.native.CXType
import io.github.pyrlyn.natigen.clang.native.ng_children
import io.github.pyrlyn.natigen.clang.native.ng_cursor_tokens
import io.github.pyrlyn.natigen.clang.native.ng_disposeString
import io.github.pyrlyn.natigen.clang.native.ng_free
import io.github.pyrlyn.natigen.clang.native.ng_getCString
import io.github.pyrlyn.natigen.clang.native.ng_getCursorKind
import io.github.pyrlyn.natigen.clang.native.ng_getCursorSpelling
import io.github.pyrlyn.natigen.clang.native.ng_getCursorUSR
import io.github.pyrlyn.natigen.clang.native.ng_getFileLocation
import io.github.pyrlyn.natigen.clang.native.ng_getFileName
import io.github.pyrlyn.natigen.clang.native.ng_getTypeSpelling
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.CValue
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readValue
import kotlinx.cinterop.toKString
import kotlinx.cinterop.useContents
import kotlinx.cinterop.value
import io.github.pyrlyn.natigen.clang.native.ng_introduced
import io.github.pyrlyn.natigen.model.OsVersion
import kotlinx.cinterop.IntVar

internal typealias Cursor = CValue<CXCursor>
internal typealias ClangType = CValue<CXType>

/** Reads a libclang string and disposes it. */
internal fun CValue<CXString>.consume(): String {
    val text = ng_getCString(this)?.toKString().orEmpty()
    ng_disposeString(this)
    return text
}

internal val Cursor.kind: UInt get() = ng_getCursorKind(this)

internal fun Cursor.documentation(): Documentation? = Documentation.fromClang(
    ng_Cursor_getRawCommentText(this).consume(), ng_Cursor_getBriefCommentText(this).consume(),
)

internal val Cursor.spelling: String get() = ng_getCursorSpelling(this).consume()

internal val ClangType.kind: UInt get() = useContents { kind }

internal val ClangType.spelling: String get() = ng_getTypeSpelling(this).consume()

internal fun Cursor.children(): List<Cursor> = memScoped {
    val out = alloc<CPointerVar<CXCursor>>()
    val count = ng_children(this@children, out.ptr).toInt()
    val items = out.value ?: return emptyList()
    try {
        List(count) { items[it].readValue() }
    } finally {
        ng_free(items)
    }
}

/**
 * Whether a function has C linkage. Its USR says so, unlike the tokens of the `extern "C"` around
 * it, which often come from a macro (`G_BEGIN_DECLS`, `FOUNDATION_EXPORT`).
 */
internal val Cursor.hasCLinkage: Boolean get() = ng_getCursorUSR(this).consume().endsWith("@F@$spelling")

/** The cursor's tokens joined by single spaces, e.g. `FLAG_A 1 << 0` for a macro definition. */
internal fun Cursor.tokens(unit: CXTranslationUnit): String {
    val text = ng_cursor_tokens(unit, this) ?: return ""
    try {
        return text.toKString()
    } finally {
        ng_free(text)
    }
}

/** The version of [platform] that introduced [cursor], from its availability attributes. */
internal fun introduced(cursor: Cursor, platform: String): OsVersion? = memScoped {
    val (major, minor, patch) = List(3) { alloc<IntVar>() }
    if (ng_introduced(cursor, platform, major.ptr, minor.ptr, patch.ptr) == 0) return null
    OsVersion(major.value, minor.value, patch.value)
}

/** File, line and column of [location] after macro expansion; null for built-in declarations. */
internal fun fileLocation(location: CValue<CXSourceLocation>): Triple<String, Int, Int>? = memScoped {
    val file = alloc<CXFileVar>()
    val line = alloc<UIntVar>()
    val column = alloc<UIntVar>()
    ng_getFileLocation(location, file.ptr, line.ptr, column.ptr, null)
    val handle = file.value ?: return null
    Triple(ng_getFileName(handle).consume(), line.value.toInt(), column.value.toInt())
}
