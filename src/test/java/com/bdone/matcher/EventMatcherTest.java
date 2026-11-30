package com.bdone.matcher;

import com.bdone.matcher.MatchResult.CanonicalEvent;
import com.bdone.matcher.MatchResult.Decision;
import com.bdone.matcher.MatchResult.ReviewItem;
import com.bdone.matcher.MatchResult.ReviewKind;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Runs the matcher on the three real feeds and checks the traps called out in the brief. */
class EventMatcherTest {

    private static MatchResult result;
    private static List<Listing> listings;

    @BeforeAll
    static void run() {
        listings = FeedLoader.loadAll(Path.of("data"));
        result = new EventMatcher(Catalog.defaults()).match(listings);
    }

    private static CanonicalEvent eventOf(String listingId) {
        return result.events().stream()
                .filter(e -> e.members().stream().anyMatch(m -> m.id().equals(listingId)))
                .findFirst().orElseThrow(() -> new AssertionError(listingId + " missing from output"));
    }

    private static Set<String> memberIds(CanonicalEvent e) {
        return e.members().stream().map(MatchResult.Member::id).collect(Collectors.toSet());
    }

    @Test
    void everyListingAppearsExactlyOnce() {
        List<String> out = result.events().stream().flatMap(e -> e.members().stream()).map(MatchResult.Member::id).toList();
        assertThat(out).hasSize(listings.size()).doesNotHaveDuplicates();
        assertThat(out).containsExactlyInAnyOrderElementsOf(listings.stream().map(Listing::id).toList());
    }

    @Test
    void doubleheaderGamesAreNeverMerged() {
        CanonicalEvent game1 = eventOf("TS-201");
        CanonicalEvent game2 = eventOf("TS-202");
        assertThat(game1.eventId()).isNotEqualTo(game2.eventId());
        assertThat(memberIds(game1)).containsExactlyInAnyOrder("TS-201", "SM-5501");
        assertThat(memberIds(game2)).containsExactlyInAnyOrder("TS-202", "GL-22");
        // And no review link between them either: 6 hours apart is a hard "different event".
        assertThat(result.reviewQueue()).noneMatch(r -> Set.of(r.eventA(), r.eventB())
                .equals(Set.of(game1.eventId(), game2.eventId())));
    }

    @Test
    void fenwayGameIsSeparateFromTheDoubleheader() {
        assertThat(memberIds(eventOf("TS-203"))).containsExactlyInAnyOrder("TS-203", "SM-5502");
    }

    @Test
    void collegeMiamiIsNotTheDolphins() {
        CanonicalEvent college = eventOf("TS-102");
        assertThat(memberIds(college)).containsExactlyInAnyOrder("TS-102", "SM-4402");
        assertThat(college.league()).isEqualTo("NCAAF");
        assertThat(college.eventId()).isNotEqualTo(eventOf("TS-101").eventId());
    }

    @Test
    void chargersGameMergesAllFiveListingsIncludingInferredTimes() {
        CanonicalEvent nfl = eventOf("TS-101");
        assertThat(memberIds(nfl)).containsExactlyInAnyOrder("TS-101", "SM-4401", "SM-4409", "GL-17", "GL-99");
        assertThat(nfl.decision()).isEqualTo(Decision.AUTO_MERGED);
        assertThat(nfl.confidence()).isBetween(EventMatcher.AUTO_MERGE, 0.99);
        assertThat(nfl.startUtc()).isEqualTo(Instant.parse("2026-12-13T18:00:00Z"));
        assertThat(nfl.notes()).anyMatch(n -> n.contains("Same-feed duplicate") && n.contains("SM-4409"));
    }

    @Test
    void seatMartStartWithoutZIsReadAsVenueLocalTime() {
        MatchResult.Member sm4409 = eventOf("SM-4409").members().stream()
                .filter(m -> m.id().equals("SM-4409")).findFirst().orElseThrow();
        assertThat(sm4409.startUtc()).isEqualTo(Instant.parse("2026-12-13T18:00:00Z")); // 13:00 ET, not 13:00 UTC
        assertThat(sm4409.timeZoneInferred()).isTrue();
    }

    @Test
    void gateListBlankTimeZoneUsesVenueZone() {
        MatchResult.Member gl99 = eventOf("GL-99").members().stream()
                .filter(m -> m.id().equals("GL-99")).findFirst().orElseThrow();
        assertThat(gl99.startUtc()).isEqualTo(Instant.parse("2026-12-13T18:00:00Z"));
        assertThat(gl99.timeZoneInferred()).isTrue();
    }

