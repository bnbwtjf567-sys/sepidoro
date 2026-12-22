package com.sepidoro.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * MainActivity hosting Timer, History, and Settings tabs.
 * Designed to run smoothly on Android 5.0 (API 21) including Samsung Galaxy Tab 3.
 */
public class MainActivity extends AppCompatActivity implements FocusStore.Listener {
    private static final int REQ_OPEN_TREE = 5001;
    private static final int REQ_POST_NOTIF = 5002;

    private FocusStore store;

    private ScrollView tabTimer, tabHistory, tabSettings;
    private Button navTimer, navHistory, navSettings;

    // Timer tab
    private TextView badgeCloudStatus, txtPhaseLabel, txtTimerDisplay, txtTimerState, txtCompletedCount;
    private Button btnPhaseFocus, btnPhaseShort, btnPhaseLong, btnToggle, btnReset, btnSkip;
    private TimerRingView timerRing;

    // History tab
    private Button btnHistorySelect, btnDeleteSelected;
    private WeeklyChartView weeklyChart;
    private LinearLayout historyListContainer;
    private boolean selectingHistory = false;
    private final Set<String> selectedHistoryIds = new HashSet<>();

    // Settings tab
    private TextView txtFocusVal, txtShortVal, txtLongVal, txtSessionsVal, txtSyncStatus;
    private Switch switchAutoNext, switchSound;
    private EditText editLocalServer, editClientId;
    private Button btnLocalServer, btnGDriveOAuth, btnPickFolder, btnSyncNow, btnDisconnect, btnResetHistory;
    private LinearLayout layoutSyncActions;
    private Button btnThemeSystem, btnThemeLight, btnThemeDark;

