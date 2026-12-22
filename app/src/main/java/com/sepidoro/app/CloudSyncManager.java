package com.sepidoro.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Dual-mode Cloud Sync manager designed specifically for Android 5.0+ / Galaxy Tab 3:
 *
 * 1) Direct Google Drive REST API v3 (OAuth 2.0 + PKCE):
 *    Does NOT require Google Play Services! Works reliably on older Android 5.0 tablets.
 *    Syncs `sepidoro-<device>.json` inside the `Sepidoro` folder on Google Drive.
 *
 * 2) Android Storage Access Framework (SAF, introduced in API 21):
 *    Picks any `Sepidoro` folder via system picker (Google Drive provider, local storage, etc.).
 */
public class CloudSyncManager {
    public static final String MODE_NONE = "none";
    public static final String MODE_GDRIVE_REST = "gdrive_rest";
    public static final String MODE_SAF_FOLDER = "saf_folder";
    public static final String MODE_LOCAL_SERVER = "local_server";

    public static final String REDIRECT_URI = "com.sepidoro.app://oauth2redirect";
    private static final String DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String DRIVE_API_BASE = "https://www.googleapis.com/drive/v3";
    private static final String DRIVE_UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3";

    private static final String KEY_DEVICE_ID = "cloudDeviceID";
    private static final String KEY_MODE = "cloudSyncMode";
    private static final String KEY_SAF_URI = "cloudSafTreeUri";
    private static final String KEY_LOCAL_URL = "localServerUrl";
    private static final String KEY_CLIENT_ID = "gdriveClientId";
    private static final String KEY_ACCESS_TOKEN = "gdriveAccessToken";
    private static final String KEY_REFRESH_TOKEN = "gdriveRefreshToken";
    private static final String KEY_TOKEN_EXPIRY = "gdriveTokenExpiry";
    private static final String KEY_FOLDER_ID = "gdriveFolderId";
    private static final String KEY_PKCE_VERIFIER = "gdrivePkceVerifier";

    public interface Callback<T> {
        void onSuccess(T result);
        void onError(String message);
    }

    private final Context context;
    private final SharedPreferences prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final String deviceId;

    public CloudSyncManager(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences("sepidoro_prefs", Context.MODE_PRIVATE);
        String id = prefs.getString(KEY_DEVICE_ID, null);
        if (id == null) {
            id = UUID.randomUUID().toString().toUpperCase();
            prefs.edit().putString(KEY_DEVICE_ID, id).apply();
        }
        this.deviceId = id;
    }

    public String getMode() {
        return prefs.getString(KEY_MODE, MODE_NONE);
    }

    public boolean isConnected() {
        String mode = getMode();
        if (MODE_LOCAL_SERVER.equals(mode)) {
            return !getLocalServerUrl().isEmpty();
        }
        if (MODE_SAF_FOLDER.equals(mode)) {
            return prefs.getString(KEY_SAF_URI, null) != null;
        }
        if (MODE_GDRIVE_REST.equals(mode)) {
            return prefs.getString(KEY_ACCESS_TOKEN, null) != null
                    || prefs.getString(KEY_REFRESH_TOKEN, null) != null;
        }
        return false;
    }

    public String getLocalServerUrl() {
        return prefs.getString(KEY_LOCAL_URL, "");
    }

    public void connectLocalServer(String rawUrl) {
        String clean = rawUrl == null ? "" : rawUrl.trim();
        if (!clean.isEmpty() && !clean.startsWith("http")) {
            clean = "http" + "://" + clean;
        }
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        prefs.edit()
                .putString(KEY_MODE, MODE_LOCAL_SERVER)
                .putString(KEY_LOCAL_URL, clean)
                .apply();
    }

    public String getClientId() {
        return prefs.getString(KEY_CLIENT_ID, "");
    }

    public void setClientId(String clientId) {
        prefs.edit().putString(KEY_CLIENT_ID, clientId != null ? clientId.trim() : "").apply();
    }

    public String getSafFolderDisplay() {
        String uriStr = prefs.getString(KEY_SAF_URI, null);
        if (uriStr == null) return "";
        try {
            return Uri.parse(uriStr).getLastPathSegment();
        } catch (Exception e) {
            return uriStr;
        }
    }

