package com.bdone.matcher;

import com.bdone.matcher.MatchResult.CanonicalEvent;
import com.bdone.matcher.MatchResult.Decision;
import com.bdone.matcher.MatchResult.Member;
import com.bdone.matcher.MatchResult.ReviewItem;
import com.bdone.matcher.MatchResult.ReviewKind;

import java.time.Duration;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Scores every pair of listings, then groups them.
 *
 * <h2>Why the numbers look like this</h2>
 * A false merge (two real events shown as one) sells tickets to the wrong game. A miss (one event
 * shown twice) is an untidy catalog that a reviewer can fix. So:
 * <ul>
 *   <li>Hard blockers run first. Different known teams, different known venues, or start times more
 *       than 90 minutes apart can never merge, whatever else matches. 90 minutes is shorter than the
 *       gap between doubleheader games, and longer than any realistic feed rounding.</li>
 *   <li>Points: teams 0.50, venue 0.25, time 0.25. Teams carry half because teams + time is the
 *       identity of a game; venue mostly confirms it.</li>
 *   <li>AUTO_MERGE needs 0.90. That is only reachable when teams, venue and time all agree; any single
 *       missing or fuzzy signal caps the pair below 0.90, so it goes to a human instead.</li>
 *   <li>Every guess (inferred time zone, ambiguous short team name, ambiguous venue alias) costs 0.03.
 *       Three guesses on one pair still auto-merge; four do not.</li>
 *   <li>Groups use complete linkage: a listing joins a group only if it auto-merges with EVERY member.
 *       One bad link cannot chain two different games together.</li>
 * </ul>
 */
public final class EventMatcher {

    public static final double AUTO_MERGE = 0.90;
    public static final double REVIEW = 0.60;
    static final long MAX_GAP_MINUTES = 90;
    static final long RESCHEDULE_WINDOW_DAYS = 14;
    static final double GUESS_PENALTY = 0.03;
    static final double CAP_BELOW_AUTO = 0.89;
    static final double CAP_NO_TEAMS = 0.70;

    private final Catalog catalog;
    private final Normalizer normalizer;

    public EventMatcher(Catalog catalog) {
        this.catalog = catalog;
        this.normalizer = new Normalizer(catalog);
    }

    // ------------------------------------------------------------------------------------------
    // Pair scoring
    // ------------------------------------------------------------------------------------------

