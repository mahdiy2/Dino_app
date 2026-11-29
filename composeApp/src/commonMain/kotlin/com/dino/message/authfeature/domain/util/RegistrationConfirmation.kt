package com.dino.message.authfeature.domain.util

internal enum class RegistrationConfirmation {
    Confirmed,
    Expired,
    VerifyAccount,
    Retry;

    companion object {
        fun fromStatus(status: Int?): RegistrationConfirmation = when (status ?: 0) {
            in 200..299 -> Confirmed
            410 -> Expired
            404, 409 -> VerifyAccount
            else -> Retry
        }
    }
}
