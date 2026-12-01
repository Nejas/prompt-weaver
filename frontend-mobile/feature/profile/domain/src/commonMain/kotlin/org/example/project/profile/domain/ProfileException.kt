package org.example.project.profile.domain

class ProfileException(val reason: Reason) : Exception() {
    enum class Reason { UNAUTHORIZED, UNAVAILABLE, OFFLINE, TIMEOUT, CONNECTION, UNEXPECTED }
}
