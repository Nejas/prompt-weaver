package org.example.project.network

import java.net.SocketTimeoutException
import kotlin.test.*

class NetworkTimeoutTest {
    @Test fun socketTimeoutIsDistinctFromConnectionFailure() {
        val error = SocketTimeoutException()
        assertEquals(NetworkFailure.Kind.TIMEOUT, NetworkErrorClassifier().classify(error).kind)
        assertEquals(NetworkFailure.Kind.OFFLINE, NetworkErrorClassifier { true }.classify(error).kind)
    }
}
