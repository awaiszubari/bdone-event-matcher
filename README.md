# Event matcher (B Done take-home, option A)

Groups listings from three ticket partner feeds into canonical events. When it won't merge, it says why.
This is a Spring Boot service with JUnit tests. There is no UI.

## Run it

Needs Java 21+. Maven is optional because the wrapper is included.

```bash
./mvnw test                # 16 tests, including the traps from the brief
./mvnw spring-boot:run     # prints a readable report on startup, then serves:
curl localhost:8080/api/events   # whole grouping as JSON
curl localhost:8080/api/review   # just the human review queue
```

`mvn test` / `mvn spring-boot:run` also work. The feeds are read from `./data`. To use another folder, pass `--matcher.data-dir=...`.

## Result on the sample data

The 27 listings become 13 canonical events: 10 auto-merged, 1 needing review and 2 singletons. There are also 2 review links:

- **Chargers at Dolphins**: all 5 listings merge, with confidence 0.94. The weakest pair is SM-4409 + GL-17: one has an inferred time zone and the other has ambiguous short names. SeatMart and GateList each list this game twice (SM-4401/SM-4409 and GL-17/GL-99). Both duplicates are flagged.
- **Miami vs Clemson** resolves to the Miami *Hurricanes* (college). Clemson only exists in NCAAF, so it is a separate event from the Dolphins game.
- **Yankees doubleheader**: game 1 (TS-201, SM-5501) and game 2 (TS-202, GL-22) are separate. They are not even linked for review, because they start 6 h apart.
- **Bulls vs Knicks**: the postponed original (TS-301, SM-6601) and the make-up (SM-6602, GL-30) are two events. A `POSSIBLE_RESCHEDULE` review item links them.
- **TS-701 "Conference Finals Game 3"** has no team names. It goes to review linked to the Liberty vs Sun game at the same place and time, and is not merged.
- **TS-601 holiday concert** and **GL-55 Melbourne vs Sydney** stay singletons. No listing is ever dropped, and a test checks that every input id appears exactly once.

## How it decides (the short version)

1. **Normalise.** Team aliases become canonical team + league. "X at Y", "X @ Y" and "X vs Y" are treated the same, and suffixes like "- Game 2" or "(Makeup)" are stripped. Venue aliases become a canonical venue and its time zone. Times become UTC.
   - Short names that fit several teams ("MIA", "LAC", "CHI", "Miami") are resolved only if exactly one same-league pairing fits. If not, the venue's leagues break the tie. If it is still ambiguous, the listing gets no team info rather than a guess.
2. **Hard blockers.** These run first, and nothing outweighs them:
   - different known teams
   - different known venues
   - start times more than **90 min** apart (this is what protects doubleheaders)
3. **Score.** Same teams = 0.50, same venue = 0.25, same start = 0.25 (within 15 min: 0.20; within 90 min: 0.10).
   - Every guess costs 0.03: an inferred time zone, a team name resolved from context, or an ambiguous venue alias like "The Garden".
   - Any fuzzy signal caps the score below the merge bar. That covers a time gap over 15 min, an unknown venue, a postponed vs scheduled status mismatch, or missing team names (capped at 0.70).
4. **Thresholds.** ≥ 0.90 auto-merges, 0.60–0.90 goes to the review queue, and below 0.60 counts as unrelated.
   - **Why 0.90:** a false merge sends a buyer to the wrong game, while a miss only shows one event twice until a reviewer fixes it. So auto-merge needs teams, venue and time to *all* agree, with at most three small guesses between the two listings.
5. **Group with complete linkage.** A listing joins a group only if it clears 0.90 with *every* member, so one weak link can't chain two games together. Group confidence is the weakest pair in the group.
6. **Postponed and make-up.** When the teams and venue match, the dates are under 14 days apart and one side is postponed or a make-up, the pair becomes a `POSSIBLE_RESCHEDULE` review item. It is never merged, because whether that is "the same event" is a product decision (see DECISIONS.md).

Every member keeps the notes on how it was read, for example: *"start_utc '2026-12-13 13:00:00' has no Z/offset, so it is not really UTC; treated as venue local time"*. Every group explains its confidence. A teammate can see exactly where to disagree.

## What I cut, and why

- **Database / Flyway.** The feeds are a fixed snapshot, so results are computed once at startup and held in memory. Persisting events and review decisions is the obvious next step, but it adds setup without adding judgment.
- **React UI.** The JSON and the text report show the same thing. With a 2-hour box, tests on the traps were worth more.
- **Fuzzy string matching** (edit distance etc.). Team and venue names go through an explicit alias list instead. It is less clever but predictable, and an unknown name fails safe (no merge) instead of half-matching "Miami" to something.
- **Review actions** (approve or reject a link). The queue is output only.
- **Pair scoring is O(n²).** That is fine for a feed snapshot. Real volume would first block candidates by date and venue.

## Main trade-offs

- **Precision over recall.** Some true duplicates will land in review instead of merging, for example the same game listed 20 minutes apart or a listing with no team names. That is deliberate.
- **The alias list is hand-maintained.** It is explicit and testable, but every new partner spelling needs an entry. Until it gets one, the listing just shows up unmerged; it is not wrongly merged.
- **The fixed weights are hand-picked, not learned.** They are easy to explain and argue with. With labelled review decisions they could be tuned later.
- **A feed's time zone label beats the venue's zone when both exist.** The venue zone is only a fallback, and using it costs confidence.

## With another day

Persist events and review decisions in Postgres. Then use reviewer approvals to grow the alias list and to measure precision and recall at different thresholds. That turns "I picked 0.90" into a number backed by data.

## How AI was used

- I used Claude (an AI coding assistant) to work through the dataset by hand and agree the approach: scores, blockers and the expected groups. It then wrote the code, tests and first drafts of these docs from that plan.
- **What the AI got wrong or left incomplete, caught during the build:**
  - The planned scoring gave a listing with no team names (TS-701) 0.50. That falls *below* the review band, so the case the brief wants reviewed would have been dropped as "unrelated". This was fixed with a neutral 0.20 for "team names missing, no contradiction", capped at 0.70.
  - The plan noted the SeatMart duplicate (SM-4401/SM-4409) but missed that GateList also lists the Chargers game twice (GL-17 and GL-99). The output now flags both.
  - One "ambiguous name" test first used "Miami vs Chicago". It passed for the wrong reason: "Chicago" isn't an alias at all, so the test never exercised the ambiguity logic. It was changed to "MIA vs CHI", which really does fit two leagues.
- **What I checked:** I ran the test suite (16 passing) and the startup report, and compared every group against the grouping I had worked out by hand from the three feeds: all 13 events and both review items matched. I also checked the trap cases by reading their scores and notes (the doubleheader, the Miami college/pro split, postponed vs make-up, and TS-701 staying in review), and I chose to keep TS-701 in review rather than lower the auto-merge bar.
