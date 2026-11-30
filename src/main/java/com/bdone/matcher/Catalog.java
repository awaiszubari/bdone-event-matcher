package com.bdone.matcher;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Reference data: teams, venues and time zone labels.
 *
 * In production this would be a table (Postgres + Flyway) with an approval flow for new aliases.
 * Here it is hard-coded so the take-home runs with zero setup. Aliases are lower case.
 *
 * Some aliases are deliberately shared by several teams ("miami", "mia", "lac", "chi") so the
 * matcher has to resolve them from context instead of guessing.
 */
public final class Catalog {

    public record Team(String id, String name, String league, Set<String> aliases) {}

    public record Venue(String id, String name, ZoneId zone, Set<String> leagues, Set<String> aliases,
                        Map<String, String> ambiguousAliases) {}

    private final List<Team> teams = new ArrayList<>();
    private final List<Venue> venues = new ArrayList<>();
    private final Map<String, ZoneId> shortZones = new LinkedHashMap<>();

    public static Catalog defaults() {
        Catalog c = new Catalog();

        // NFL
        c.team("NFL-LAC", "Los Angeles Chargers", "NFL", "los angeles chargers", "chargers", "lac");
        c.team("NFL-MIA", "Miami Dolphins", "NFL", "miami dolphins", "dolphins", "miami", "mia");
        c.team("NFL-SF", "San Francisco 49ers", "NFL", "san francisco 49ers", "49ers", "niners", "sf");
        c.team("NFL-LAR", "Los Angeles Rams", "NFL", "los angeles rams", "rams", "lar");
        c.team("NFL-CHI", "Chicago Bears", "NFL", "chicago bears", "bears", "chi");
        // College football (the "Miami" trap)
        c.team("NCAAF-MIA", "Miami Hurricanes", "NCAAF", "miami hurricanes", "hurricanes", "miami");
        c.team("NCAAF-CLEM", "Clemson Tigers", "NCAAF", "clemson tigers", "clemson");
        // MLB
        c.team("MLB-NYY", "New York Yankees", "MLB", "new york yankees", "yankees", "nyy");
        c.team("MLB-BOS", "Boston Red Sox", "MLB", "boston red sox", "red sox", "bos");
        // NBA
        c.team("NBA-CHI", "Chicago Bulls", "NBA", "chicago bulls", "bulls", "chi");
        c.team("NBA-NYK", "New York Knicks", "NBA", "new york knicks", "knicks", "nyk");
        c.team("NBA-DEN", "Denver Nuggets", "NBA", "denver nuggets", "nuggets", "den");
        c.team("NBA-PHX", "Phoenix Suns", "NBA", "phoenix suns", "suns", "phx");
        c.team("NBA-MIA", "Miami Heat", "NBA", "miami heat", "heat", "miami", "mia");
        c.team("NBA-LAC", "LA Clippers", "NBA", "la clippers", "los angeles clippers", "clippers", "lac");
        // WNBA
        c.team("WNBA-NYL", "New York Liberty", "WNBA", "new york liberty", "liberty", "nyl");
        c.team("WNBA-CON", "Connecticut Sun", "WNBA", "connecticut sun", "sun", "con");

        c.venue("HARD-ROCK", "Hard Rock Stadium", "America/New_York", Set.of("NFL", "NCAAF"),
                Map.of(), "hard rock stadium", "hard rock stad.", "hard rock stad");
        c.venue("YANKEE-STADIUM", "Yankee Stadium", "America/New_York", Set.of("MLB"),
                Map.of(), "yankee stadium");
        c.venue("FENWAY", "Fenway Park", "America/New_York", Set.of("MLB"),
                Map.of(), "fenway park", "fenway");
        c.venue("UNITED-CENTER", "United Center", "America/Chicago", Set.of("NBA", "NHL"),
                Map.of(), "united center");
        c.venue("SOFI", "SoFi Stadium", "America/Los_Angeles", Set.of("NFL"),
                Map.of(), "sofi stadium", "sofi", "hollywood park (sofi)");
        c.venue("BALL-ARENA", "Ball Arena", "America/Denver", Set.of("NBA", "NHL"),
                Map.of(), "ball arena");
        c.venue("MSG", "Madison Square Garden", "America/New_York", Set.of("NBA", "WNBA", "NHL"),
                Map.of("the garden", "'The Garden' assumed to be Madison Square Garden; Boston's TD Garden uses the same nickname"),
                "madison square garden", "msg", "the garden");
        c.venue("MCG", "Melbourne Cricket Ground", "Australia/Melbourne", Set.of("AFL"),
                Map.of(), "mcg", "melbourne cricket ground");

        c.shortZones.put("ET", ZoneId.of("America/New_York"));
        c.shortZones.put("EST", ZoneId.of("America/New_York"));
        c.shortZones.put("EDT", ZoneId.of("America/New_York"));
        c.shortZones.put("CT", ZoneId.of("America/Chicago"));
        c.shortZones.put("CST", ZoneId.of("America/Chicago"));
        c.shortZones.put("CDT", ZoneId.of("America/Chicago"));
        c.shortZones.put("MT", ZoneId.of("America/Denver"));
        c.shortZones.put("PT", ZoneId.of("America/Los_Angeles"));
        c.shortZones.put("PST", ZoneId.of("America/Los_Angeles"));
        c.shortZones.put("PDT", ZoneId.of("America/Los_Angeles"));
        c.shortZones.put("AEDT", ZoneId.of("Australia/Sydney"));
        c.shortZones.put("AEST", ZoneId.of("Australia/Sydney"));
        return c;
    }

    private void team(String id, String name, String league, String... aliases) {
        teams.add(new Team(id, name, league, Set.of(aliases)));
    }

    private void venue(String id, String name, String zone, Set<String> leagues,
                       Map<String, String> ambiguous, String... aliases) {
        venues.add(new Venue(id, name, ZoneId.of(zone), leagues, Set.of(aliases), ambiguous));
    }

    /** All teams this name could refer to (empty if unknown). */
    public List<Team> teamCandidates(String rawName) {
        String key = normalize(rawName);
        return teams.stream().filter(t -> t.aliases().contains(key)).toList();
    }

    public Optional<Venue> venue(String rawName) {
        String key = normalize(rawName);
        Optional<Venue> exact = venues.stream().filter(v -> v.aliases().contains(key)).findFirst();
        if (exact.isPresent() || !key.contains(",")) {
            return exact;
        }
        // "Yankee Stadium, Bronx" -> try the part before the comma.
        String head = key.substring(0, key.indexOf(',')).trim();
        return venues.stream().filter(v -> v.aliases().contains(head)).findFirst();
    }

    public Optional<ZoneId> shortZone(String label) {
        return Optional.ofNullable(shortZones.get(label.trim().toUpperCase(Locale.ROOT)));
    }

    public Optional<Team> team(String id) {
        return teams.stream().filter(t -> t.id().equals(id)).findFirst();
    }

    static String normalize(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