    public PairScore score(NormalizedListing x, NormalizedListing y) {
        List<String> reasons = new ArrayList<>();
        boolean bothTeams = x.hasTeams() && y.hasTeams();
        boolean sameTeams = bothTeams && x.teamIds().equals(y.teamIds());
        boolean bothVenues = x.venueId() != null && y.venueId() != null;
        boolean sameVenue = bothVenues && x.venueId().equals(y.venueId());
        Long gap = (x.startUtc() == null || y.startUtc() == null) ? null
                : Math.abs(Duration.between(x.startUtc(), y.startUtc()).toMinutes());

        // ---- hard blockers -------------------------------------------------------------------
        if (bothTeams && !sameTeams) {
            return blocked(x, y, "different teams (" + String.join(" vs ", x.teamNames()) + " / "
                    + String.join(" vs ", y.teamNames()) + ")");
        }
        if (bothVenues && !sameVenue) {
            return blocked(x, y, "different venues (" + x.venueName() + " / " + y.venueName() + ")");
        }
        if (gap != null && gap > MAX_GAP_MINUTES) {
            boolean postponedSide = x.postponed() != y.postponed() || x.makeup() != y.makeup();
            if (sameTeams && sameVenue && postponedSide && gap <= Duration.ofDays(RESCHEDULE_WINDOW_DAYS).toMinutes()) {
                reasons.add("same teams and venue, starts " + hours(gap) + " apart, one listing is postponed/make-up");
                reasons.add("possible reschedule: product must decide whether this is the same event");
                return new PairScore(x.id(), y.id(), 0.75, false, true, reasons);
            }
            String why = "starts " + hours(gap) + " apart (limit " + MAX_GAP_MINUTES + " min)";
            if (sameTeams && sameVenue && gap < Duration.ofHours(12).toMinutes()) {
                why += "; same teams, same venue, same day: looks like a doubleheader";
            }
            return blocked(x, y, why);
        }

        // ---- points --------------------------------------------------------------------------
        double s = 0;
        double cap = 1.0;
        if (sameTeams) {
            s += 0.50;
            reasons.add("same teams");
        } else {
            s += 0.20;
            cap = Math.min(cap, CAP_NO_TEAMS);
            reasons.add("team names missing on " + (x.hasTeams() ? y.id() : x.id()) + (bothTeamless(x, y) ? " and " + x.id() : "")
                    + ": no contradiction, but not enough to merge (capped at " + CAP_NO_TEAMS + ")");
        }
        if (sameVenue) {
            s += 0.25;
            reasons.add("same venue");
        } else {
            s += 0.10;
            cap = Math.min(cap, CAP_BELOW_AUTO);
            reasons.add("venue unknown on one side");
        }
        if (gap == null) {
            cap = Math.min(cap, CAP_BELOW_AUTO);
            reasons.add("start time unknown on one side");
        } else if (gap == 0) {
            s += 0.25;
            reasons.add("same start time");
        } else if (gap <= 15) {
            s += 0.20;
            reasons.add("starts " + gap + " min apart");
        } else {
            s += 0.10;
            cap = Math.min(cap, CAP_BELOW_AUTO);
            reasons.add("starts " + gap + " min apart (within " + MAX_GAP_MINUTES + ", too far to auto-merge)");
        }
        if (x.postponed() != y.postponed()) {
            cap = Math.min(cap, CAP_BELOW_AUTO);
            reasons.add("one listing is postponed, the other is not");
        }

        // ---- penalties for guesses -----------------------------------------------------------
        for (NormalizedListing n : List.of(x, y)) {
            if (n.timeZoneInferred()) {
                s -= GUESS_PENALTY;
                reasons.add(n.id() + " time zone inferred (-" + GUESS_PENALTY + ")");
            }
            if (n.teamsFromContext()) {
                s -= GUESS_PENALTY;
                reasons.add(n.id() + " team names resolved from context (-" + GUESS_PENALTY + ")");
            }
            if (n.venueAmbiguous()) {
                s -= GUESS_PENALTY;
                reasons.add(n.id() + " venue alias is ambiguous (-" + GUESS_PENALTY + ")");
            }
        }
        double score = round(Math.max(0, Math.min(s, cap)));
        return new PairScore(x.id(), y.id(), score, false, false, reasons);
    }

    private static boolean bothTeamless(NormalizedListing x, NormalizedListing y) {
        return !x.hasTeams() && !y.hasTeams();
    }

    private static PairScore blocked(NormalizedListing x, NormalizedListing y, String why) {
        return new PairScore(x.id(), y.id(), 0, true, false, List.of("blocked: " + why));
    }

    // ------------------------------------------------------------------------------------------
    // Grouping
    // ------------------------------------------------------------------------------------------

    public MatchResult match(List<Listing> listings) {
        List<NormalizedListing> items = listings.stream().map(normalizer::normalize).toList();
        Map<String, NormalizedListing> byId = new LinkedHashMap<>();
        items.forEach(n -> byId.put(n.id(), n));

        Map<String, PairScore> pairs = new HashMap<>();
        List<PairScore> all = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            for (int j = i + 1; j < items.size(); j++) {
                PairScore p = score(items.get(i), items.get(j));
                pairs.put(key(p.a(), p.b()), p);
                all.add(p);
            }
        }

