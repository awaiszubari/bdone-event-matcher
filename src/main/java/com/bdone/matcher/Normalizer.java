package com.bdone.matcher;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns raw partner rows into comparable facts: canonical teams, canonical venue, UTC start.
 * It never throws on bad data; anything it cannot read becomes "unknown" plus a note, so the
 * listing still shows up in the output.
 */
public final class Normalizer {

    private static final Pattern MATCHUP = Pattern.compile("\\s+(?:at|@|vs\\.?|v\\.?)\\s+", Pattern.CASE_INSENSITIVE);
    private static final Pattern DASH_SUFFIX = Pattern.compile("\\s+[-\u2013\u2014]\\s+(.+)$");
    private static final Pattern PAREN_SUFFIX = Pattern.compile("\\s*\\(([^)]*)\\)\\s*$");
    private static final Pattern HAS_OFFSET = Pattern.compile("(Z|[+-]\\d{2}:?\\d{2})$");

    private static final List<DateTimeFormatter> LOCAL_FORMATS = List.of(
            fmt("yyyy-MM-dd HH:mm[:ss]"),
            fmt("yyyy-MM-dd'T'HH:mm[:ss]"),
            fmt("yyyy-MM-dd h:mm[ ]a"),
            fmt("yyyy-MM-dd h[ ]a"));

    private final Catalog catalog;

    public Normalizer(Catalog catalog) {
        this.catalog = catalog;
    }

