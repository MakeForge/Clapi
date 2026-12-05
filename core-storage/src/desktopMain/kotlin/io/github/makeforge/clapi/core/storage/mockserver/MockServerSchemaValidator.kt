package io.github.makeforge.clapi.core.storage.mockserver

import com.networknt.schema.InputFormat
import com.networknt.schema.Schema
import com.networknt.schema.SchemaRegistry
import com.networknt.schema.SpecificationVersion
import io.github.makeforge.clapi.core.model.mockserver.CLAPI_MOCK_SCHEMA_VERSION
import io.github.makeforge.clapi.core.model.mockserver.MockValidationIssue
import io.github.makeforge.clapi.core.model.mockserver.MockValidationSeverity

actual class MockServerSchemaValidator actual constructor() {
    companion object {
        private val sharedSchema: Schema by lazy {
            val stream = MockServerSchemaValidator::class.java.getResourceAsStream("/mockserver/clapi_mock_v1.0.0.json")
                ?: error("Embedded Clapi Mock v1.0.0 schema resource not found at /mockserver/clapi_mock_v1.0.0.json")
            val registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_7)
            stream.use { registry.getSchema(it) }
        }

        private val JSON_VERSION_REGEX = Regex(""""clapiMock"\s*:\s*"([^"]*)"""")
        private val YAML_VERSION_REGEX = Regex("""(?m)^\s*clapiMock\s*:\s*['"]?([^\s'"#]+)['"]?""")

        fun loadRawSchemaJson(): String {
            val stream = MockServerSchemaValidator::class.java.getResourceAsStream("/mockserver/clapi_mock_v1.0.0.json")
                ?: error("Embedded Clapi Mock v1.0.0 schema resource not found at /mockserver/clapi_mock_v1.0.0.json")
            return stream.bufferedReader().use { it.readText() }
        }
    }

    private val schema: Schema get() = sharedSchema

    actual fun loadRawSchemaJson(): String = Companion.loadRawSchemaJson()

    actual fun validateJson(rawJson: String): List<MockValidationIssue> {
        return try {
            val issues = schema.validate(rawJson, InputFormat.JSON).map { err ->
                MockValidationIssue(
                    path = err.instanceLocation.toString().ifBlank { "$" },
                    message = err.message ?: "Schema validation failed",
                    severity = MockValidationSeverity.ERROR,
                    keyword = err.keyword,
                )
            }.toMutableList()

            val version = JSON_VERSION_REGEX.find(rawJson)?.groupValues?.get(1)
            if (version != null && version != CLAPI_MOCK_SCHEMA_VERSION && issues.none { it.path.contains("clapiMock") }) {
                issues.add(
                    MockValidationIssue(
                        path = "$.clapiMock",
                        message = "clapiMock version '$version' is unsupported. Only '$CLAPI_MOCK_SCHEMA_VERSION' is supported.",
                        severity = MockValidationSeverity.ERROR,
                        keyword = "const",
                    )
                )
            }
            issues
        } catch (e: Exception) {
            listOf(
                MockValidationIssue(
                    path = "$",
                    message = e.message ?: "Invalid JSON payload",
                    line = 1,
                    column = 1,
                    severity = MockValidationSeverity.ERROR,
                    keyword = "syntax",
                )
            )
        }
    }

    actual fun validateYaml(rawYaml: String): List<MockValidationIssue> {
        return try {
            val issues = schema.validate(rawYaml, InputFormat.YAML).map { err ->
                MockValidationIssue(
                    path = err.instanceLocation.toString().ifBlank { "$" },
                    message = err.message ?: "Schema validation failed",
                    severity = MockValidationSeverity.ERROR,
                    keyword = err.keyword,
                )
            }.toMutableList()

            val version = YAML_VERSION_REGEX.find(rawYaml)?.groupValues?.get(1)
            if (version != null && version != CLAPI_MOCK_SCHEMA_VERSION && issues.none { it.path.contains("clapiMock") }) {
                issues.add(
                    MockValidationIssue(
                        path = "$.clapiMock",
                        message = "clapiMock version '$version' is unsupported. Only '$CLAPI_MOCK_SCHEMA_VERSION' is supported.",
                        severity = MockValidationSeverity.ERROR,
                        keyword = "const",
                    )
                )
            }
            issues
        } catch (e: Exception) {
            listOf(
                MockValidationIssue(
                    path = "$",
                    message = e.message ?: "Invalid YAML payload",
                    line = 1,
                    column = 1,
                    severity = MockValidationSeverity.ERROR,
                    keyword = "syntax",
                )
            )
        }
    }
}
