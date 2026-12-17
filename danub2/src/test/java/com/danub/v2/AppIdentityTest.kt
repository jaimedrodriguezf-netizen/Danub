package com.danub.v2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class AppIdentityTest {

    @Test
    fun `danub2 uses its own application id to install in parallel with v1`() {
        assertEquals("com.danub.v2", BuildConfig.APPLICATION_ID)
        assertNotEquals("com.uberprofit.calculator", BuildConfig.APPLICATION_ID)
    }
}
