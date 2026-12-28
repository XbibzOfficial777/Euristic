package com.app.euristic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Opening the app must not start music by itself: the restored queue
 * waits for the user's play press unless "Lanjutkan antrean" was
 * explicitly picked after the no-autoplay fix.
 */
class AppOpenPolicyTest {

    @Test
    fun `default settings wait instead of resuming`() {
        assertEquals(AppOpenAction.WAIT, AppOpenPolicy.DEFAULT)
        assertEquals(AppOpenAction.WAIT, EuristicSettings().appOpenAction)
        assertFalse(AppOpenPolicy.shouldResumeOnOpen(EuristicSettings().appOpenAction))
    }

    @Test
    fun `fresh install with nothing stored waits`() {
        assertEquals(
            AppOpenAction.WAIT,
            AppOpenPolicy.resolve(stored = null, explicitChoiceRecorded = false),
        )
    }

    @Test
    fun `pre-fix stored resume is not trusted as an explicit choice`() {
        // The old default was RESUME_QUEUE and every settings write
        // persisted it, so this value exists on installs that never
        // touched the setting. It must not autoplay after the fix.
        assertEquals(
            AppOpenAction.WAIT,
            AppOpenPolicy.resolve(
                stored = AppOpenAction.RESUME_QUEUE.name,
                explicitChoiceRecorded = false,
            ),
        )
    }

    @Test
    fun `explicitly picked resume after the fix is honored`() {
        assertEquals(
            AppOpenAction.RESUME_QUEUE,
            AppOpenPolicy.resolve(
                stored = AppOpenAction.RESUME_QUEUE.name,
                explicitChoiceRecorded = true,
            ),
        )
        assertTrue(AppOpenPolicy.shouldResumeOnOpen(AppOpenAction.RESUME_QUEUE))
    }

    @Test
    fun `explicitly picked wait stays paused`() {
        assertEquals(
            AppOpenAction.WAIT,
            AppOpenPolicy.resolve(
                stored = AppOpenAction.WAIT.name,
                explicitChoiceRecorded = true,
            ),
        )
        assertFalse(AppOpenPolicy.shouldResumeOnOpen(AppOpenAction.WAIT))
    }

    @Test
    fun `unknown or missing stored value waits even with the flag`() {
        assertEquals(
            AppOpenAction.WAIT,
            AppOpenPolicy.resolve(stored = null, explicitChoiceRecorded = true),
        )
        assertEquals(
            AppOpenAction.WAIT,
            AppOpenPolicy.resolve(stored = "SOMETHING_ELSE", explicitChoiceRecorded = true),
        )
        assertFalse(AppOpenPolicy.shouldResumeOnOpen(null))
    }
}
