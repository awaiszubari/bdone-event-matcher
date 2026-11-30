# Decisions

## Questions for product before going further

1. **Is a postponed game and its make-up the same canonical event?**
   - If tickets carry over, they should be one event with a new date.
   - If they are refunded and resold, they are two events.
   - Today they are kept apart and linked as `POSSIBLE_RESCHEDULE` in review (REV-01: Bulls vs Knicks, 10 Dec vs 11 Dec).
2. **What should happen to a same-feed duplicate?** SeatMart lists the Chargers game twice (SM-4401, SM-4409), and so does GateList (GL-17, GL-99).
   - Today they merge silently into one event, plus a note.
   - Should we also tell the partner, or hide one listing so buyers don't see the same seats twice?
3. **When a feed's time zone label and the venue's time zone disagree, which wins?**
   - Today the feed label wins, and a note is added.
   - The venue's zone is only used when the feed gives none.
4. **Who owns the alias lists (teams, venues), and who approves a new alias?**
   - One wrong alias can cause false merges at scale, so this needs an owner and probably a review step.
5. **How much review queue can the team handle per day?**
   - That is the real input for the 0.90 / 0.60 thresholds.
   - More reviewers allow a stricter auto-merge bar. Fewer reviewers push it down, and push us to accept more risk.
6. **Should series labels ("Finals Game 3", "Game 2") count as a matching signal?**
   - Today they are stripped and only shown in the title.
   - They could confirm a no-team listing like TS-701 ("Conference Finals Game 3"). But labels differ between partners, so a mismatch shouldn't block.
7. **Is a listing with no team names (e.g. TS-701) ever allowed to auto-merge**, for example when venue, time and series label all agree? Today the answer is never.
8. **Do non-sport events (concerts) need matching too?**
   - Today two concerts at the same place and time would only reach review, never merge, because they have no team names.

## Assumptions made without asking

- A SeatMart `start_utc` with no `Z` or offset (SM-4409) is **venue local time**, not UTC. It is marked as an inferred time zone and costs confidence.
- A blank GateList `start_tz` (GL-99) means the **venue's time zone**. It is also marked as inferred.
- Short zone labels mean the region's *current* time. ET = America/New_York, CT = America/Chicago, MT = America/Denver and PT = America/Los_Angeles, with daylight saving handled by the zone. AEDT = Australia/Sydney.
- "The Garden" is **Madison Square Garden** in this data, because the GL-70 teams are New York Liberty and Connecticut Sun. Boston's TD Garden shares the nickname, so this costs 0.03 confidence.
- "Hollywood Park (SoFi)" and "Sofi Stadium" both mean SoFi Stadium. "Yankee Stadium, Bronx" means Yankee Stadium.
- Home/away order doesn't matter. "Dolphins vs Chargers" is the same game as "Chargers at Dolphins". No feed is consistent about which side is home.
- "Miami vs Clemson" is the **Miami Hurricanes** (college football). Clemson only exists as a college team, and only one same-league pairing fits.
- Start times more than 90 minutes apart are different events. That window covers feed rounding, but not the gap between doubleheader games.
- `venue_city` (SeatMart) is not used: the venue name already identifies the place.
- GL-55 "Melbourne vs Sydney" at the MCG is a real event with teams we don't recognise. It is kept as a singleton, not dropped.
- The feeds are a single snapshot. There is no history of earlier versions of a listing, so we can't see "this listing changed date".

## Decisions taken (and the alternative not taken)

| Decision | Alternative not taken | Why |
|---|---|---|
| Hard blockers before scoring | Let a strong score outweigh one bad signal | A 6-hour time gap with the same teams is a doubleheader, not noise. Points must never buy their way past that. |
| Auto-merge only at ≥ 0.90 | A lower bar with more automation | False merges are far worse than misses. 0.90 needs teams, venue and time to all agree. |
| Complete linkage (join only if strong with every member) | Single linkage / union-find | Single linkage lets A~B and B~C chain A and C together even when A and C conflict. |
| Group confidence = weakest pair | Average pair score | An average hides the one shaky member. The weakest pair is where a reviewer should look. |
| Explicit alias lists | Fuzzy string similarity | Fuzzy matching makes "Miami" close to every Miami team. An explicit list fails safe and is easy to audit. |
| Ambiguous name with no resolving context = no team info | Pick the most likely team | A guess that turns out wrong becomes a false merge. With no team info, the listing just shows up unmerged. |