    public void connectSafFolder(Uri treeUri) {
        prefs.edit()
                .putString(KEY_MODE, MODE_SAF_FOLDER)
                .putString(KEY_SAF_URI, treeUri.toString())
                .apply();
    }

    public void disconnect() {
        prefs.edit()
                .putString(KEY_MODE, MODE_NONE)
                .remove(KEY_SAF_URI)
                .remove(KEY_ACCESS_TOKEN)
                .remove(KEY_REFRESH_TOKEN)
                .remove(KEY_TOKEN_EXPIRY)
                .remove(KEY_FOLDER_ID)
                .remove(KEY_PKCE_VERIFIER)
                .apply();
    }

    /**
     * Builds the Google OAuth 2.0 + PKCE authorization URL to open in the device browser.
     */
    public String buildOAuthUrl(String clientId) throws Exception {
        String trimmed = clientId == null ? "" : clientId.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Enter your Google OAuth Client ID first.");
        }
        setClientId(trimmed);

        byte[] codeBytes = new byte[32];
        new SecureRandom().nextBytes(codeBytes);
        String verifier = Base64.encodeToString(codeBytes, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        prefs.edit().putString(KEY_PKCE_VERIFIER, verifier).apply();

        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(verifier.getBytes(StandardCharsets.US_ASCII));
        String challenge = Base64.encodeToString(digest, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);

        return AUTH_URL
                + "?client_id=" + enc(trimmed)
                + "&redirect_uri=" + enc(REDIRECT_URI)
                + "&response_type=code"
                + "&scope=" + enc(DRIVE_SCOPE)
                + "&access_type=offline"
                + "&prompt=consent"
                + "&code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256";
    }

    /**
     * Exchanges the authorization code received from `com.sepidoro.app://oauth2redirect?code=...`
     * for Google Drive access + refresh tokens.
     */
    public void handleOAuthCode(final String code, final Callback<Void> callback) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String clientId = getClientId();
                    String verifier = prefs.getString(KEY_PKCE_VERIFIER, "");
                    if (clientId.isEmpty() || verifier.isEmpty()) {
                        postError(callback, "Missing OAuth session. Please try connecting again.");
                        return;
                    }
                    String body = "client_id=" + enc(clientId)
                            + "&code=" + enc(code)
                            + "&code_verifier=" + enc(verifier)
                            + "&grant_type=authorization_code"
                            + "&redirect_uri=" + enc(REDIRECT_URI);
                    String resp = httpPostForm(TOKEN_URL, body, null);
                    JSONObject json = new JSONObject(resp);
                    String accessToken = json.getString("access_token");
                    String refreshToken = json.optString("refresh_token", prefs.getString(KEY_REFRESH_TOKEN, null));
                    long expiresIn = json.optLong("expires_in", 3600);
                    long expiryMs = System.currentTimeMillis() + (expiresIn - 60) * 1000L;

                    SharedPreferences.Editor ed = prefs.edit()
                            .putString(KEY_MODE, MODE_GDRIVE_REST)
                            .putString(KEY_ACCESS_TOKEN, accessToken)
                            .putLong(KEY_TOKEN_EXPIRY, expiryMs)
                            .remove(KEY_PKCE_VERIFIER);
                    if (refreshToken != null && !refreshToken.isEmpty()) {
                        ed.putString(KEY_REFRESH_TOKEN, refreshToken);
                    }
                    ed.apply();

