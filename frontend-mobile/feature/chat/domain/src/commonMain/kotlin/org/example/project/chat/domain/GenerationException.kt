package org.example.project.chat.domain

class GenerationException(val reason: Reason) : Exception() {
    enum class Reason { UNAUTHORIZED, INVALID_INPUT, TEMPLATE_NOT_FOUND, RATE_LIMITED, UNAVAILABLE, OFFLINE, TIMEOUT, CONNECTION, UNEXPECTED }
}
