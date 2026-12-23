package org.example.project.chat.domain

class GenerationException(val reason: Reason) : Exception() {
    enum class Reason { UNAUTHORIZED, FORBIDDEN, INVALID_INPUT, TEMPLATE_NOT_FOUND, RATE_LIMITED, MODEL_BUSY, UNAVAILABLE, OFFLINE, TIMEOUT, CONNECTION, UNEXPECTED }
}
