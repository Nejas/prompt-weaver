package org.example.project.network

import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlin.test.*

class NetworkErrorClassifierTest {
    @Test fun requestTimeoutAndOfflineHaveDifferentReasons() {
        val timeout = HttpRequestTimeoutException("https://gateway.example/", 1000)
        assertEquals(NetworkFailure.Kind.TIMEOUT, NetworkErrorClassifier().classify(timeout).kind)
        assertEquals(NetworkFailure.Kind.OFFLINE, NetworkErrorClassifier { true }.classify(timeout).kind)
    }

    @Test fun cancellationDuringConnectivityCheckPropagates() {
        val cancellation = CancellationException()
        assertSame(cancellation, assertFailsWith<CancellationException> {
            NetworkErrorClassifier { throw cancellation }.classify(IOException("connection"))
        })
    }

    @Test fun allServerStatusesRemainServerErrorsEvenWhenOffline() {
        val classifier = NetworkErrorClassifier { true }
        for (code in 500..599) {
            val result = assertIs<HttpStatusResult.ServerError>(classifier.classifyStatus(code))
            assertEquals(NetworkFailure(NetworkFailure.Kind.SERVER, code), result.toNetworkFailure())
        }
        assertEquals(HttpStatusResult.ClientError(409), classifier.classifyStatus(409))
        assertEquals(HttpStatusResult.Success(200), classifier.classifyStatus(200))
    }

    @Test fun connectionFailureIsNotEvidenceOfOfflineState() {
        val failure = IOException("private transport detail")
        assertEquals(NetworkFailure.Kind.CONNECTION, NetworkErrorClassifier().classify(failure).kind)
        assertEquals(NetworkFailure.Kind.OFFLINE, NetworkErrorClassifier { true }.classify(failure).kind)
        assertEquals(NetworkFailure.Kind.CONNECTION, NetworkErrorClassifier { error("Unavailable") }.classify(failure).kind)
    }

    @Test fun parsingAndUnknownFailuresAreNotOffline() {
        val classifier = NetworkErrorClassifier { true }
        assertEquals(NetworkFailure.Kind.INVALID_RESPONSE, classifier.classify(SerializationException("invalid")).kind)
        assertEquals(NetworkFailure.Kind.UNKNOWN, classifier.classify(IllegalStateException()).kind)
    }

    @Test fun cancellationIsNeverConverted() {
        val cancellation = CancellationException()
        assertSame(cancellation, assertFailsWith<CancellationException> {
            NetworkErrorClassifier { true }.classify(cancellation)
        })
    }
}
