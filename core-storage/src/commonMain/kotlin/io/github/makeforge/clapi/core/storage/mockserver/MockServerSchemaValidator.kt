package io.github.makeforge.clapi.core.storage.mockserver

import io.github.makeforge.clapi.core.model.mockserver.MockValidationIssue

expect class MockServerSchemaValidator() {
    fun validateJson(rawJson: String): List<MockValidationIssue>
    fun validateYaml(rawYaml: String): List<MockValidationIssue>
    fun loadRawSchemaJson(): String
}
