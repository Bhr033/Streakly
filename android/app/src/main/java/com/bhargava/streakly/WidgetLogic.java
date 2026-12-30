package com.bhargava.streakly;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure habit maths for the home-screen widgets (no Android classes in here).
 * This mirrors the website's rules in web/index.html: isScheduled, isDoneOnDate,
 * calcOverallStreak. If you change those rules on the website, change them here too.
 */
final class WidgetLogic {

    static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    /** Longest habit name (letters) shown on a widget row before we start shortening. */
    static final int MAX_SHORT = 16;

    static final class Habit {
        String id = "";
        String name = "";
        String emoji = "";
        String color = "";
        boolean daily = true;
        Set<Integer> days = new HashSet<>();   // Sunday = 0 ... Saturday = 6
        LocalDate created = LocalDate.now(IST);
        int target = 1;
        Map<String, Integer> logs = new HashMap<>(); // "2026-12-15" -> count
    }

    static LocalDate today() {
        return ZonedDateTime.now(IST).toLocalDate();
    }

    static int dow(LocalDate d) {
        return d.getDayOfWeek().getValue() % 7;
    }

    static boolean isActive(Habit h, LocalDate d) {
        return !d.isBefore(h.created);
    }

    static boolean isScheduled(Habit h, LocalDate d) {
        return h.daily || h.days.contains(dow(d));
    }

    static int count(Habit h, LocalDate d) {
        Integer v = h.logs.get(d.toString());
        return v == null ? 0 : v;
    }

    static boolean isDone(Habit h, LocalDate d) {
        return count(h, d) >= h.target;
    }

    /** Habits that need doing on this date. */
    static List<Habit> dueOn(List<Habit> all, LocalDate d) {
        List<Habit> out = new ArrayList<>();
        for (Habit h : all) if (isActive(h, d) && isScheduled(h, d)) out.add(h);
        return out;
    }

    /** Days in a row on which EVERY scheduled habit was completed (today gets a grace until it ends). */
    static int overallStreak(List<Habit> all, LocalDate today) {
        if (all.isEmpty()) return 0;
        LocalDate earliest = null;
        for (Habit h : all) if (earliest == null || h.created.isBefore(earliest)) earliest = h.created;
        int streak = 0;
        LocalDate cursor = today;
        while (!cursor.isBefore(earliest)) {
            List<Habit> due = dueOn(all, cursor);
            if (due.isEmpty()) { cursor = cursor.minusDays(1); continue; }
            boolean allDone = true;
            for (Habit h : due) if (!isDone(h, cursor)) { allDone = false; break; }
            if (allDone) { streak++; cursor = cursor.minusDays(1); }
            else if (cursor.equals(today)) { cursor = cursor.minusDays(1); }
            else break;
        }
        return streak;
    }

    static final int DAY_NONE = 0, DAY_DONE = 1, DAY_MISSED = 2, DAY_TODAY_PENDING = 3;
    static final int DAY_MISSED_30 = 4, DAY_MISSED_50 = 5, DAY_MISSED_70 = 6, DAY_MISSED_OVER_70 = 7;

    /** Status of this week, fixed order: index 0 = Sunday ... 6 = Saturday. Days still to come are blank. */
    static int[] currentWeek(List<Habit> all, LocalDate today) {
        int[] out = new int[7];
        for (int i = 0; i < 7; i++) {
            LocalDate d = today.minusDays(dow(today) - i);
            if (d.isAfter(today)) { out[i] = DAY_NONE; continue; }
            List<Habit> due = dueOn(all, d);
            if (due.isEmpty()) { out[i] = DAY_NONE; continue; }
            int missed = 0;
            for (Habit h : due) if (!isDone(h, d)) missed++;
            if (missed == 0) {
                out[i] = DAY_DONE;
            } else if (d.equals(today)) {
                out[i] = DAY_TODAY_PENDING;
            } else if (missed * 100 <= 30 * due.size()) {
                out[i] = DAY_MISSED_30;
            } else if (missed * 100 <= 50 * due.size()) {
                out[i] = DAY_MISSED_50;
            } else if (missed * 100 <= 70 * due.size()) {
                out[i] = DAY_MISSED_70;
            } else {
                out[i] = DAY_MISSED_OVER_70;
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- short names

    private static final Set<String> FILLER = new HashSet<>(Arrays.asList(
            "a", "an", "the", "to", "of", "for", "and", "my", "your", "some", "at", "in", "on",
            "with", "do", "go", "get", "daily", "every", "each"));

    private static final Map<String, String> ABBR = new HashMap<>();
    static {
        ABBR.put("minutes", "min"); ABBR.put("minute", "min"); ABBR.put("mins", "min");
        ABBR.put("hours", "hrs");   ABBR.put("hour", "hr");
        ABBR.put("litres", "L");    ABBR.put("liters", "L"); ABBR.put("litre", "L"); ABBR.put("liter", "L");
        ABBR.put("kilometers", "km"); ABBR.put("kilometres", "km");
        ABBR.put("kilometer", "km");  ABBR.put("kilometre", "km");
        ABBR.put("workout", "workout"); ABBR.put("exercise", "exercise");
        ABBR.put("meditation", "meditate");
    }

    /**
     * Makes a habit name short enough for a widget row.
     *  "Go for a run in the morning" -> "run morning"
     *  "Meditate for 10 minutes"     -> "Meditate 10 min"
     *  "Read 20 pages of a book"     -> "Read 20 pages"
     * Names that already fit are left exactly as the user typed them.
     */
    static String shortName(String raw) {
        String name = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (name.length() <= MAX_SHORT) return name;

        // 1) drop filler words
        List<String> words = new ArrayList<>();
        for (String w : name.split(" ")) {
            if (!FILLER.contains(w.toLowerCase())) words.add(w);
        }
        if (words.isEmpty()) words.addAll(Arrays.asList(name.split(" ")));
        String joined = String.join(" ", words);
        if (joined.length() <= MAX_SHORT) return joined;

        // 2) abbreviate common long words (minutes -> min ...)
        List<String> abbr = new ArrayList<>();
        for (String w : words) {
            String a = ABBR.get(w.toLowerCase());
            abbr.add(a != null ? a : w);
        }
        joined = String.join(" ", abbr);
        if (joined.length() <= MAX_SHORT) return joined;

        // 3) keep as many whole words as fit, from the start
        StringBuilder sb = new StringBuilder();
        for (String w : abbr) {
            int need = sb.length() == 0 ? w.length() : sb.length() + 1 + w.length();
            if (need > MAX_SHORT) break;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
        }
        if (sb.length() > 0) return sb.toString();

        // 4) a single very long word: cut it
        String first = abbr.get(0);
        return first.substring(0, MAX_SHORT - 1) + "…";
    }

    private WidgetLogic() {}
}
