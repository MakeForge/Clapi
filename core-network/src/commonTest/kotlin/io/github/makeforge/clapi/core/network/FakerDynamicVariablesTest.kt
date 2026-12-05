package io.github.makeforge.clapi.core.network

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class FakerDynamicVariablesTest {

    @Test
    fun allFakerTokensResolveToValidFormatsViaVariableResolver() {
        val tokens = listOf(
            "\$randomBoolean",
            "\$randomFirstName",
            "\$randomLastName",
            "\$randomFullName",
            "\$randomEmail",
            "\$randomUserName",
            "\$randomPrice",
            "\$randomRecentDate",
            "\$randomDatePast",
            "\$randomDateFuture",
            "\$randomCity",
            "\$randomCountry",
            "\$randomCompanyName",
            "\$randomJobTitle",
            "\$randomPhoneNumber",
            "\$randomColor",
            "\$randomHexColor",
            "\$randomUrl",
            "\$randomIP",
            "\$randomLoremWord",
            "\$randomLoremSentence",
        )

        for (token in tokens) {
            val resolved = VariableResolver.resolveDynamicToken(token)
            assertNotNull(resolved, "Expected token '$token' to resolve")
            assertTrue(resolved.isNotBlank(), "Expected token '$token' to be non-blank")
            val interpolated = VariableResolver.resolve("{{$token}}", emptyList())
            assertFalse(interpolated.contains("{{"), "Expected '{{$token}}' to interpolate")
        }

        val email = VariableResolver.resolveDynamicToken("\$randomEmail")!!
        assertTrue(email.contains("@") && email.contains("."))

        val price = VariableResolver.resolveDynamicToken("\$randomPrice")!!
        assertTrue(Regex("^\\d+\\.\\d{2}$").matches(price), "Invalid price: $price")

        val hex = VariableResolver.resolveDynamicToken("\$randomHexColor")!!
        assertTrue(Regex("^#[0-9A-F]{6}$").matches(hex), "Invalid hex color: $hex")

        val boolVal = VariableResolver.resolveDynamicToken("\$randomBoolean")!!
        assertTrue(boolVal == "true" || boolVal == "false")
    }
}
