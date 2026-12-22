package com.sepidoro.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Core timer state store ported 1:1 from Sepidoro FocusStore.swift.
 */
public class FocusStore {
    public interface Listener {
        void onStateChanged();
        void onMessage(String text);
    }

    private final Context context;
    private final SharedPreferences prefs;
    public final CloudSyncManager cloud;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();

    private boolean applying = false;
    private boolean syncing = false;
    private boolean syncAgain = false;
    private long lastCloudCheckMs = 0L;

    public int focusMinutes;
    public int shortMinutes;
    public int longMinutes;
    public int sessions;
    public boolean sound;
    public boolean autoNext;
    public String theme; // "System", "Light", "Dark"
    public long preferencesUpdatedMs;

    public Models.Phase phase = Models.Phase.FOCUS;
    public int remaining;
    private int savedRemaining;
    public boolean running = false;
    private Long deadlineMs = null;
    private String timerId = UUID.randomUUID().toString().toUpperCase();
    private long timerUpdatedMs = 0L;

    public List<Models.Entry> entries = new ArrayList<>();
    private Set<String> deletedIds = new HashSet<>();
    private Long historyResetAtMs = null;

    public String syncStatus = "Not connected";
    private MediaPlayer mediaPlayer;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            tick();
            if (isSyncConnected() && (System.currentTimeMillis() - lastCloudCheckMs > 30000L)) {
                syncNow();
            }
            handler.postDelayed(this, 250L);
        }
    };

    private final Runnable pendingSyncRunnable = new Runnable() {
        @Override
        public void run() {
            syncNow();
        }
    };

    public FocusStore(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences("sepidoro_prefs", Context.MODE_PRIVATE);
        this.cloud = new CloudSyncManager(this.context);

        focusMinutes = clampInt(prefs.getInt("focusMinutes", 50), 1, 99);
        shortMinutes = clampInt(prefs.getInt("shortMinutes", 10), 1, 99);
        longMinutes = clampInt(prefs.getInt("longMinutes", 10), 1, 99);
        sessions = clampInt(prefs.getInt("sessions", 4), 1, 99);
        sound = prefs.getBoolean("sound", true);
        autoNext = prefs.getBoolean("sepidoroAutoNext", true);
        theme = prefs.getString("theme", "System");
        preferencesUpdatedMs = prefs.getLong("preferencesUpdatedMs", 0L);

        remaining = focusMinutes * 60;
        savedRemaining = remaining;

        loadEntriesAndMarkers();
        loadTimerCheckpoint();

        if (isSyncConnected()) {
            syncStatus = "Waiting to sync";
        }
    }

    public void addListener(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    private void notifyChanged() {
        for (Listener l : new ArrayList<>(listeners)) {
            l.onStateChanged();
        }
    }

    private void notifyMessage(String msg) {
        for (Listener l : new ArrayList<>(listeners)) {
            l.onMessage(msg);
        }
    }

    public void startTicker() {
        handler.removeCallbacks(tickRunnable);
        tick();
        scheduleAlarms();
        handler.post(tickRunnable);
        if (isSyncConnected()) syncNow();
    }

    public void stopTicker() {
        handler.removeCallbacks(tickRunnable);
    }

    public boolean isSyncConnected() {
        return cloud.isConnected();
    }

    public int durationSeconds(Models.Phase p) {
        switch (p) {
            case SHORT: return shortMinutes * 60;
            case LONG: return longMinutes * 60;
            case FOCUS:
            default: return focusMinutes * 60;
        }
    }

    public String getTimeText() {
        int m = Math.max(0, remaining) / 60;
        int s = Math.max(0, remaining) % 60;
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    public float getProgress() {
        int total = Math.max(1, durationSeconds(phase));
        float p = 1f - (float) remaining / (float) total;
        return Math.max(0f, Math.min(1f, p));
    }

    public int getCompletedFocusCount() {
        int count = 0;
        for (Models.Entry e : entries) {
            if (e.phase == Models.Phase.FOCUS && !e.skipped) count++;
        }
        return count;
    }

    public void selectPhase(Models.Phase p) {
        phase = p;
        reset();
    }

    public void reset() {
        running = false;
        deadlineMs = null;
        remaining = durationSeconds(phase);
        timerId = UUID.randomUUID().toString().toUpperCase();
        checkpoint(System.currentTimeMillis(), true);
        scheduleAlarms();
        notifyChanged();
    }

    public void toggle() {
        if (running) {
            tick();
            running = false;
            deadlineMs = null;
        } else {
            if (remaining <= 0) remaining = durationSeconds(phase);
            deadlineMs = System.currentTimeMillis() + remaining * 1000L;
            running = true;
        }
        checkpoint(System.currentTimeMillis(), true);
        scheduleAlarms();
        notifyChanged();
    }

    public void skip() {
        boolean wasRunning = running;
        long now = System.currentTimeMillis();
        record(true, now);
        deadlineMs = wasRunning ? now + remaining * 1000L : null;
        running = wasRunning;
        checkpoint(now, true);
        scheduleAlarms();
        notifyChanged();
    }

    private void record(boolean skipped, long atMs) {
        boolean exists = deletedIds.contains(timerId);
        if (!exists) {
            for (Models.Entry e : entries) {
                if (e.id.equals(timerId)) {
                    exists = true;
                    break;
                }
            }
        }
        if (!exists) {
            int dur = durationSeconds(phase);
            int secs = skipped ? Math.max(0, dur - remaining) : dur;
            entries.add(0, new Models.Entry(timerId, atMs, phase, secs, skipped));
            saveEntries();
        }
        if (phase == Models.Phase.FOCUS) {
            int completed = getCompletedFocusCount();
            phase = (completed % Math.max(1, sessions) == 0) ? Models.Phase.LONG : Models.Phase.SHORT;
        } else {
            phase = Models.Phase.FOCUS;
        }
        remaining = durationSeconds(phase);
        timerId = Models.nextUuid(timerId);
    }

    public void tick() {
        if (!running || deadlineMs == null) return;
        long now = System.currentTimeMillis();
        long end = deadlineMs;
        boolean finished = false;
        long lastFinish = now;

        while (end <= now) {
            lastFinish = end;
            remaining = 0;
            record(false, end);
            finished = true;
            if (!autoNext) {
                running = false;
                deadlineMs = null;
                break;
            }
            end += durationSeconds(phase) * 1000L;
            deadlineMs = end;
        }

        boolean changed = finished;
        if (running && deadlineMs != null) {
            int left = (int) Math.max(0L, Math.ceil((deadlineMs - now) / 1000.0));
            if (left != remaining) {
                remaining = left;
                changed = true;
            }
        }

        if (finished) {
            checkpoint(lastFinish, true);
            scheduleAlarms();
            if (sound) playChime();
        }
        if (changed) notifyChanged();
    }

    public void updateDuration(Models.Phase p, int value) {
        int clamped = clampInt(value, 1, 99);
        boolean pristine = !running && phase == p && remaining == durationSeconds(p);
        switch (p) {
            case FOCUS: focusMinutes = clamped; break;
            case SHORT: shortMinutes = clamped; break;
            case LONG: longMinutes = clamped; break;
        }
        preferencesChanged();
        if (pristine) {
            remaining = durationSeconds(p);
            checkpoint(System.currentTimeMillis(), true);
        }
        notifyChanged();
    }

    public void setSessions(int value) {
        sessions = clampInt(value, 1, 12);
        preferencesChanged();
        notifyChanged();
    }

    public void setSound(boolean value) {
        sound = value;
        preferencesChanged();
        scheduleAlarms();
        notifyChanged();
    }

    public void setAutoNext(boolean value) {
        autoNext = value;
        preferencesChanged();
        scheduleAlarms();
        notifyChanged();
    }

    public void setTheme(String value) {
        theme = value;
        preferencesChanged();
        notifyChanged();
    }

    public void deleteHistory(Set<String> ids) {
        if (ids == null || ids.isEmpty()) return;
        deletedIds.addAll(ids);
        List<Models.Entry> kept = new ArrayList<>();
        for (Models.Entry e : entries) {
            if (!ids.contains(e.id)) kept.add(e);
        }
        entries = kept;
        saveHistoryMarkers();
        saveEntries();
        scheduleSync();
        notifyChanged();
    }

    public void resetHistory() {
        for (Models.Entry e : entries) deletedIds.add(e.id);
        historyResetAtMs = System.currentTimeMillis();
        entries.clear();
        saveHistoryMarkers();
        saveEntries();
        scheduleSync();
        notifyChanged();
    }

    private void preferencesChanged() {
        if (applying) return;
        preferencesUpdatedMs = System.currentTimeMillis();
        savePreferences();
        scheduleSync();
    }

    private void savePreferences() {
        prefs.edit()
                .putInt("focusMinutes", focusMinutes)
                .putInt("shortMinutes", shortMinutes)
                .putInt("longMinutes", longMinutes)
                .putInt("sessions", sessions)
                .putBoolean("sound", sound)
                .putBoolean("sepidoroAutoNext", autoNext)
                .putString("theme", theme)
                .putLong("preferencesUpdatedMs", preferencesUpdatedMs)
                .apply();
    }

    private void saveEntries() {
        try {
            JSONArray arr = new JSONArray();
            for (Models.Entry e : entries) arr.put(e.toJson());
            prefs.edit().putString("entriesJson", arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    private void saveHistoryMarkers() {
        JSONArray arr = new JSONArray();
        List<String> sorted = new ArrayList<>(deletedIds);
        Collections.sort(sorted);
        for (String id : sorted) arr.put(id);
        SharedPreferences.Editor ed = prefs.edit().putString("deletedHistoryIDs", arr.toString());
        if (historyResetAtMs != null) ed.putLong("historyResetAtMs", historyResetAtMs);
        ed.apply();
    }

    private void loadEntriesAndMarkers() {
        try {
            String delStr = prefs.getString("deletedHistoryIDs", "[]");
            JSONArray delArr = new JSONArray(delStr);
            for (int i = 0; i < delArr.length(); i++) {
                deletedIds.add(delArr.getString(i));
            }
        } catch (Exception ignored) {}

        if (prefs.contains("historyResetAtMs")) {
            historyResetAtMs = prefs.getLong("historyResetAtMs", 0L);
        }

        try {
            String entStr = prefs.getString("entriesJson", "[]");
            JSONArray arr = new JSONArray(entStr);
            long resetLimit = historyResetAtMs != null ? historyResetAtMs : Long.MIN_VALUE;
            for (int i = 0; i < arr.length(); i++) {
                Models.Entry e = Models.Entry.fromJson(arr.getJSONObject(i));
                if (!deletedIds.contains(e.id) && e.dateMs > resetLimit) {
                    entries.add(e);
                }
            }
            Models.sortEntries(entries);
        } catch (Exception ignored) {}
    }

    private void loadTimerCheckpoint() {
        String str = prefs.getString("timerCheckpointJson", null);
        if (str == null) return;
        try {
            Models.TimerState s = Models.TimerState.fromJson(new JSONObject(str));
            phase = s.phase;
            remaining = s.remaining;
            savedRemaining = s.remaining;
            deadlineMs = s.deadlineMs;
            running = s.deadlineMs != null;
            timerId = s.id;
            timerUpdatedMs = s.updatedMs;
        } catch (Exception ignored) {}
    }

    private void checkpoint(long atMs, boolean sync) {
        savedRemaining = remaining;
        timerUpdatedMs = atMs;
        try {
            Models.TimerState s = new Models.TimerState(phase, savedRemaining, deadlineMs, timerId, timerUpdatedMs);
            prefs.edit().putString("timerCheckpointJson", s.toJson().toString()).apply();
        } catch (Exception ignored) {}
        if (sync) scheduleSync();
    }

    public void playChime() {
        try {
            if (mediaPlayer != null) {
                mediaPlayer.release();
                mediaPlayer = null;
            }
            mediaPlayer = MediaPlayer.create(context, R.raw.chime);
            if (mediaPlayer != null) {
                mediaPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                    @Override
                    public void onCompletion(MediaPlayer mp) {
                        mp.release();
                    }
                });
                mediaPlayer.start();
            }
        } catch (Exception ignored) {}
    }

    private void scheduleAlarms() {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        // Cancel existing scheduled alarm
        Intent cancelIntent = new Intent(context, TimerAlarmReceiver.class);
        PendingIntent cancelPi = PendingIntent.getBroadcast(context, 4201, cancelIntent, flags);
        am.cancel(cancelPi);

        if (!sound || !running || deadlineMs == null) return;
        long triggerAt = deadlineMs;
        if (triggerAt <= System.currentTimeMillis()) return;

        Intent alarmIntent = new Intent(context, TimerAlarmReceiver.class);
        alarmIntent.putExtra(TimerAlarmReceiver.EXTRA_PHASE, phase.rawValue);
        alarmIntent.putExtra(TimerAlarmReceiver.EXTRA_NOTIF_ID, 4201);
        PendingIntent pi = PendingIntent.getBroadcast(context, 4201, alarmIntent, flags);

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi);
            }
        } catch (SecurityException e) {
            // Fallback on Android 12+ if exact alarm permission is denied
            am.set(AlarmManager.RTC_WAKEUP, triggerAt, pi);
        }
    }

    private void scheduleSync() {
        if (!isSyncConnected()) return;
        handler.removeCallbacks(pendingSyncRunnable);
        handler.postDelayed(pendingSyncRunnable, 1000L);
    }

    public void onSafFolderConnected(Uri treeUri) {
        cloud.connectSafFolder(treeUri);
        syncStatus = "Folder connected";
        notifyChanged();
        syncNow();
    }

    public void disconnectCloud() {
        cloud.disconnect();
        syncing = false;
        syncAgain = false;
        syncStatus = "Not connected";
        notifyChanged();
    }

    public void syncNow() {
        lastCloudCheckMs = System.currentTimeMillis();
        if (!isSyncConnected()) return;
        if (syncing) {
            syncAgain = true;
            return;
        }
        syncing = true;
        syncStatus = "Syncing…";
        notifyChanged();

        Models.Preferences p = new Models.Preferences(
                focusMinutes, shortMinutes, longMinutes, sessions,
                sound, autoNext, theme, preferencesUpdatedMs
        );
        Models.TimerState t = new Models.TimerState(phase, savedRemaining, deadlineMs, timerId, timerUpdatedMs);
        List<String> delList = new ArrayList<>(deletedIds);
        Collections.sort(delList);
        Models.SyncSnapshot snapshot = new Models.SyncSnapshot(entries, p, t, delList, historyResetAtMs);

        cloud.sync(snapshot, new CloudSyncManager.Callback<Models.SyncSnapshot>() {
            @Override
            public void onSuccess(Models.SyncSnapshot merged) {
                syncing = false;
                if (merged.deletedIDs != null) deletedIds.addAll(merged.deletedIDs);
                if (merged.historyResetAtMs != null) {
                    if (historyResetAtMs == null || merged.historyResetAtMs > historyResetAtMs) {
                        historyResetAtMs = merged.historyResetAtMs;
                    }
                }
                saveHistoryMarkers();

                Map<String, Models.Entry> map = new HashMap<>();
                for (Models.Entry e : entries) map.put(e.id, e);
                for (Models.Entry e : merged.entries) {
                    if (!map.containsKey(e.id)) map.put(e.id, e);
                }
                long resetLimit = historyResetAtMs != null ? historyResetAtMs : Long.MIN_VALUE;
                List<Models.Entry> newEntries = new ArrayList<>();
                for (Models.Entry e : map.values()) {
                    if (!deletedIds.contains(e.id) && e.dateMs > resetLimit) {
                        newEntries.add(e);
                    }
                }
                Models.sortEntries(newEntries);
                entries = newEntries;
                saveEntries();

                if (merged.preferences != null && merged.preferences.updatedMs > preferencesUpdatedMs) {
                    applying = true;
                    focusMinutes = clampInt(merged.preferences.focusMinutes, 1, 99);
                    shortMinutes = clampInt(merged.preferences.shortMinutes, 1, 99);
                    longMinutes = clampInt(merged.preferences.longMinutes, 1, 99);
                    sessions = clampInt(merged.preferences.sessions, 1, 99);
                    sound = merged.preferences.sound;
                    autoNext = merged.preferences.autoNext;
                    theme = merged.preferences.theme;
                    preferencesUpdatedMs = merged.preferences.updatedMs;
                    applying = false;
                    savePreferences();
                    if (!running) {
                        remaining = durationSeconds(phase);
                        checkpoint(timerUpdatedMs, false);
                    }
                }

                if (merged.timer != null && merged.timer.updatedMs > timerUpdatedMs) {
                    phase = merged.timer.phase;
                    remaining = clampInt(merged.timer.remaining, 0, durationSeconds(phase));
                    deadlineMs = merged.timer.deadlineMs;
                    running = deadlineMs != null;
                    timerId = merged.timer.id;
                    checkpoint(merged.timer.updatedMs, false);
                    tick();
                    scheduleAlarms();
                }

                syncStatus = CloudSyncManager.MODE_LOCAL_SERVER.equals(cloud.getMode())
                        ? "Local Mac synced"
                        : (CloudSyncManager.MODE_GDRIVE_REST.equals(cloud.getMode())
                        ? "Google Drive synced"
                        : "Folder synced");
                notifyChanged();

                if (syncAgain) {
                    syncAgain = false;
                    scheduleSync();
                }
            }

            @Override
            public void onError(String message) {
                syncing = false;
                syncStatus = "Sync error: " + message;
                notifyChanged();
                if (syncAgain) {
                    syncAgain = false;
                    scheduleSync();
                }
            }
        });
    }

    private int clampInt(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