        // Complete linkage: start with singletons, try the strongest pairs first, and only join two
        // groups when every cross pair clears the auto-merge bar.
        Map<String, List<String>> groupOf = new HashMap<>();
        for (NormalizedListing n : items) {
            List<String> g = new ArrayList<>();
            g.add(n.id());
            groupOf.put(n.id(), g);
        }
        List<PairScore> strong = all.stream()
                .filter(p -> p.score() >= AUTO_MERGE)
                .sorted(Comparator.comparingDouble(PairScore::score).reversed()
                        .thenComparing(PairScore::a).thenComparing(PairScore::b))
                .toList();
        for (PairScore p : strong) {
            List<String> ga = groupOf.get(p.a());
            List<String> gb = groupOf.get(p.b());
            if (ga == gb) {
                continue;
            }
            boolean allStrong = ga.stream().allMatch(a -> gb.stream()
                    .allMatch(b -> pairs.get(key(a, b)).score() >= AUTO_MERGE));
            if (allStrong) {
                ga.addAll(gb);
                gb.forEach(id -> groupOf.put(id, ga));
            }
        }

        // Distinct groups, members in input order, groups ordered by start time.
        List<List<String>> groups = groupOf.values().stream().distinct()
                .map(g -> byId.keySet().stream().filter(g::contains).toList())
                .sorted(Comparator.comparing((List<String> g) -> byId.get(g.get(0)).startUtc(),
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(g -> g.get(0)))
                .toList();
        Map<String, String> eventOf = new HashMap<>();
        for (int i = 0; i < groups.size(); i++) {
            String eventId = String.format("EVT-%02d", i + 1);
            groups.get(i).forEach(id -> eventOf.put(id, eventId));
        }

        // Review queue: any non-blocked cross-group pair worth a human look, one item per group pair.
        Map<String, List<PairScore>> crossLinks = new LinkedHashMap<>();
        for (PairScore p : all) {
            String ea = eventOf.get(p.a());
            String eb = eventOf.get(p.b());
            if (ea.equals(eb) || p.blocked() || (p.score() < REVIEW && !p.reschedule())) {
                continue;
            }
            String k = ea.compareTo(eb) < 0 ? ea + "|" + eb : eb + "|" + ea;
            crossLinks.computeIfAbsent(k, x -> new ArrayList<>()).add(p);
        }
        List<ReviewItem> review = new ArrayList<>();
        Map<String, List<String>> reviewIdsByEvent = new HashMap<>();
        crossLinks.keySet().stream().sorted().forEach(k -> {
            List<PairScore> ps = crossLinks.get(k);
            String[] ev = k.split("\\|");
            boolean reschedule = ps.stream().anyMatch(PairScore::reschedule);
            double best = ps.stream().mapToDouble(PairScore::score).max().orElse(0);
            String id = String.format("REV-%02d", review.size() + 1);
            String question = reschedule
                    ? "Is the postponed game and its make-up the same canonical event (keep tickets) or a new event?"
                    : "Are these the same event? Matching signals are not strong enough to merge without a person.";
            review.add(new ReviewItem(id, reschedule ? ReviewKind.POSSIBLE_RESCHEDULE : ReviewKind.POSSIBLE_SAME_EVENT,
                    ev[0], ev[1], best, question, ps.stream().map(PairScore::describe).toList()));
            reviewIdsByEvent.computeIfAbsent(ev[0], x -> new ArrayList<>()).add(id);
            reviewIdsByEvent.computeIfAbsent(ev[1], x -> new ArrayList<>()).add(id);
        });

        List<CanonicalEvent> events = new ArrayList<>();
        for (List<String> g : groups) {
            String eventId = eventOf.get(g.get(0));
            events.add(buildEvent(eventId, g.stream().map(byId::get).toList(), pairs,
                    reviewIdsByEvent.getOrDefault(eventId, List.of())));
        }

        int auto = (int) events.stream().filter(e -> e.decision() == Decision.AUTO_MERGED).count();
        int needs = (int) events.stream().filter(e -> e.decision() == Decision.NEEDS_REVIEW).count();
        int single = (int) events.stream().filter(e -> e.decision() == Decision.SINGLETON).count();
        MatchResult.Summary summary = new MatchResult.Summary(listings.size(), events.size(), auto, needs, single,
                review.size(), AUTO_MERGE, REVIEW);
        return new MatchResult(summary, events, review);
    }

