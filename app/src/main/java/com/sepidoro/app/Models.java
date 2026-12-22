package com.sepidoro.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Data models matching Sepidoro iOS / macOS v2.2 exactly.
 * Swift's default JSONEncoder encodes Date as seconds since 2001-01-01T00:00:00Z
 * (Apple reference date = Unix epoch + 978307200.0 seconds).
 */
public class Models {
    public static final double APPLE_EPOCH_OFFSET_SECONDS = 978307200.0;

    public static double unixMsToAppleDate(long unixMs) {
        return (unixMs / 1000.0) - APPLE_EPOCH_OFFSET_SECONDS;
    }

    public static long appleDateToUnixMs(double appleSeconds) {
        return Math.round((appleSeconds + APPLE_EPOCH_OFFSET_SECONDS) * 1000.0);
    }

    public enum Phase {
        FOCUS("Focus"),
        SHORT("Short break"),
        LONG("Long break");

        public final String rawValue;

        Phase(String rawValue) {
            this.rawValue = rawValue;
        }

        public static Phase fromRaw(String raw) {
            if (raw == null) return FOCUS;
            for (Phase p : values()) {
                if (p.rawValue.equals(raw)) return p;
            }
            return FOCUS;
        }
    }

    public static class Entry {
        public String id;
        public long dateMs;
        public Phase phase;
        public int seconds;
        public boolean skipped;

        public Entry(String id, long dateMs, Phase phase, int seconds, boolean skipped) {
            this.id = id != null ? id : UUID.randomUUID().toString().toUpperCase();
            this.dateMs = dateMs;
            this.phase = phase != null ? phase : Phase.FOCUS;
            this.seconds = Math.max(0, seconds);
            this.skipped = skipped;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("date", unixMsToAppleDate(dateMs));
            obj.put("phase", phase.rawValue);
            obj.put("seconds", seconds);
            obj.put("skipped", skipped);
            return obj;
        }

        public static Entry fromJson(JSONObject obj) throws JSONException {
            String id = obj.getString("id");
            double dateApple = obj.getDouble("date");
            Phase phase = Phase.fromRaw(obj.optString("phase", "Focus"));
            int seconds = obj.optInt("seconds", 0);
            boolean skipped = obj.optBoolean("skipped", false);
            return new Entry(id, appleDateToUnixMs(dateApple), phase, seconds, skipped);
        }
    }

    public static class Preferences {
        public int focusMinutes;
        public int shortMinutes;
        public int longMinutes;
        public int sessions;
        public boolean sound;
        public boolean autoNext;
        public String theme; // "System", "Light", "Dark"
        public long updatedMs;

        public Preferences(int focusMinutes, int shortMinutes, int longMinutes, int sessions,
                           boolean sound, boolean autoNext, String theme, long updatedMs) {
            this.focusMinutes = clamp(focusMinutes, 1, 99);
            this.shortMinutes = clamp(shortMinutes, 1, 99);
            this.longMinutes = clamp(longMinutes, 1, 99);
            this.sessions = clamp(sessions, 1, 99);
            this.sound = sound;
            this.autoNext = autoNext;
            this.theme = theme != null ? theme : "System";
            this.updatedMs = updatedMs;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            obj.put("autoNext", autoNext);
            obj.put("focusMinutes", focusMinutes);
            obj.put("longMinutes", longMinutes);
            obj.put("sessions", sessions);
            obj.put("shortMinutes", shortMinutes);
            obj.put("sound", sound);
            obj.put("theme", theme);
            obj.put("updated", unixMsToAppleDate(updatedMs));
            return obj;
        }

        public static Preferences fromJson(JSONObject obj) {
            return new Preferences(
                    obj.optInt("focusMinutes", 50),
                    obj.optInt("shortMinutes", 10),
                    obj.optInt("longMinutes", 10),
                    obj.optInt("sessions", 4),
                    obj.optBoolean("sound", true),
                    obj.optBoolean("autoNext", true),
                    obj.optString("theme", "System"),
                    obj.has("updated") ? appleDateToUnixMs(obj.optDouble("updated", -APPLE_EPOCH_OFFSET_SECONDS)) : 0L
            );
        }
    }

    public static class TimerState {
        public Phase phase;
        public int remaining;
        public Long deadlineMs; // nullable
        public String id;
        public long updatedMs;

        public TimerState(Phase phase, int remaining, Long deadlineMs, String id, long updatedMs) {
            this.phase = phase != null ? phase : Phase.FOCUS;
            this.remaining = Math.max(0, remaining);
            this.deadlineMs = deadlineMs;
            this.id = id != null ? id : UUID.randomUUID().toString().toUpperCase();
            this.updatedMs = updatedMs;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            if (deadlineMs != null) {
                obj.put("deadline", unixMsToAppleDate(deadlineMs));
            }
            obj.put("id", id);
            obj.put("phase", phase.rawValue);
            obj.put("remaining", remaining);
            obj.put("updated", unixMsToAppleDate(updatedMs));
            return obj;
        }

