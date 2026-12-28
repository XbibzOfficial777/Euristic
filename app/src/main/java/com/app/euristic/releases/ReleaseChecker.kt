package com.app.euristic.releases

import com.app.euristic.data.FollowedArtist
import com.app.euristic.data.InnerTube
import kotlinx.coroutines.CancellationException

/**
 * One new-release check pass over every followed artist. Android-free:
 * fetching, persistence and notification posting are injected, so the
 * baseline/dedupe behaviour is unit-tested with fakes and the worker /
 * KVM fixture drive the exact same engine with real implementations.
 */
class ReleaseChecker(
    private val fetchArtist: suspend (browseId: String) -> InnerTube.ArtistDetail,
    private val loadFollowed: suspend () -> List<FollowedArtist>,
    private val saveFollowed: suspend (FollowedArtist) -> Unit,
    /**
     * Post one release notification; true only when it actually
     * posted. A false (permission denied, notifications disabled)
     * leaves the stored state untouched so the release is retried on
     * the next check instead of being silently swallowed.
     */
    private val notify: suspend (artist: FollowedArtist, candidate: ReleaseCandidate) -> Boolean,
    /** Group summary after a pass that notified more than one release. */
    private val notifySummary: suspend (releases: List<NotifiedRelease>) -> Unit = {},
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    data class NotifiedRelease(
        val artist: FollowedArtist,
        val candidate: ReleaseCandidate,
    )

    data class Outcome(
        val checked: Int = 0,
        val notified: List<NotifiedRelease> = emptyList(),
        val baselined: Int = 0,
        /** Artists whose fetch failed; the pass continues past them. */
        val failures: Int = 0,
        /** New releases found but not posted (e.g. no permission). */
        val unposted: Int = 0,
    ) {
        /** Worker retry is worthwhile only when every fetch failed. */
        val allFailed: Boolean get() = checked > 0 && failures == checked
    }

    suspend fun checkAll(): Outcome {
        val followed = loadFollowed()
        var failures = 0
        var baselined = 0
        var unposted = 0
        val notified = mutableListOf<NotifiedRelease>()
        for (artist in followed) {
            val detail = try {
                fetchArtist(artist.browseId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One artist's failed browse (offline blip, removed
                // channel) must not starve the rest of the pass.
                failures++
                continue
            }
            val candidate = ReleaseLogic.candidateOf(detail)
            // Refresh display data from the served page while we are
            // here; blank served values never erase what we have.
            val refreshed = artist.copy(
                name = detail.name.ifBlank { artist.name },
                artworkUrl = detail.artworkUrl.ifBlank { artist.artworkUrl },
                lastCheckedAt = nowMs(),
            )
            when (val decision = ReleaseLogic.decide(artist, candidate)) {
                ReleaseLogic.Decision.NoCandidate -> saveFollowed(refreshed)
                is ReleaseLogic.Decision.Baseline -> {
                    baselined++
                    saveFollowed(
                        refreshed.copy(
                            baselineSet = true,
                            lastSeenReleaseId = decision.candidate.id,
                            lastSeenReleaseTitle = decision.candidate.title,
                        ),
                    )
                }
                is ReleaseLogic.Decision.AlreadySeen -> saveFollowed(
                    refreshed.copy(
                        lastSeenReleaseId = decision.candidate.id,
                        lastSeenReleaseTitle = decision.candidate.title,
                    ),
                )
                is ReleaseLogic.Decision.Notify -> {
                    val posted = notify(refreshed, decision.candidate)
                    if (posted) {
                        notified += NotifiedRelease(refreshed, decision.candidate)
                        // Persist AFTER posting: a crash in between
                        // re-posts under the same notification tag,
                        // which replaces instead of duplicating.
                        saveFollowed(
                            refreshed.copy(
                                lastSeenReleaseId = decision.candidate.id,
                                lastSeenReleaseTitle = decision.candidate.title,
                                lastNotifiedReleaseId = decision.candidate.id,
                            ),
                        )
                    } else {
                        unposted++
                        saveFollowed(refreshed)
                    }
                }
            }
        }
        if (notified.size > 1) notifySummary(notified)
        return Outcome(
            checked = followed.size,
            notified = notified,
            baselined = baselined,
            failures = failures,
            unposted = unposted,
        )
    }
}