    public NormalizedListing normalize(Listing l) {
        List<String> notes = new ArrayList<>();

        // ---- venue -------------------------------------------------------------------------
        Optional<Catalog.Venue> venue = catalog.venue(l.venue());
        boolean venueAmbiguous = false;
        if (venue.isEmpty()) {
            notes.add("Venue '" + l.venue() + "' is not in the venue list; venue treated as unknown");
        } else {
            String alias = Catalog.normalize(l.venue());
            String warning = venue.get().ambiguousAliases().get(alias);
            if (warning != null) {
                venueAmbiguous = true;
                notes.add(warning);
            } else if (!venue.get().name().equalsIgnoreCase(l.venue().trim())) {
                notes.add("Venue '" + l.venue() + "' read as " + venue.get().name());
            }
        }

        // ---- title: strip series / make-up suffixes, then split the matchup -----------------
        String title = l.title() == null ? "" : l.title().trim();
        String seriesLabel = null;
        boolean makeup = l.flags() != null && l.flags().toLowerCase(Locale.ROOT).contains("makeup");
        Matcher paren = PAREN_SUFFIX.matcher(title);
        if (paren.find()) {
            String inner = paren.group(1).trim();
            if (inner.toLowerCase(Locale.ROOT).replace("-", "").contains("makeup")) {
                makeup = true;
            } else {
                seriesLabel = inner;
            }
            title = title.substring(0, paren.start()).trim();
        }
        Matcher dash = DASH_SUFFIX.matcher(title);
        if (dash.find()) {
            seriesLabel = dash.group(1).trim();
            title = title.substring(0, dash.start()).trim();
        }
        if (makeup) {
            notes.add("Marked as a make-up game");
        }

        Set<String> teamIds = new LinkedHashSet<>();
        List<String> teamNames = new ArrayList<>();
        String league = null;
        boolean teamsFromContext = false;

        String[] sides = MATCHUP.split(title);
        if (sides.length != 2) {
            notes.add("No 'X vs Y' / 'X at Y' matchup in title; no team information");
        } else {
            List<Catalog.Team> left = catalog.teamCandidates(sides[0]);
            List<Catalog.Team> right = catalog.teamCandidates(sides[1]);
            if (left.isEmpty() || right.isEmpty()) {
                teamNames.add(sides[0].trim());
                teamNames.add(sides[1].trim());
                notes.add("Team names '" + sides[0].trim() + "' / '" + sides[1].trim()
                        + "' not in the team list; treated as no team information");
            } else {
                List<Catalog.Team[]> pairs = new ArrayList<>();
                for (Catalog.Team a : left) {
                    for (Catalog.Team b : right) {
                        if (a.league().equals(b.league()) && !a.id().equals(b.id())) {
                            pairs.add(new Catalog.Team[] {a, b});
                        }
                    }
                }
                if (pairs.size() > 1 && venue.isPresent()) {
                    List<Catalog.Team[]> atVenue = pairs.stream()
                            .filter(p -> venue.get().leagues().contains(p[0].league())).toList();
                    if (!atVenue.isEmpty()) {
                        pairs = atVenue;
                    }
                }
                if (pairs.size() == 1) {
                    Catalog.Team a = pairs.get(0)[0];
                    Catalog.Team b = pairs.get(0)[1];
                    teamIds.add(a.id());
                    teamIds.add(b.id());
                    teamNames.add(a.name());
                    teamNames.add(b.name());
                    league = a.league();
                    if (left.size() > 1 || right.size() > 1) {
                        teamsFromContext = true;
                        notes.add("Ambiguous names '" + sides[0].trim() + "' / '" + sides[1].trim()
                                + "' resolved from context to " + a.name() + " vs " + b.name() + " (" + league + ")");
                    }
                } else {
                    teamNames.add(sides[0].trim());
                    teamNames.add(sides[1].trim());
                    notes.add(pairs.isEmpty()
                            ? "Names '" + sides[0].trim() + "' / '" + sides[1].trim() + "' do not form a same-league matchup; treated as no team information"
                            : "Names '" + sides[0].trim() + "' / '" + sides[1].trim() + "' fit " + pairs.size() + " matchups even with venue context; treated as no team information");
                }
            }
        }

        // ---- start time ----------------------------------------------------------------------
        Instant start = null;
        boolean zoneInferred = false;
        String rawStart = l.start() == null ? "" : l.start().trim();
        ZoneId venueZone = venue.map(Catalog.Venue::zone).orElse(null);
        if (rawStart.isEmpty()) {
            notes.add("No start time given");
        } else if (HAS_OFFSET.matcher(rawStart).find()) {
            try {
                start = OffsetDateTime.parse(rawStart.replace(' ', 'T')).toInstant();
            } catch (DateTimeParseException e) {
                notes.add("Could not read start time '" + rawStart + "'");
            }
        } else {
            LocalDateTime local = parseLocal(rawStart);
            if (local == null) {
                notes.add("Could not read start time '" + rawStart + "'");
            } else {
                ZoneId zone = resolveZone(l.zone());
                if (zone == null) {
                    zone = venueZone;
                    zoneInferred = true;
                    if (zone == null) {
                        notes.add("Start '" + rawStart + "' has no time zone and the venue is unknown; start treated as unknown");
                    } else if ("B".equals(l.feed())) {
                        notes.add("start_utc '" + rawStart + "' has no Z/offset, so it is not really UTC; treated as venue local time ("
                                + zone + "), time zone inferred");
                    } else if (l.zone() == null || l.zone().isBlank()) {
                        notes.add("Time zone blank; used the venue's zone (" + zone + "), time zone inferred");
                    } else {
                        notes.add("Unknown time zone label '" + l.zone() + "'; used the venue's zone (" + zone + "), time zone inferred");
                    }
                }
                if (zone != null) {
                    start = local.atZone(zone).toInstant();
                    if (!zoneInferred && venueZone != null && !venueZone.getRules().getOffset(start)
                            .equals(zone.getRules().getOffset(start))) {
                        notes.add("Feed time zone " + zone + " differs from the venue's zone " + venueZone + "; feed label trusted");
                    }
                }
            }
        }

        boolean postponed = l.status() != null && l.status().equalsIgnoreCase("postponed");
        if (postponed) {
            notes.add("Status: postponed");
        }

        return new NormalizedListing(l, Set.copyOf(teamIds), List.copyOf(teamNames), league, teamsFromContext,
                venue.map(Catalog.Venue::id).orElse(null),
                venue.map(Catalog.Venue::name).orElse(l.venue()),
                venueAmbiguous, start, zoneInferred, postponed, makeup, seriesLabel, List.copyOf(notes));
    }

    private ZoneId resolveZone(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        if (raw.contains("/")) {
            try {
                return ZoneId.of(raw.trim());
            } catch (DateTimeException e) {
                return null;
            }
        }
        return catalog.shortZone(raw).orElse(null);
    }

    private static LocalDateTime parseLocal(String raw) {
        for (DateTimeFormatter f : LOCAL_FORMATS) {
            try {
                return LocalDateTime.parse(raw, f);
            } catch (DateTimeParseException ignored) {
                // try the next format
            }
        }
        return null;
    }

    private static DateTimeFormatter fmt(String pattern) {
        return new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern).toFormatter(Locale.US);
    }
}
