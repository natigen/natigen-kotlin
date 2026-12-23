package io.github.pyrlyn.natigen.bridge

import io.github.pyrlyn.natigen.model.Diagnostic
import io.github.pyrlyn.natigen.model.EnumDecl
import io.github.pyrlyn.natigen.model.SourceLocation

/**
 * One line of generated code that can be left out on its own. [subject] names what it binds in
 * diagnostics; null when leaving it out needs no explanation. Lines with the same [block] belong
 * together; without the one that [opensBlock] the others make no sense either.
 */
data class BridgeItem(
    val code: String,
    val subject: String?,
    val location: SourceLocation,
    val block: String? = null,
    val opensBlock: Boolean = false,
)

/**
 * Declarations cinterop can bind in place of ones it cannot, as the body of a `.def`. cinterop
 * compiles the body, so nothing here needs a library of its own.
 */
data class Bridge(
    val prologue: List<String>,
    val items: List<BridgeItem>,
    val epilogue: List<String>,
    /** The enums of the body, for cinterop's `strictEnums` and `nonStrictEnums`. */
    val enums: List<EnumDecl>,
    val diagnostics: List<Diagnostic>,
    /** The [enums] that the headers mark as sets of flags; null when only the values can tell. */
    val flagEnums: Set<String>? = null,
) {
    fun render(): String = (prologue + items.map { it.code } + epilogue).joinToString("\n", postfix = "\n")

    /** This bridge without [failures], the items that do not compile, each with the reason. */
    fun without(failures: Map<BridgeItem, String>): Bridge {
        val blocks = failures.keys.filter { it.opensBlock }.map { it.block }.toSet()
        val dropped = failures.filterKeys { it.opensBlock || it.block !in blocks }.mapNotNull { (item, reason) ->
            item.subject?.let { CppBridge.notBridged(it, reason, item.location) }
        }
        return copy(items = items.filterNot { it in failures || (it.block != null && it.block in blocks) }, diagnostics = diagnostics + dropped)
    }
}
