package io.github.jimbasilio.bikestudio

import org.junit.Assert.assertEquals
import org.junit.Test

class BikeHealthTest {
    @Test
    fun `not default home always reports NEEDS_SETUP`() {
        assertEquals(
            GuardState.NEEDS_SETUP,
            BikeHealth.evaluateState(
                isDefaultHome = false,
                pelotonActivityInstalled = true,
                pelotonActivityDisabled = true,
            ),
        )
    }

    @Test
    fun `default home with enabled peloton activity reports PARTIAL`() {
        assertEquals(
            GuardState.PARTIAL,
            BikeHealth.evaluateState(
                isDefaultHome = true,
                pelotonActivityInstalled = true,
                pelotonActivityDisabled = false,
            ),
        )
    }

    @Test
    fun `default home with disabled peloton activity reports PROTECTED`() {
        assertEquals(
            GuardState.PROTECTED,
            BikeHealth.evaluateState(
                isDefaultHome = true,
                pelotonActivityInstalled = true,
                pelotonActivityDisabled = true,
            ),
        )
    }

    @Test
    fun `storage evaluation applies thresholds and 50mb recovery hysteresis`() {
        assertEquals(StorageLevel.HEALTHY to false, BikeHealth.evaluateStorage(677, wasLow = false))
        assertEquals(StorageLevel.HEALTHY to false, BikeHealth.evaluateStorage(450, wasLow = false))
        assertEquals(StorageLevel.LOW to true, BikeHealth.evaluateStorage(449, wasLow = false))
        assertEquals(StorageLevel.CRITICAL to true, BikeHealth.evaluateStorage(399, wasLow = false))

        // Hysteresis: stays LOW until recovering to >= 500 MB
        assertEquals(StorageLevel.LOW to true, BikeHealth.evaluateStorage(475, wasLow = true))
        assertEquals(StorageLevel.HEALTHY to false, BikeHealth.evaluateStorage(500, wasLow = true))
    }
}