        public static TimerState fromJson(JSONObject obj) throws JSONException {
            Phase phase = Phase.fromRaw(obj.optString("phase", "Focus"));
            int remaining = obj.optInt("remaining", 0);
            Long deadlineMs = obj.has("deadline") && !obj.isNull("deadline")
                    ? appleDateToUnixMs(obj.getDouble("deadline")) : null;
            String id = obj.optString("id", UUID.randomUUID().toString().toUpperCase());
            long updatedMs = obj.has("updated") && !obj.isNull("updated")
                    ? appleDateToUnixMs(obj.getDouble("updated")) : Long.MIN_VALUE / 2;
            return new TimerState(phase, remaining, deadlineMs, id, updatedMs);
        }
    }

    public static class SyncSnapshot {
        public List<Entry> entries;
        public Preferences preferences;
        public TimerState timer; // nullable
        public List<String> deletedIDs;
        public Long historyResetAtMs; // nullable

        public SyncSnapshot(List<Entry> entries, Preferences preferences, TimerState timer,
                            List<String> deletedIDs, Long historyResetAtMs) {
            this.entries = entries != null ? new ArrayList<>(entries) : new ArrayList<>();
            this.preferences = preferences;
            this.timer = timer;
            this.deletedIDs = deletedIDs != null ? new ArrayList<>(deletedIDs) : new ArrayList<>();
            this.historyResetAtMs = historyResetAtMs;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject obj = new JSONObject();
            List<String> sortedDeleted = new ArrayList<>(deletedIDs);
            Collections.sort(sortedDeleted);
            JSONArray delArr = new JSONArray();
            for (String id : sortedDeleted) delArr.put(id);
            obj.put("deletedIDs", delArr);

            JSONArray entryArr = new JSONArray();
            for (Entry e : entries) entryArr.put(e.toJson());
            obj.put("entries", entryArr);

            if (historyResetAtMs != null) {
                obj.put("historyResetAt", unixMsToAppleDate(historyResetAtMs));
            }
            obj.put("preferences", preferences.toJson());
            if (timer != null) {
                obj.put("timer", timer.toJson());
            }
            return obj;
        }

        public static SyncSnapshot fromJson(String jsonString) throws JSONException {
            JSONObject obj = new JSONObject(jsonString);
            List<Entry> entries = new ArrayList<>();
            JSONArray entryArr = obj.optJSONArray("entries");
            if (entryArr != null) {
                for (int i = 0; i < entryArr.length(); i++) {
                    entries.add(Entry.fromJson(entryArr.getJSONObject(i)));
                }
            }
            Preferences prefs = obj.has("preferences") && !obj.isNull("preferences")
                    ? Preferences.fromJson(obj.getJSONObject("preferences"))
                    : new Preferences(50, 10, 10, 4, true, true, "System", 0L);

            TimerState timer = obj.has("timer") && !obj.isNull("timer")
                    ? TimerState.fromJson(obj.getJSONObject("timer")) : null;

            List<String> deletedIDs = new ArrayList<>();
            JSONArray delArr = obj.optJSONArray("deletedIDs");
            if (delArr != null) {
                for (int i = 0; i < delArr.length(); i++) {
                    deletedIDs.add(delArr.getString(i));
                }
            }

            Long historyResetAtMs = obj.has("historyResetAt") && !obj.isNull("historyResetAt")
                    ? appleDateToUnixMs(obj.getDouble("historyResetAt")) : null;

            return new SyncSnapshot(entries, prefs, timer, deletedIDs, historyResetAtMs);
        }
    }

    public static void sortEntries(List<Entry> list) {
        Collections.sort(list, new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                if (a.dateMs == b.dateMs) {
                    return a.id.compareTo(b.id);
                }
                return Long.compare(b.dateMs, a.dateMs);
            }
        });
    }

    public static String nextUuid(String current) {
        try {
            UUID u = UUID.fromString(current);
            long lsb = u.getLeastSignificantBits();
            long msb = u.getMostSignificantBits();
            lsb += 1L;
            if (lsb == 0L) msb += 1L;
            return new UUID(msb, lsb).toString().toUpperCase();
        } catch (Exception e) {
            return UUID.randomUUID().toString().toUpperCase();
        }
    }

    public static int clamp(int val, int min, int max) {
        return Math.max(min, Math.min(max, val));
    }
}
