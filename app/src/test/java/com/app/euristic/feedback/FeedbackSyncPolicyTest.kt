package com.app.euristic.feedback

import org.junit.Assert.assertEquals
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

    @Test fun nodeKeyIsSha256OfToken() {
        // SHA-256("abc") known vector; server keys nodes the same way.
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            FeedbackSyncPolicy.nodeKey("abc"),
        )
    }

    @Test fun firebaseNodeRemovalMeansDeleted() {
        assertTrue(FeedbackSyncPolicy.isFirebaseDeleted("/", true))
        assertTrue(FeedbackSyncPolicy.isFirebaseDeleted(null, true))
        assertFalse(FeedbackSyncPolicy.isFirebaseDeleted("/", false))
        assertFalse(FeedbackSyncPolicy.isFirebaseDeleted("/messages", true))
    }
}
