package com.embarrasdf.gradle.plugin

import groovy.json.JsonOutput
import java.io.File

/** The schema that detekt's reports name. Its merge task fails if the reports name different ones. */
private const val DetektSarifSchema =
    "https://docs.oasis-open.org/sarif/sarif/v2.1.0/errata01/os/schemas/sarif-schema-2.1.0.json"

internal data class SarifRule(
    val id: String,
    val name: String,
    val description: String,
)

/** @param path the file's path from the root project */
internal data class SarifFinding(
    val rule: SarifRule,
    val message: String,
    val path: String,
    val line: Int,
    val column: Int,
)

/** A report in the format of detekt's, so that CI can collect it with them. */
internal fun sarifReport(
    tool: String,
    rules: List<SarifRule>,
    findings: List<SarifFinding>,
): String {
    val driver = mapOf(
        "name" to tool,
        "rules" to rules.map { rule ->
            mapOf("id" to rule.id, "name" to rule.name, "shortDescription" to mapOf("text" to rule.description))
        },
    )
    val results = findings.map { finding ->
        val location = mapOf(
            "artifactLocation" to mapOf("uri" to finding.path, "uriBaseId" to "%SRCROOT%"),
            "region" to mapOf("startLine" to finding.line, "startColumn" to finding.column),
        )
        mapOf(
            "ruleId" to finding.rule.id,
            "level" to "error",
            "message" to mapOf("text" to finding.message),
            "locations" to listOf(mapOf("physicalLocation" to location)),
        )
    }
    val report = mapOf(
        "\$schema" to DetektSarifSchema,
        "version" to "2.1.0",
        "runs" to listOf(mapOf("tool" to mapOf("driver" to driver), "results" to results)),
    )
    return JsonOutput.toJson(report)
}

/** The findings as `file:line:column: message [rule]` lines, which IDEs and terminals link to the file. */
internal fun List<SarifFinding>.toConsoleList(rootDir: File): String = joinToString("\n") {
    "  ${rootDir.resolve(it.path)}:${it.line}:${it.column}: ${it.message} [${it.rule.name}]"
}