    private boolean updatingUi = false;
    private int currentTab = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        store = new FocusStore(this);
        applyThemeMode(store.theme, false);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        wireEvents();
        handleOAuthIntent(getIntent());
        switchTab(0);
        renderAll();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleOAuthIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        store.addListener(this);
        store.startTicker();
        renderAll();
    }

    @Override
    protected void onPause() {
        super.onPause();
        store.removeListener(this);
        store.stopTicker();
        if (store.isSyncConnected()) store.syncNow();
    }

    private void bindViews() {
        tabTimer = findViewById(R.id.tab_timer);
        tabHistory = findViewById(R.id.tab_history);
        tabSettings = findViewById(R.id.tab_settings);
        navTimer = findViewById(R.id.nav_timer);
        navHistory = findViewById(R.id.nav_history);
        navSettings = findViewById(R.id.nav_settings);

        badgeCloudStatus = findViewById(R.id.badge_cloud_status);
        txtPhaseLabel = findViewById(R.id.txt_phase_label);
        txtTimerDisplay = findViewById(R.id.txt_timer_display);
        txtTimerState = findViewById(R.id.txt_timer_state);
        txtCompletedCount = findViewById(R.id.txt_completed_count);
        btnPhaseFocus = findViewById(R.id.btn_phase_focus);
        btnPhaseShort = findViewById(R.id.btn_phase_short);
        btnPhaseLong = findViewById(R.id.btn_phase_long);
        btnToggle = findViewById(R.id.btn_toggle);
        btnReset = findViewById(R.id.btn_reset);
        btnSkip = findViewById(R.id.btn_skip);
        timerRing = findViewById(R.id.timer_ring);

        btnHistorySelect = findViewById(R.id.btn_history_select);
        btnDeleteSelected = findViewById(R.id.btn_delete_selected);
        weeklyChart = findViewById(R.id.weekly_chart);
        historyListContainer = findViewById(R.id.history_list_container);

        txtSyncStatus = findViewById(R.id.txt_sync_status);
        switchAutoNext = findViewById(R.id.switch_auto_next);
        switchSound = findViewById(R.id.switch_sound);
        editLocalServer = findViewById(R.id.edit_local_server);
        editLocalServer.setText(store.cloud.getLocalServerUrl());
        btnLocalServer = findViewById(R.id.btn_local_server);
        editClientId = findViewById(R.id.edit_client_id);
        editClientId.setText(store.cloud.getClientId());
        btnGDriveOAuth = findViewById(R.id.btn_gdrive_oauth);
        btnPickFolder = findViewById(R.id.btn_pick_folder);
        btnSyncNow = findViewById(R.id.btn_sync_now);
        btnDisconnect = findViewById(R.id.btn_disconnect);
        btnResetHistory = findViewById(R.id.btn_reset_history);
        layoutSyncActions = findViewById(R.id.layout_sync_actions);

        btnThemeSystem = findViewById(R.id.btn_theme_system);
        btnThemeLight = findViewById(R.id.btn_theme_light);
        btnThemeDark = findViewById(R.id.btn_theme_dark);

        txtFocusVal = setupStepper(R.id.row_focus_min, "Focus", new Runnable() {
            @Override public void run() { store.updateDuration(Models.Phase.FOCUS, store.focusMinutes - 1); }
        }, new Runnable() {
            @Override public void run() { store.updateDuration(Models.Phase.FOCUS, store.focusMinutes + 1); }
        });

        txtShortVal = setupStepper(R.id.row_short_min, "Short break", new Runnable() {
            @Override public void run() { store.updateDuration(Models.Phase.SHORT, store.shortMinutes - 1); }
        }, new Runnable() {
            @Override public void run() { store.updateDuration(Models.Phase.SHORT, store.shortMinutes + 1); }
        });

        txtLongVal = setupStepper(R.id.row_long_min, "Long break", new Runnable() {
            @Override public void run() { store.updateDuration(Models.Phase.LONG, store.longMinutes - 1); }
        }, new Runnable() {
            @Override public void run() { store.updateDuration(Models.Phase.LONG, store.longMinutes + 1); }
        });

        txtSessionsVal = setupStepper(R.id.row_sessions, "Sessions per cycle", new Runnable() {
            @Override public void run() { store.setSessions(store.sessions - 1); }
        }, new Runnable() {
            @Override public void run() { store.setSessions(store.sessions + 1); }
        });
    }

    private TextView setupStepper(int includeId, String label, final Runnable onMinus, final Runnable onPlus) {
        View row = findViewById(includeId);
        ((TextView) row.findViewById(R.id.stepper_label)).setText(label);
        row.findViewById(R.id.stepper_minus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onMinus.run(); }
        });
        row.findViewById(R.id.stepper_plus).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onPlus.run(); }
        });
        return row.findViewById(R.id.stepper_value);
    }

    private void wireEvents() {
        navTimer.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(0); }
        });
        navHistory.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(1); }
        });
        navSettings.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(2); }
        });

        btnPhaseFocus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { store.selectPhase(Models.Phase.FOCUS); }
        });
        btnPhaseShort.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { store.selectPhase(Models.Phase.SHORT); }
        });
        btnPhaseLong.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { store.selectPhase(Models.Phase.LONG); }
        });

        btnToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!store.running && store.sound) requestNotificationPermissionIfNeeded();
                store.toggle();
            }
        });
        btnReset.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { store.reset(); }
        });
        btnSkip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { store.skip(); }
        });

        btnHistorySelect.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                selectingHistory = !selectingHistory;
                selectedHistoryIds.clear();
                renderHistory();
            }
        });
        btnDeleteSelected.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (selectedHistoryIds.isEmpty()) return;
                confirmDeleteEntries(new HashSet<>(selectedHistoryIds));
            }
        });

        switchAutoNext.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (!updatingUi) store.setAutoNext(isChecked);
            }
        });
        switchSound.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (!updatingUi) {
                    store.setSound(isChecked);
                    if (isChecked) requestNotificationPermissionIfNeeded();
                }
            }
        });

        btnLocalServer.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String url = editLocalServer.getText().toString().trim();
                if (TextUtils.isEmpty(url)) {
                    Toast.makeText(MainActivity.this, "Enter your Mac IP:8787 first.", Toast.LENGTH_LONG).show();
                    return;
                }
                store.cloud.connectLocalServer(url);
                store.syncStatus = "Connecting to local Mac…";
                renderSettings();
                store.syncNow();
                Toast.makeText(MainActivity.this, "Local Mac server connected!", Toast.LENGTH_SHORT).show();
            }
        });
        btnGDriveOAuth.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startGoogleDriveOAuth();
            }
        });
        btnPickFolder.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (Build.VERSION.SDK_INT < 21) {
                    Toast.makeText(MainActivity.this,
                            "Folder picker needs Android 5.0+. Please use Google Drive OAuth above.",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                try {
                    startActivityForResult(intent, REQ_OPEN_TREE);
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Folder picker unavailable on this device.", Toast.LENGTH_LONG).show();
                }
            }
        });
        btnSyncNow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { store.syncNow(); }
        });
        btnDisconnect.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { store.disconnectCloud(); }
        });

        btnThemeSystem.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeTheme("System"); }
        });
        btnThemeLight.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeTheme("Light"); }
        });
        btnThemeDark.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { changeTheme("Dark"); }
        });

        btnResetHistory.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("Reset all history?")
                        .setMessage("All sessions will be removed from synced devices. This cannot be undone.")
                        .setPositiveButton("Reset history", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface dialog, int which) {
                                store.resetHistory();
                                selectingHistory = false;
                                selectedHistoryIds.clear();
                                renderHistory();
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
    }

    private void switchTab(int index) {
        currentTab = index;
        tabTimer.setVisibility(index == 0 ? View.VISIBLE : View.GONE);
        tabHistory.setVisibility(index == 1 ? View.VISIBLE : View.GONE);
        tabSettings.setVisibility(index == 2 ? View.VISIBLE : View.GONE);

        int coral = ContextCompat.getColor(this, R.color.coral);
        int muted = ContextCompat.getColor(this, R.color.text_secondary);
        navTimer.setTextColor(index == 0 ? coral : muted);
        navHistory.setTextColor(index == 1 ? coral : muted);
        navSettings.setTextColor(index == 2 ? coral : muted);

        if (index == 1) renderHistory();
    }

    private void changeTheme(String theme) {
        store.setTheme(theme);
        applyThemeMode(theme, true);
    }

    private void applyThemeMode(String theme, boolean recreateNow) {
        int mode;
        if ("Dark".equals(theme)) {
            mode = AppCompatDelegate.MODE_NIGHT_YES;
        } else if ("Light".equals(theme)) {
            mode = AppCompatDelegate.MODE_NIGHT_NO;
        } else {
            mode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
        AppCompatDelegate.setDefaultNightMode(mode);
        if (recreateNow) recreate();
    }

    private void startGoogleDriveOAuth() {
        String clientId = editClientId.getText().toString().trim();
        if (TextUtils.isEmpty(clientId)) {
            Toast.makeText(this, "Enter your Google OAuth Client ID first.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            String url = store.cloud.buildOAuthUrl(clientId);
            Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(browserIntent);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open browser: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void handleOAuthIntent(Intent intent) {
        if (intent == null || intent.getData() == null) return;
        Uri data = intent.getData();
        if ("com.sepidoro.app".equals(data.getScheme()) && "oauth2redirect".equals(data.getHost())) {
            String code = data.getQueryParameter("code");
            String error = data.getQueryParameter("error");
            if (code != null && !code.isEmpty()) {
                store.syncStatus = "Completing Google sign-in…";
                renderSettings();
                store.cloud.handleOAuthCode(code, new CloudSyncManager.Callback<Void>() {
                    @Override public void onSuccess(Void result) {
                        Toast.makeText(MainActivity.this, "Google Drive connected!", Toast.LENGTH_SHORT).show();
                        store.syncNow();
                        renderAll();
                    }
                    @Override public void onError(String message) {
                        Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                        store.syncStatus = message;
                        renderSettings();
                    }
                });
            } else if (error != null) {
                Toast.makeText(this, "OAuth cancelled: " + error, Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN_TREE && resultCode == Activity.RESULT_OK && data != null) {
            Uri treeUri = data.getData();
            if (treeUri != null) {
                try {
                    int takeFlags = data.getFlags()
                            & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    getContentResolver().takePersistableUriPermission(treeUri, takeFlags);
                } catch (Exception ignored) {}
                store.onSafFolderConnected(treeUri);
                Toast.makeText(this, "Folder connected for sync.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_POST_NOTIF);
            }
        }
    }

    @Override
    public void onStateChanged() {
        renderAll();
    }

    @Override
    public void onMessage(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void renderAll() {
        renderTimer();
        if (currentTab == 1) renderHistory();
        renderSettings();
    }

    private void renderTimer() {
        int coral = ContextCompat.getColor(this, R.color.coral);
        int mint = ContextCompat.getColor(this, R.color.mint);
        int muted = ContextCompat.getColor(this, R.color.text_secondary);

        boolean connected = store.isSyncConnected();
        badgeCloudStatus.setText(connected ? "Synced" : "Offline");
        badgeCloudStatus.setTextColor(connected ? mint : muted);

        btnPhaseFocus.setTextColor(store.phase == Models.Phase.FOCUS ? coral : muted);
        btnPhaseShort.setTextColor(store.phase == Models.Phase.SHORT ? mint : muted);
        btnPhaseLong.setTextColor(store.phase == Models.Phase.LONG ? mint : muted);

        txtPhaseLabel.setText(store.phase.rawValue.toUpperCase(Locale.US));
        txtTimerDisplay.setText(store.getTimeText());
        txtTimerState.setText(store.running ? R.string.status_running : R.string.status_ready);
        timerRing.setProgress(store.getProgress(), store.phase == Models.Phase.FOCUS);

        int completed = store.getCompletedFocusCount();
        txtCompletedCount.setText(completed + " focus sessions completed");

        if (store.running) {
            btnToggle.setText(R.string.btn_pause);
        } else {
            btnToggle.setText(store.phase == Models.Phase.FOCUS ? R.string.btn_start_focus : R.string.btn_start_break);
        }
    }

    private void renderHistory() {
        int secondaryColor = ContextCompat.getColor(this, R.color.text_secondary);
        weeklyChart.setLabelColor(secondaryColor);

        // Build 7-day buckets
        int[] counts = new int[7];
        String[] labels = new String[7];
        SimpleDateFormat dayLetter = new SimpleDateFormat("EEEEE", Locale.US);
        Calendar cal = Calendar.getInstance();
        long[] dayStarts = new long[7];
        for (int i = 6; i >= 0; i--) {
            Calendar d = (Calendar) cal.clone();
            d.add(Calendar.DAY_OF_YEAR, -i);
            d.set(Calendar.HOUR_OF_DAY, 0);
            d.set(Calendar.MINUTE, 0);
            d.set(Calendar.SECOND, 0);
            d.set(Calendar.MILLISECOND, 0);
            int idx = 6 - i;
            dayStarts[idx] = d.getTimeInMillis();
            labels[idx] = dayLetter.format(d.getTime());
        }

        for (Models.Entry e : store.entries) {
            if (e.phase != Models.Phase.FOCUS || e.skipped) continue;
            for (int i = 0; i < 7; i++) {
                long start = dayStarts[i];
                long end = start + 86400000L;
                if (e.dateMs >= start && e.dateMs < end) {
                    counts[i]++;
                    break;
                }
            }
        }
        weeklyChart.setData(counts, labels);

        btnHistorySelect.setVisibility(store.entries.isEmpty() ? View.GONE : View.VISIBLE);
        btnHistorySelect.setText(selectingHistory ? "Done" : "Select");
        btnDeleteSelected.setVisibility(selectingHistory ? View.VISIBLE : View.GONE);
        btnDeleteSelected.setText("Delete selected (" + selectedHistoryIds.size() + ")");
        btnDeleteSelected.setEnabled(!selectedHistoryIds.isEmpty());

        historyListContainer.removeAllViews();
        if (store.entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Completed sessions will appear here.");
            empty.setTextColor(secondaryColor);
            empty.setTextSize(14f);
            int pad = dp(18);
            empty.setPadding(pad, pad, pad, pad);
            empty.setBackgroundResource(R.drawable.bg_card);
            historyListContainer.addView(empty);
            return;
        }

        // Group entries by day
        SimpleDateFormat dayKeyFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        SimpleDateFormat dayTitleFmt = new SimpleDateFormat("MMM d, yyyy", Locale.US);
        SimpleDateFormat timeFmt = new SimpleDateFormat("h:mm a", Locale.US);
        String todayKey = dayKeyFmt.format(new Date());

        Map<String, List<Models.Entry>> grouped = new LinkedHashMap<>();
        List<Models.Entry> sorted = new ArrayList<>(store.entries);
        Models.sortEntries(sorted);
        for (Models.Entry e : sorted) {
            String key = dayKeyFmt.format(new Date(e.dateMs));
            if (!grouped.containsKey(key)) grouped.put(key, new ArrayList<Models.Entry>());
            grouped.get(key).add(e);
        }

        int primaryColor = ContextCompat.getColor(this, R.color.text_primary);
        int coral = ContextCompat.getColor(this, R.color.coral);
        int mint = ContextCompat.getColor(this, R.color.mint);

        for (Map.Entry<String, List<Models.Entry>> group : grouped.entrySet()) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.bg_card);
            int pad = dp(16);
            card.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardLp.bottomMargin = dp(12);
            card.setLayoutParams(cardLp);

            TextView header = new TextView(this);
            String title = group.getKey().equals(todayKey)
                    ? "Today"
                    : dayTitleFmt.format(new Date(group.getValue().get(0).dateMs));
            header.setText(title);
            header.setTextColor(primaryColor);
            header.setTextSize(16f);
            header.setTypeface(null, android.graphics.Typeface.BOLD);
            header.setPadding(0, 0, 0, dp(8));
            card.addView(header);

            for (final Models.Entry e : group.getValue()) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(6), 0, dp(6));

                if (selectingHistory) {
                    final CheckBox cb = new CheckBox(this);
                    cb.setChecked(selectedHistoryIds.contains(e.id));
                    cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                        @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                            if (isChecked) selectedHistoryIds.add(e.id);
                            else selectedHistoryIds.remove(e.id);
                            btnDeleteSelected.setText("Delete selected (" + selectedHistoryIds.size() + ")");
                            btnDeleteSelected.setEnabled(!selectedHistoryIds.isEmpty());
                        }
                    });
                    row.addView(cb);
                }

                View dot = new View(this);
                LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(9), dp(9));
                dotLp.rightMargin = dp(10);
                dot.setLayoutParams(dotLp);
                dot.setBackgroundColor(e.phase == Models.Phase.FOCUS ? coral : mint);
                row.addView(dot);

                TextView label = new TextView(this);
                label.setText(e.phase.rawValue + (e.skipped ? " · skipped" : ""));
                label.setTextColor(primaryColor);
                label.setTextSize(14f);
                LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                label.setLayoutParams(lblLp);
                row.addView(label);

                TextView time = new TextView(this);
                time.setText(timeFmt.format(new Date(e.dateMs)));
                time.setTextColor(secondaryColor);
                time.setTextSize(13f);
                time.setPadding(0, 0, dp(8), 0);
                row.addView(time);

                if (!selectingHistory) {
                    TextView del = new TextView(this);
                    del.setText("✕");
                    del.setTextColor(secondaryColor);
                    del.setTextSize(15f);
                    del.setPadding(dp(8), dp(2), dp(4), dp(2));
                    del.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Set<String> one = new HashSet<>();
                            one.add(e.id);
                            confirmDeleteEntries(one);
                        }
                    });
                    row.addView(del);
                }

                card.addView(row);
            }

            historyListContainer.addView(card);
        }
    }

    private void confirmDeleteEntries(final Set<String> ids) {
        new AlertDialog.Builder(this)
                .setTitle("Delete history?")
                .setMessage("Selected sessions will be removed from synced devices.")
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        store.deleteHistory(ids);
                        selectedHistoryIds.removeAll(ids);
                        if (store.entries.isEmpty()) selectingHistory = false;
                        renderHistory();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void renderSettings() {
        updatingUi = true;
        txtFocusVal.setText(store.focusMinutes + " min");
        txtShortVal.setText(store.shortMinutes + " min");
        txtLongVal.setText(store.longMinutes + " min");
        txtSessionsVal.setText(String.valueOf(store.sessions));
        switchAutoNext.setChecked(store.autoNext);
        switchSound.setChecked(store.sound);
        txtSyncStatus.setText(store.syncStatus);
        layoutSyncActions.setVisibility(store.isSyncConnected() ? View.VISIBLE : View.GONE);

        int coral = ContextCompat.getColor(this, R.color.coral);
        int muted = ContextCompat.getColor(this, R.color.text_secondary);
        btnThemeSystem.setTextColor("System".equals(store.theme) ? coral : muted);
        btnThemeLight.setTextColor("Light".equals(store.theme) ? coral : muted);
        btnThemeDark.setTextColor("Dark".equals(store.theme) ? coral : muted);
        updatingUi = false;
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }
}
