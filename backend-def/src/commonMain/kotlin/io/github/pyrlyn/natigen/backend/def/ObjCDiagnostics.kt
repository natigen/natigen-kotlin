package io.github.pyrlyn.natigen.backend.def

import io.github.pyrlyn.natigen.model.ApiModel
import io.github.pyrlyn.natigen.model.Availability
import io.github.pyrlyn.natigen.model.Diagnostic
import io.github.pyrlyn.natigen.model.Language
import io.github.pyrlyn.natigen.model.NamedKind
import io.github.pyrlyn.natigen.model.OsVersion
import io.github.pyrlyn.natigen.model.Severity
import io.github.pyrlyn.natigen.model.SourceLocation
import io.github.pyrlyn.natigen.model.TypeRef

/**
 * What cinterop loses from Objective-C headers without saying so: members whose types it cannot
 * bind, and availability, so Kotlin can call an API the running system does not have. One
 * diagnostic per declaration, because a system framework has hundreds of such members.
 */
internal object ObjCDiagnostics {
    private const val MAX_NAMES = 5

    private class Api(val name: String, val availability: Availability)

    fun of(model: ApiModel): List<Diagnostic> {
        if (model.language != Language.OBJC) return emptyList()
        val deploymentTarget = OsVersion.ofTarget(model.target)
        return buildList {
            for (declaration in model.objcDeclarations.filterNot { it.availability.unavailable }) {
                val subject = "${declaration.kind.description} '${declaration.name}'"
                val members = declaration.members.filterNot { it.availability.unavailable }
                val dropped = members.filter { member -> (member.parameters + member.result).any { isDropped(it, model) } }
                if (dropped.isNotEmpty()) {
                    val message = "$subject: cinterop drops members whose types it cannot bind: ${list(dropped.map { it.name })}"
                    add(Diagnostic(Severity.WARNING, message, declaration.location))
                }
                val own = Api(declaration.name, declaration.availability)
                if (isNewer(own, deploymentTarget)) {
                    add(newer(subject, listOf(own), deploymentTarget, declaration.location))
                } else {
                    val apis = (members - dropped.toSet()).map { Api(it.name, it.availability) }
                    addAll(availability(subject, apis, deploymentTarget, declaration.location))
                }
                if (declaration.availability.deprecated) add(deprecated(subject, listOf(own), declaration.location))
            }
            val functions = model.functions.filterNot { it.availability.unavailable }
            addAll(availability("functions", functions.map { Api(it.name, it.availability) }, deploymentTarget, location = null))
        }
    }

    /**
     * True when cinterop leaves out a method, property or function that has [type] as a parameter or
     * result. Behind a pointer or in a block the same type only becomes an opaque one.
     */
    fun isDropped(type: TypeRef, model: ApiModel): Boolean {
        var current = type
        val seen = mutableSetOf<String>()
        while (current is TypeRef.Named && current.kind == NamedKind.TYPEDEF && seen.add(current.name)) {
            current = model.typedef(current.name)?.target ?: return false
        }
        return current is TypeRef.Unsupported
    }

    private fun availability(subject: String, apis: List<Api>, deploymentTarget: OsVersion?, location: SourceLocation?): List<Diagnostic> {
        val newer = apis.filter { isNewer(it, deploymentTarget) }
        val deprecated = apis.filter { it.availability.deprecated }
        return listOfNotNull(
            if (newer.isEmpty()) null else newer(subject, newer, deploymentTarget, location),
            if (deprecated.isEmpty()) null else deprecated(subject, deprecated, location),
        )
    }

    private fun isNewer(api: Api, deploymentTarget: OsVersion?): Boolean =
        deploymentTarget != null && api.availability.introduced?.let { it > deploymentTarget } == true

    private fun newer(subject: String, apis: List<Api>, deploymentTarget: OsVersion?, location: SourceLocation?) = Diagnostic(
        Severity.WARNING,
        "$subject: newer than the deployment target $deploymentTarget and not marked in the bindings, check the OS version before use: " +
            list(apis.map { "${it.name} (${it.availability.introduced})" }),
        location,
    )

    private fun deprecated(subject: String, apis: List<Api>, location: SourceLocation?) =
        Diagnostic(Severity.NOTE, "$subject: deprecated and not marked in the bindings: ${list(apis.map { it.name })}", location)

    private fun list(names: List<String>): String =
        names.take(MAX_NAMES).joinToString(", ") + if (names.size > MAX_NAMES) " and ${names.size - MAX_NAMES} more" else ""
}
