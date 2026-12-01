package org.example.project.network

/** HTTP outcome before a repository interprets operation-specific client errors. */
sealed interface HttpStatusResult {
    val code: Int

    data class Success(override val code: Int) : HttpStatusResult

    sealed interface Failure : HttpStatusResult

    data class ClientError(override val code: Int) : Failure
    data class ServerError(override val code: Int) : Failure
    data class UnexpectedStatus(override val code: Int) : Failure

    companion object {
        fun fromCode(code: Int): HttpStatusResult = when (code) {
            in 200..299 -> Success(code)
            in 400..499 -> ClientError(code)
            in 500..599 -> ServerError(code)
            else -> UnexpectedStatus(code)
        }
    }
}

/** Only failures can be converted; success never becomes a nullable error. */
fun HttpStatusResult.Failure.toNetworkFailure(): NetworkFailure = when (this) {
    is HttpStatusResult.ClientError -> NetworkFailure(NetworkFailure.Kind.CLIENT, code)
    is HttpStatusResult.ServerError -> NetworkFailure(NetworkFailure.Kind.SERVER, code)
    is HttpStatusResult.UnexpectedStatus -> NetworkFailure(NetworkFailure.Kind.UNKNOWN, code)
}
