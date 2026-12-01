package org.example.project.network

/** Technical cause only; repositories interpret HTTP codes for their own operations. */
data class NetworkFailure(val kind: Kind, val statusCode: Int? = null) {
    enum class Kind { OFFLINE, TIMEOUT, CONNECTION, CLIENT, SERVER, INVALID_RESPONSE, UNKNOWN }
    val isUnavailable: Boolean get() = kind in setOf(Kind.OFFLINE, Kind.TIMEOUT, Kind.CONNECTION, Kind.SERVER)
}
