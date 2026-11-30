package com.bdone.matcher;

import java.time.Instant;
import java.util.List;

/** What the matcher returns: canonical events (every listing exactly once) plus the review queue. */
public record MatchResult(Summary summary, List<CanonicalEvent> events, List<ReviewItem> reviewQueue) {

    public enum Decision { AUTO_MERGED, NEEDS_REVIEW, SINGLETON }

    public enum ReviewKind { POSSIBLE_SAME_EVENT, POSSIBLE_RESCHEDULE }

    public record Summary(int listings, int events, int autoMerged, int needsReview, int singletons,
                          int reviewItems, double autoMergeThreshold, double reviewThreshold) {}

    /**
     * @param confidence lowest pairwise score inside the group (null for a single listing:
     *                   nothing was merged, so there is nothing to be confident about)
     */
    public record CanonicalEvent(String eventId, String title, String league, String venue,
                                 Instant startUtc, String startLocal, String status, Decision decision,
                                 Double confidence, List<Member> members, List<String> notes,
                                 List<String> reviewIds) {}

    public record Member(String feed, String id, String rawTitle, String rawVenue, String rawStart,
                         Instant startUtc, boolean timeZoneInferred, List<String> notes) {}

    /** A link between two canonical events that a human should look at. Never applied automatically. */
    public record ReviewItem(String reviewId, ReviewKind kind, String eventA, String eventB, double score,
                             String question, List<String> pairReasons) {}
}