                    postSuccess(callback, null);
                } catch (Exception e) {
                    postError(callback, "Google sign-in failed: " + safeMsg(e));
                }
            }
        });
    }

    public void sync(final Models.SyncSnapshot local, final Callback<Models.SyncSnapshot> callback) {
        final String mode = getMode();
        if (!isConnected()) {
            postError(callback, "Not connected to Google Drive");
            return;
        }
        final String filename = "sepidoro-" + deviceId + ".json";
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Models.SyncSnapshot result;
                    if (MODE_LOCAL_SERVER.equals(mode)) {
                        result = syncWithLocalServer(local, filename);
                    } else if (MODE_GDRIVE_REST.equals(mode)) {
                        result = syncWithDriveRest(local, filename);
                    } else if (MODE_SAF_FOLDER.equals(mode)) {
                        result = syncWithSafFolder(local, filename);
                    } else {
                        throw new IllegalStateException("Sync mode not configured.");
                    }
                    postSuccess(callback, result);
                } catch (Exception e) {
                    postError(callback, safeMsg(e));
                }
            }
        });
    }

    // -------------------------------------------------------------------------
    // Mode 1: Direct Google Drive REST API v3
    // -------------------------------------------------------------------------

    private String ensureAccessToken() throws Exception {
        String token = prefs.getString(KEY_ACCESS_TOKEN, null);
        long expiry = prefs.getLong(KEY_TOKEN_EXPIRY, 0L);
        if (token != null && System.currentTimeMillis() < expiry) {
            return token;
        }
        String refreshToken = prefs.getString(KEY_REFRESH_TOKEN, null);
        String clientId = getClientId();
        if (refreshToken == null || clientId.isEmpty()) {
            throw new Exception("Google Drive session expired. Please reconnect.");
        }
        String body = "client_id=" + enc(clientId)
                + "&refresh_token=" + enc(refreshToken)
                + "&grant_type=refresh_token";
        String resp = httpPostForm(TOKEN_URL, body, null);
        JSONObject json = new JSONObject(resp);
        String newToken = json.getString("access_token");
        long expiresIn = json.optLong("expires_in", 3600);
        prefs.edit()
                .putString(KEY_ACCESS_TOKEN, newToken)
                .putLong(KEY_TOKEN_EXPIRY, System.currentTimeMillis() + (expiresIn - 60) * 1000L)
                .apply();
        return newToken;
    }

    private String ensureDriveFolder(String token) throws Exception {
        String savedId = prefs.getString(KEY_FOLDER_ID, null);
        if (savedId != null && !savedId.isEmpty()) {
            return savedId;
        }
        // Search for existing Sepidoro folder
        String q = "name='Sepidoro' and mimeType='application/vnd.google-apps.folder' and trashed=false";
        String listUrl = DRIVE_API_BASE + "/files?q=" + enc(q) + "&fields=files(id,name)&pageSize=10";
        String resp = httpGet(listUrl, token);
        JSONObject json = new JSONObject(resp);
        JSONArray files = json.optJSONArray("files");
        if (files != null && files.length() > 0) {
            String folderId = files.getJSONObject(0).getString("id");
            prefs.edit().putString(KEY_FOLDER_ID, folderId).apply();
            return folderId;
        }
        // Create Sepidoro folder
        JSONObject meta = new JSONObject();
        meta.put("name", "Sepidoro");
        meta.put("mimeType", "application/vnd.google-apps.folder");
        String created = httpPostJson(DRIVE_API_BASE + "/files?fields=id", meta.toString(), token);
        String folderId = new JSONObject(created).getString("id");
        prefs.edit().putString(KEY_FOLDER_ID, folderId).apply();
        return folderId;
    }

    private Models.SyncSnapshot syncWithDriveRest(Models.SyncSnapshot local, String ownFilename) throws Exception {
        String token = ensureAccessToken();
        String folderId = ensureDriveFolder(token);

        String q = "'" + folderId + "' in parents and trashed=false";
        String listUrl = DRIVE_API_BASE + "/files?q=" + enc(q) + "&fields=files(id,name)&pageSize=50";
        String resp = httpGet(listUrl, token);
        JSONArray files = new JSONObject(resp).optJSONArray("files");

        List<Models.SyncSnapshot> remotes = new ArrayList<>();
        String ownFileId = null;
        String ownContent = null;

        if (files != null) {
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.getJSONObject(i);
                String name = f.getString("name");
                String id = f.getString("id");
                if (name.startsWith("sepidoro-") && name.endsWith(".json")) {
                    String data = httpGet(DRIVE_API_BASE + "/files/" + id + "?alt=media", token);
                    if (name.equals(ownFilename)) {
                        ownFileId = id;
                        ownContent = data;
                    }
                    if (data != null && !data.trim().isEmpty()) {
                        remotes.add(Models.SyncSnapshot.fromJson(data));
                    }
                }
            }
        }

        Models.SyncSnapshot merged = mergeSnapshots(local, remotes);
        String outJson = merged.toJson().toString();

        if (!outJson.equals(ownContent)) {
            if (ownFileId != null) {
                httpPatchRaw(DRIVE_UPLOAD_BASE + "/files/" + ownFileId + "?uploadType=media", outJson, token);
            } else {
                uploadNewFileMultipart(folderId, ownFilename, outJson, token);
            }
        }
        return merged;
    }

    private void uploadNewFileMultipart(String folderId, String filename, String jsonContent, String token) throws Exception {
        String boundary = "sepidoro_" + System.currentTimeMillis();
        JSONObject meta = new JSONObject();
        meta.put("name", filename);
        JSONArray parents = new JSONArray();
        parents.put(folderId);
        meta.put("parents", parents);

        StringBuilder body = new StringBuilder();
        body.append("--").append(boundary).append("\r\n");
        body.append("Content-Type: application/json; charset=UTF-8\r\n\r\n");
        body.append(meta.toString()).append("\r\n");
        body.append("--").append(boundary).append("\r\n");
        body.append("Content-Type: application/json; charset=UTF-8\r\n\r\n");
        body.append(jsonContent).append("\r\n");
        body.append("--").append(boundary).append("--\r\n");

        URL url = new URL(DRIVE_UPLOAD_BASE + "/files?uploadType=multipart&fields=id");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("Authorization", "Bearer " + token);
        conn.setRequestProperty("Content-Type", "multipart/related; boundary=" + boundary);

        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
        }
        checkResponse(conn);
    }

    // -------------------------------------------------------------------------
    // Mode 0: Local Mac Server (Wi-Fi HTTP — No Google needed, works on Android 4.4.2+)
    // -------------------------------------------------------------------------

    private Models.SyncSnapshot syncWithLocalServer(Models.SyncSnapshot local, String ownFilename) throws Exception {
        String base = getLocalServerUrl();
        if (base.isEmpty()) throw new Exception("Enter your Mac server address first.");

        String listJson = httpGet(base + "/api/sepidoro/files", null);
        JSONArray files = new JSONArray(listJson);
        List<Models.SyncSnapshot> remotes = new ArrayList<>();
        String ownContent = null;

        for (int i = 0; i < files.length(); i++) {
            String name = files.getString(i);
            if (name != null && name.startsWith("sepidoro-") && name.endsWith(".json")) {
                String data = httpGet(base + "/api/sepidoro/file/" + enc(name), null);
                if (name.equals(ownFilename)) ownContent = data;
                if (data != null && !data.trim().isEmpty()) {
                    remotes.add(Models.SyncSnapshot.fromJson(data));
                }
            }
        }

        Models.SyncSnapshot merged = mergeSnapshots(local, remotes);
        String outJson = merged.toJson().toString();
        if (!outJson.equals(ownContent)) {
            httpPostJson(base + "/api/sepidoro/file/" + enc(ownFilename), outJson, null);
        }
        return merged;
    }

    // -------------------------------------------------------------------------
    // Mode 2: Storage Access Framework (Android 5.0+ Document Tree)
    // -------------------------------------------------------------------------

    private Models.SyncSnapshot syncWithSafFolder(Models.SyncSnapshot local, String ownFilename) throws Exception {
        if (android.os.Build.VERSION.SDK_INT < 21) {
            throw new Exception("Folder sync requires Android 5.0+. Use Google Drive OAuth instead.");
        }
        String treeStr = prefs.getString(KEY_SAF_URI, null);
        if (treeStr == null) throw new Exception("No folder selected.");
        Uri treeUri = Uri.parse(treeStr);
        String treeDocId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId);

        List<Models.SyncSnapshot> remotes = new ArrayList<>();
        Uri ownUri = null;
        String ownContent = null;

        String[] proj = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
        };
        android.database.Cursor c = context.getContentResolver().query(childrenUri, proj, null, null, null);
        if (c != null) {
            try {
                while (c.moveToNext()) {
                    String docId = c.getString(0);
                    String name = c.getString(1);
                    if (name != null && name.startsWith("sepidoro-") && name.endsWith(".json")) {
                        Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                        String data = readTextFromUri(docUri);
                        if (name.equals(ownFilename)) {
                            ownUri = docUri;
                            ownContent = data;
                        }
                        if (data != null && !data.trim().isEmpty()) {
                            remotes.add(Models.SyncSnapshot.fromJson(data));
                        }
                    }
                }
            } finally {
                c.close();
            }
        }

        Models.SyncSnapshot merged = mergeSnapshots(local, remotes);
        String outJson = merged.toJson().toString();
        if (!outJson.equals(ownContent)) {
            if (ownUri == null) {
                Uri parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId);
                ownUri = DocumentsContract.createDocument(
                        context.getContentResolver(), parentUri, "application/json", ownFilename);
            }
            if (ownUri != null) {
                try (OutputStream os = context.getContentResolver().openOutputStream(ownUri, "wt")) {
                    if (os != null) {
                        os.write(outJson.getBytes(StandardCharsets.UTF_8));
                        os.flush();
                    }
                }
            }
        }
        return merged;
    }

    private String readTextFromUri(Uri uri) throws Exception {
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) return "";
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    // -------------------------------------------------------------------------
    // Merge logic matching Sepidoro CloudSync.swift 1:1
    // -------------------------------------------------------------------------

    private Models.SyncSnapshot mergeSnapshots(Models.SyncSnapshot local, List<Models.SyncSnapshot> remotes) {
        Map<String, Models.Entry> byId = new HashMap<>();
        for (Models.Entry e : local.entries) {
            if (!byId.containsKey(e.id)) byId.put(e.id, e);
        }
        Set<String> deleted = new HashSet<>(local.deletedIDs);
        Long resetAt = local.historyResetAtMs;
        Models.Preferences prefsOut = local.preferences;
        Models.TimerState timerOut = local.timer;

        for (Models.SyncSnapshot remote : remotes) {
            if (remote.deletedIDs != null) deleted.addAll(remote.deletedIDs);
            if (remote.historyResetAtMs != null) {
                if (resetAt == null || remote.historyResetAtMs > resetAt) {
                    resetAt = remote.historyResetAtMs;
                }
            }
            for (Models.Entry e : remote.entries) {
                if (!byId.containsKey(e.id)) byId.put(e.id, e);
            }
            if (remote.preferences != null && remote.preferences.updatedMs > prefsOut.updatedMs) {
                prefsOut = remote.preferences;
            }
            if (remote.timer != null) {
                if (timerOut == null || remote.timer.updatedMs > timerOut.updatedMs) {
                    timerOut = remote.timer;
                }
            }
        }

        List<Models.Entry> filtered = new ArrayList<>();
        long resetLimit = resetAt != null ? resetAt : Long.MIN_VALUE;
        for (Models.Entry e : byId.values()) {
            if (!deleted.contains(e.id) && e.dateMs > resetLimit) {
                filtered.add(e);
            }
        }
        Models.sortEntries(filtered);

        List<String> sortedDeleted = new ArrayList<>(deleted);
        Collections.sort(sortedDeleted);

        return new Models.SyncSnapshot(filtered, prefsOut, timerOut, sortedDeleted, resetAt);
    }

    // -------------------------------------------------------------------------
    // Minimal HTTP helpers (zero external libraries)
    // -------------------------------------------------------------------------

    private String httpGet(String urlStr, String bearerToken) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        if (bearerToken != null) {
            conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        return checkResponse(conn);
    }

    private String httpPostForm(String urlStr, String formBody, String bearerToken) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        if (bearerToken != null) {
            conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        try (OutputStream os = conn.getOutputStream()) {
            os.write(formBody.getBytes(StandardCharsets.UTF_8));
        }
        return checkResponse(conn);
    }

    private String httpPostJson(String urlStr, String jsonBody, String bearerToken) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        if (bearerToken != null) {
            conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        try (OutputStream os = conn.getOutputStream()) {
            os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
        }
        return checkResponse(conn);
    }

    private String httpPatchRaw(String urlStr, String jsonBody, String bearerToken) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("PATCH");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        if (bearerToken != null) {
            conn.setRequestProperty("Authorization", "Bearer " + bearerToken);
        }
        try (OutputStream os = conn.getOutputStream()) {
            os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
        }
        return checkResponse(conn);
    }

    private String checkResponse(HttpURLConnection conn) throws Exception {
        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
        String text = readStream(is);
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + ": " + text);
        }
        return text;
    }

    private String readStream(InputStream is) throws Exception {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString().trim();
    }

    private String enc(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private String safeMsg(Exception e) {
        String m = e.getMessage();
        return (m == null || m.isEmpty()) ? e.getClass().getSimpleName() : m;
    }

    private <T> void postSuccess(final Callback<T> cb, final T result) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onSuccess(result);
            }
        });
    }

    private <T> void postError(final Callback<T> cb, final String msg) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onError(msg);
            }
        });
    }
}
