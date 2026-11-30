package com.bdone.matcher;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * A listing after interpretation. Every guess the normaliser made is recorded in {@code notes}
 * and, where it should cost confidence, in a flag.
 *
 * @param listing           the raw row
 * @param teamIds           canonical team ids, empty when the title has no recognisable matchup
 * @param teamNames         canonical names in title order (or raw names when unrecognised)
 * @param league            league shared by both teams, null when unknown
 * @param teamsFromContext  true if a short/ambiguous name ("MIA", "Miami") was resolved using the
 *                          opponent or venue rather than read directly
 * @param venueId           canonical venue id, null when the venue is not in the catalog
 * @param venueName         canonical venue name (or raw text when unknown)
 * @param venueAmbiguous    true if the venue alias is known to be shared ("The Garden")
 * @param startUtc          start instant, null if it could not be worked out
 * @param timeZoneInferred  true if the zone came from the venue instead of the feed
 * @param postponed         status says postponed
 * @param makeup            listing is marked as a make-up game (flag or title)
 * @param seriesLabel       stripped suffix such as "Game 2" or "Finals Game 3", null if none
 * @param notes             human readable explanations of every interpretation step
 */
public record NormalizedListing(
        Listing listing,
        Set<String> teamIds,
        List<String> teamNames,
        String league,
        boolean teamsFromContext,
        String venueId,
        String venueName,
        boolean venueAmbiguous,
        Instant startUtc,
        boolean timeZoneInferred,
        boolean postponed,
        boolean makeup,
        String seriesLabel,
        List<String> notes) {

    public String id() {
        return listing.id();
    }

    public boolean hasTeams() {
        return !teamIds.isEmpty();
    }
}
