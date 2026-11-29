package com.dino.message.authfeature.domain.util

import kotlin.test.Test
import kotlin.test.assertEquals

class RegistrationConfirmationTest {
    @Test
    fun onlyAnExplicitExpirationDiscardsTheDraft() {
        assertEquals(RegistrationConfirmation.Confirmed, RegistrationConfirmation.fromStatus(200))
        assertEquals(RegistrationConfirmation.Expired, RegistrationConfirmation.fromStatus(410))
        assertEquals(RegistrationConfirmation.VerifyAccount, RegistrationConfirmation.fromStatus(404))
        assertEquals(RegistrationConfirmation.VerifyAccount, RegistrationConfirmation.fromStatus(409))
        assertEquals(RegistrationConfirmation.Retry, RegistrationConfirmation.fromStatus(503))
        assertEquals(RegistrationConfirmation.Retry, RegistrationConfirmation.fromStatus(null))
    }
}