    private CanonicalEvent buildEvent(String eventId, List<NormalizedListing> members,
                                      Map<String, PairScore> pairs, List<String> reviewIds) {
        // Primary member: one with team info and a time zone read from the feed, preferring feed A, B, C.
        NormalizedListing primary = members.stream()
                .sorted(Comparator.comparing((NormalizedListing n) -> !n.hasTeams())
                        .thenComparing(NormalizedListing::timeZoneInferred)
                        .thenComparing(n -> n.startUtc() == null)
                        .thenComparing(n -> n.listing().feed()))
                .findFirst().orElseThrow();

        String series = members.stream().map(NormalizedListing::seriesLabel).filter(Objects::nonNull).findFirst().orElse(null);
        String title = primary.hasTeams() ? String.join(" vs ", primary.teamNames()) : primary.listing().title();
        if (series != null && primary.hasTeams()) {
            title += " - " + series;
        }

        String startLocal = null;
        if (primary.startUtc() != null) {
            ZoneId zone = primary.venueId() != null
                    ? catalog.venue(primary.venueName()).map(Catalog.Venue::zone).orElse(ZoneId.of("UTC"))
                    : ZoneId.of("UTC");
            startLocal = primary.startUtc().atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z"));
        }

        String status;
        if (members.stream().allMatch(NormalizedListing::postponed)) {
            status = "POSTPONED";
        } else if (members.stream().anyMatch(NormalizedListing::postponed)) {
            status = "MIXED";
        } else if (members.stream().anyMatch(NormalizedListing::makeup)) {
            status = "MAKEUP";
        } else {
            status = "SCHEDULED";
        }

        List<String> notes = new ArrayList<>();
        Double confidence = null;
        Decision decision;
        if (members.size() == 1) {
            decision = reviewIds.isEmpty() ? Decision.SINGLETON : Decision.NEEDS_REVIEW;
            notes.add(reviewIds.isEmpty()
                    ? "Only one listing for this event; nothing else came close"
                    : "Only one listing; possible links sent to review: " + String.join(", ", reviewIds));
        } else {
            decision = Decision.AUTO_MERGED;
            PairScore weakest = null;
            for (int i = 0; i < members.size(); i++) {
                for (int j = i + 1; j < members.size(); j++) {
                    PairScore p = pairs.get(key(members.get(i).id(), members.get(j).id()));
                    if (weakest == null || p.score() < weakest.score()) {
                        weakest = p;
                    }
                }
            }
            confidence = weakest.score();
            notes.add("Confidence = weakest pair: " + weakest.describe());
            if (!reviewIds.isEmpty()) {
                notes.add("Merged group is linked to other events in review: " + String.join(", ", reviewIds));
            }
        }
        members.stream().collect(Collectors.groupingBy(n -> n.listing().feed(), LinkedHashMap::new, Collectors.toList()))
                .forEach((feed, ns) -> {
                    if (ns.size() > 1) {
                        notes.add("Same-feed duplicate in " + ns.get(0).listing().feedName() + ": "
                                + ns.stream().map(NormalizedListing::id).collect(Collectors.joining(", "))
                                + " (merged; worth flagging to the partner)");
                    }
                });

        List<Member> ms = members.stream().map(n -> new Member(n.listing().feedName(), n.id(), n.listing().title(),
                n.listing().venue(), n.listing().start() + (n.listing().zone().isBlank() ? "" : " " + n.listing().zone()),
                n.startUtc(), n.timeZoneInferred(), n.notes())).toList();

        return new CanonicalEvent(eventId, title, primary.league(), primary.venueName(), primary.startUtc(), startLocal,
                status, decision, confidence, ms, notes, reviewIds);
    }

    private static String key(String a, String b) {
        return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
    }

    private static String hours(long minutes) {
        return minutes < 120 ? minutes + " min" : String.format("%.1f h", minutes / 60.0);
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
