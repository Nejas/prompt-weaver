package org.example.project.network

import kotlin.test.*

class HttpStatusResultTest {
    @Test fun statusBoundariesAndExactCodesArePreserved() {
        for (code in listOf(200, 201, 204, 299)) {
            assertEquals(code, assertIs<HttpStatusResult.Success>(HttpStatusResult.fromCode(code)).code)
        }
        for (code in listOf(400, 401, 403, 409, 422, 429, 499)) {
            val status = assertIs<HttpStatusResult.ClientError>(HttpStatusResult.fromCode(code))
            assertEquals(code, status.code)
            assertEquals(NetworkFailure(NetworkFailure.Kind.CLIENT, code), status.toNetworkFailure())
        }
        for (code in listOf(500, 503, 504, 599)) {
            assertEquals(code, assertIs<HttpStatusResult.ServerError>(HttpStatusResult.fromCode(code)).code)
        }
        for (code in listOf(-1, 0, 100, 199, 300, 302, 399, 600)) {
            val status = assertIs<HttpStatusResult.UnexpectedStatus>(HttpStatusResult.fromCode(code))
            assertEquals(NetworkFailure(NetworkFailure.Kind.UNKNOWN, code), status.toNetworkFailure())
        }
    }
}
