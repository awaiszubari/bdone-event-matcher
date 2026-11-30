package com.bdone.matcher;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reads the three partner CSVs, each with its own schema, into {@link Listing}s. */
public final class FeedLoader {

    public static final String FEED_A = "feed_a_ticket_source.csv";
    public static final String FEED_B = "feed_b_seat_mart.csv";
    public static final String FEED_C = "feed_c_gate_list.csv";

    private FeedLoader() {}

    public static List<Listing> loadAll(Path dataDir) {
        List<Listing> all = new ArrayList<>();
        for (Map<String, String> r : read(dataDir.resolve(FEED_A))) {
            all.add(new Listing("A", r.get("listing_id"), r.get("title"), r.get("venue_name"),
                    r.get("event_datetime_local"), r.get("timezone"), r.get("status"), ""));
        }
        for (Map<String, String> r : read(dataDir.resolve(FEED_B))) {
            // venue_city is kept out of matching on purpose: venue name already identifies the place.
            all.add(new Listing("B", r.get("id"), r.get("name"), r.get("venue"),
                    r.get("start_utc"), "", r.get("status"), ""));
        }
        for (Map<String, String> r : read(dataDir.resolve(FEED_C))) {
            all.add(new Listing("C", r.get("sku"), r.get("headline"), r.get("place"),
                    r.get("start"), r.get("start_tz"), "", r.get("flags")));
        }
        return all;
    }

    static List<Map<String, String>> read(Path file) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read feed " + file.toAbsolutePath(), e);
        }
        List<Map<String, String>> rows = new ArrayList<>();
        if (lines.isEmpty()) {
            return rows;
        }
        List<String> header = splitCsvLine(lines.get(0).replace("﻿", ""));
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) {
                continue;
            }
            List<String> cells = splitCsvLine(lines.get(i));
            Map<String, String> row = new HashMap<>();
            for (int c = 0; c < header.size(); c++) {
                row.put(header.get(c).trim(), c < cells.size() ? cells.get(c).trim() : "");
            }
            rows.add(row);
        }
        return rows;
    }

    /** Minimal RFC 4180 split: handles quoted cells with commas and doubled quotes. */
    static List<String> splitCsvLine(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else if (ch == '"') {
                    quoted = false;
                } else {
                    cur.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        out.add(cur.toString());
        return out;
    }
}
