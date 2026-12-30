package com.app.euristic.feedback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackSyncPolicyTest {
    @Test fun only404MeansDeleted() {
        assertTrue(FeedbackSyncPolicy.isGone(404))
        assertFalse(FeedbackSyncPolicy.isGone(200))
        assertFalse(FeedbackSyncPolicy.isGone(401))
        assertFalse(FeedbackSyncPolicy.isGone(500))
    }

    @Test fun serverDeletedEventMeansDeleted() {
        assertTrue(FeedbackSyncPolicy.isDeletedEvent("deleted"))
        assertFalse(FeedbackSyncPolicy.isDeletedEvent("thread"))
        assertFalse(FeedbackSyncPolicy.isDeletedEvent(null))
    }
}