    @Test
    void postponedAndMakeupAreSeparateButLinkedForReview() {
        CanonicalEvent original = eventOf("TS-301");
        CanonicalEvent makeup = eventOf("GL-30");
        assertThat(memberIds(original)).containsExactlyInAnyOrder("TS-301", "SM-6601");
        assertThat(memberIds(makeup)).containsExactlyInAnyOrder("SM-6602", "GL-30");
        assertThat(original.status()).isEqualTo("POSTPONED");

        ReviewItem link = result.reviewQueue().stream()
                .filter(r -> Set.of(r.eventA(), r.eventB()).equals(Set.of(original.eventId(), makeup.eventId())))
                .findFirst().orElseThrow();
        assertThat(link.kind()).isEqualTo(ReviewKind.POSSIBLE_RESCHEDULE);
        assertThat(link.score()).isLessThan(EventMatcher.AUTO_MERGE);
    }

    @Test
    void concertAtTheSameStadiumStaysASingleton() {
        CanonicalEvent concert = eventOf("TS-601");
        assertThat(memberIds(concert)).containsExactly("TS-601");
        assertThat(concert.decision()).isEqualTo(Decision.SINGLETON);
    }

    @Test
    void listingWithoutTeamNamesGoesToReviewNotMerge() {
        CanonicalEvent finals = eventOf("SM-9901");
        assertThat(memberIds(finals)).containsExactlyInAnyOrder("SM-9901", "GL-70");

        CanonicalEvent noTeams = eventOf("TS-701");
        assertThat(memberIds(noTeams)).containsExactly("TS-701");
        assertThat(noTeams.decision()).isEqualTo(Decision.NEEDS_REVIEW);
        assertThat(result.reviewQueue()).anyMatch(r -> r.kind() == ReviewKind.POSSIBLE_SAME_EVENT
                && Set.of(r.eventA(), r.eventB()).equals(Set.of(finals.eventId(), noTeams.eventId())));
    }

    @Test
    void sofiAliasesAndSingleFeedEventsAreHandled() {
        assertThat(memberIds(eventOf("TS-401"))).containsExactlyInAnyOrder("TS-401", "SM-7701", "GL-41");
        assertThat(memberIds(eventOf("TS-501"))).containsExactlyInAnyOrder("TS-501", "SM-8801");
        assertThat(eventOf("GL-55").decision()).isEqualTo(Decision.SINGLETON);
    }

    @Test
    void expectedShapeOfTheWholeRun() {
        assertThat(result.events()).hasSize(13);
        Map<Decision, Long> byDecision = result.events().stream()
                .collect(Collectors.groupingBy(CanonicalEvent::decision, Collectors.counting()));
        assertThat(byDecision).containsEntry(Decision.AUTO_MERGED, 10L)
                .containsEntry(Decision.NEEDS_REVIEW, 1L)
                .containsEntry(Decision.SINGLETON, 2L);
        assertThat(result.reviewQueue()).hasSize(2);
    }

    // ---- synthetic edge cases, not in the sample feeds ----------------------------------------

    private static final Catalog CATALOG = Catalog.defaults();
    private static final Normalizer NORMALIZER = new Normalizer(CATALOG);
    private static final EventMatcher MATCHER = new EventMatcher(CATALOG);
    private static final Function<String[], NormalizedListing> ROW = r ->
            NORMALIZER.normalize(new Listing("A", r[0], r[1], r[2], r[3], r[4], "scheduled", ""));

    @Test
    void sameTeamsTwoHoursApartAreBlockedEvenWithEverythingElseEqual() {
        PairScore p = MATCHER.score(
                ROW.apply(new String[] {"X1", "Yankees vs Red Sox", "Yankee Stadium", "2026-12-15 13:05", "America/New_York"}),
                ROW.apply(new String[] {"X2", "Yankees vs Red Sox", "Yankee Stadium", "2026-12-15 15:05", "America/New_York"}));
        assertThat(p.blocked()).isTrue();
        assertThat(p.score()).isZero();
    }

    @Test
    void thirtyMinutesApartIsReviewNotMerge() {
        PairScore p = MATCHER.score(
                ROW.apply(new String[] {"X1", "Yankees vs Red Sox", "Yankee Stadium", "2026-12-15 13:05", "America/New_York"}),
                ROW.apply(new String[] {"X2", "Yankees vs Red Sox", "Yankee Stadium", "2026-12-15 13:35", "America/New_York"}));
        assertThat(p.blocked()).isFalse();
        assertThat(p.score()).isLessThan(EventMatcher.AUTO_MERGE).isGreaterThanOrEqualTo(EventMatcher.REVIEW);
    }

    @Test
    void miamiAtAnUnknownVenueStaysUnresolved() {
        // "MIA vs CHI" could be NFL (Dolphins/Bears) or NBA (Heat/Bulls); with no venue we must not guess.
        NormalizedListing n = ROW.apply(new String[] {"X1", "MIA vs CHI", "Somewhere Arena", "2026-12-15 19:00", "America/New_York"});
        assertThat(n.hasTeams()).isFalse();
    }
}
