package com.mes.canteen;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Firebase access through plain REST APIs (HttpURLConnection + org.json,
 * both built into Android). No Firebase SDK, no external libraries, so
 * the manual javac/d8 build and the plain Java/XML rule still hold.
 *
 * Auth:      identitytoolkit.googleapis.com (Email/Password)
 * Firestore: firestore.googleapis.com REST documents API
 * Project:   canteen-food-ordering-f071c (see app/google-services.json)
 *
 * All methods here do network I/O and must be called off the UI thread.
 */
public class Firebase {

    // Web API key from google-services.json. This identifies the Firebase
    // project/app; it is not a password. Real protection comes from
    // Firebase Auth + Firestore security rules.
    static final String API_KEY = "AIzaSyBR3qlngGLAbfQRknEKrtX_UPh_Pc__TzA";
    static final String PROJECT = "canteen-food-ordering-f071c";

    private static final String AUTH = "https://identitytoolkit.googleapis.com/v1/";
    private static final String TOKEN = "https://securetoken.googleapis.com/v1/token?key=" + API_KEY;
    private static final String FS = "https://firestore.googleapis.com/v1/projects/"
            + PROJECT + "/databases/(default)/documents";
    private static final String PREFS = "canteen_session";

    /** Current student session (null for the local demo admin). */
    public static volatile String idToken = null;
    public static volatile String refreshToken = null;
    public static volatile String uid = null;
    public static volatile String savedRole = null;
    public static volatile String savedName = null;
    public static volatile String savedEmail = null;
    private static Context appCtx = null;

    public static void init(Context c) {
        if (c == null) return;
        appCtx = c.getApplicationContext();
        SharedPreferences sp = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        idToken = sp.getString("idToken", null);
        refreshToken = sp.getString("refreshToken", null);
        uid = sp.getString("uid", null);
        savedRole = sp.getString("role", null);
        savedName = sp.getString("name", null);
        savedEmail = sp.getString("email", null);
    }

    public static void saveSession(Context c, String role, String name, String email) {
        if (c != null) appCtx = c.getApplicationContext();
        savedRole = role;
        savedName = name;
        savedEmail = email;
        persistSession();
    }

    private static void persistSession() {
        if (appCtx == null) return;
        appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("idToken", idToken)
                .putString("refreshToken", refreshToken)
                .putString("uid", uid)
                .putString("role", savedRole)
                .putString("name", savedName)
                .putString("email", savedEmail)
                .apply();
    }

    public static class FbException extends Exception {
        public final int code;
        public FbException(int code, String msg) { super(msg); this.code = code; }
    }

    // ---------------- low level HTTP ----------------

    private static JSONObject http(String method, String url, JSONObject body,
                                   boolean auth) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Content-Type", "application/json");
        if (auth && idToken != null) c.setRequestProperty("Authorization", "Bearer " + idToken);
        if (body != null) {
            c.setDoOutput(true);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
        }
        int code = c.getResponseCode();
        InputStream in = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (in != null) {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
            }
        }
        String text = sb.toString();
        JSONObject json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
        if (code < 200 || code >= 300) {
            String msg = text;
            JSONObject err = json.optJSONObject("error");
            if (err != null) msg = err.optString("message", err.optString("status", text));
            throw new FbException(code, friendly(msg));
        }
        return json;
    }

    /** Turn Firebase error codes into readable messages. */
    static String friendly(String msg) {
        if (msg == null) return "Something went wrong. Check internet and try again.";
        if (msg.contains("EMAIL_EXISTS")) return "This email is already registered. Please login.";
        if (msg.contains("EMAIL_NOT_FOUND") || msg.contains("INVALID_PASSWORD")
                || msg.contains("INVALID_LOGIN_CREDENTIALS"))
            return "Invalid email or password";
        if (msg.contains("WEAK_PASSWORD")) return "Password should be at least 6 characters";
        if (msg.contains("INVALID_EMAIL")) return "Enter a valid email address";
        if (msg.contains("TOO_MANY_ATTEMPTS_TRY_LATER"))
            return "Too many emails sent. Please wait a while and try again.";
        if (msg.contains("TOO_MANY_ATTEMPTS")) return "Too many attempts. Try again later.";
        if (msg.contains("INVALID_ID_TOKEN") || msg.contains("TOKEN_EXPIRED")
                || msg.contains("USER_NOT_FOUND"))
            return "Session expired. Please login again.";
        if (msg.contains("FAILED_PRECONDITION")) return "Data changed just now. Please try again.";
        if (msg.contains("PERMISSION_DENIED")) return "Permission denied by Firebase rules.";
        if (msg.contains("USER_DISABLED")) return "This account is disabled.";
        return msg;
    }

    /** Firestore call; on 401 (expired token) refresh once and retry. */
    private static JSONObject fs(String method, String path, JSONObject body) throws Exception {
        try {
            return http(method, FS + path, body, true);
        } catch (FbException e) {
            if (e.code == 401 && refreshToken != null) {
                refreshIdToken();
                return http(method, FS + path, body, true);
            }
            throw e;
        }
    }

    private static void refreshIdToken() throws Exception {
        JSONObject b = new JSONObject();
        b.put("grant_type", "refresh_token");
        b.put("refresh_token", refreshToken);
        JSONObject r = http("POST", TOKEN, b, false);
        idToken = r.getString("id_token");
        refreshToken = r.optString("refresh_token", refreshToken);
        persistSession();
    }

    // ---------------- Auth ----------------

    /** Register a student. Returns uid; session tokens are stored. */
    public static String signUp(String email, String password) throws Exception {
        JSONObject b = new JSONObject();
        b.put("email", email);
        b.put("password", password);
        b.put("returnSecureToken", true);
        JSONObject r = http("POST", AUTH + "accounts:signUp?key=" + API_KEY, b, false);
        idToken = r.getString("idToken");
        refreshToken = r.optString("refreshToken", null);
        uid = r.getString("localId");
        return uid;
    }

    /** Login a student. Returns uid; session tokens are stored. */
    public static String signIn(String email, String password) throws Exception {
        JSONObject b = new JSONObject();
        b.put("email", email);
        b.put("password", password);
        b.put("returnSecureToken", true);
        JSONObject r = http("POST", AUTH + "accounts:signInWithPassword?key=" + API_KEY, b, false);
        idToken = r.getString("idToken");
        refreshToken = r.optString("refreshToken", null);
        uid = r.getString("localId");
        return uid;
    }

    /** Verify a password without disturbing the stored session. */
    public static String verifyPassword(String email, String password) throws Exception {
        JSONObject b = new JSONObject();
        b.put("email", email);
        b.put("password", password);
        b.put("returnSecureToken", true);
        JSONObject r = http("POST", AUTH + "accounts:signInWithPassword?key=" + API_KEY, b, false);
        return r.getString("idToken");
    }

    public static void updatePassword(String token, String newPassword) throws Exception {
        JSONObject b = new JSONObject();
        b.put("idToken", token);
        b.put("password", newPassword);
        b.put("returnSecureToken", true);
        JSONObject r = http("POST", AUTH + "accounts:update?key=" + API_KEY, b, false);
        idToken = r.optString("idToken", idToken);
        refreshToken = r.optString("refreshToken", refreshToken);
        persistSession();
    }

    public static void sendPasswordReset(String email) throws Exception {
        JSONObject b = new JSONObject();
        b.put("requestType", "PASSWORD_RESET");
        b.put("email", email);
        http("POST", AUTH + "accounts:sendOobCode?key=" + API_KEY, b, false);
    }

    public static void clearSession() {
        idToken = null;
        refreshToken = null;
        uid = null;
        savedRole = null;
        savedName = null;
        savedEmail = null;
        if (appCtx != null) {
            appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
        }
    }

    // ---------------- Firestore documents ----------------

    /** One Firestore document: id + fields + updateTime (for preconditions). */
    public static class Doc {
        public String id;
        public String updateTime;
        public JSONObject fields = new JSONObject();
    }

    public static List<Doc> list(String collection) throws Exception {
        List<Doc> out = new ArrayList<>();
        String pageToken = null;
        do {
            String path = "/" + collection + "?pageSize=300"
                    + (pageToken == null ? "" : "&pageToken=" + enc(pageToken));
            JSONObject r = fs("GET", path, null);
            JSONArray docs = r.optJSONArray("documents");
            if (docs != null) for (int i = 0; i < docs.length(); i++) out.add(parseDoc(docs.getJSONObject(i)));
            pageToken = r.optString("nextPageToken", null);
            if (pageToken != null && pageToken.isEmpty()) pageToken = null;
        } while (pageToken != null);
        return out;
    }

    /** Returns null when the document does not exist. */
    public static Doc get(String collection, String id) throws Exception {
        try {
            return parseDoc(fs("GET", "/" + collection + "/" + enc(id), null));
        } catch (FbException e) {
            if (e.code == 404) return null;
            throw e;
        }
    }

    /** Create with auto id; returns the new document id. */
    public static String create(String collection, JSONObject fields) throws Exception {
        JSONObject b = new JSONObject();
        b.put("fields", fields);
        JSONObject r = fs("POST", "/" + collection, b);
        return docId(r.getString("name"));
    }

    /** Create/replace a document with a chosen id. */
    public static void set(String collection, String id, JSONObject fields) throws Exception {
        JSONObject b = new JSONObject();
        b.put("fields", fields);
        fs("PATCH", "/" + collection + "/" + enc(id), b);
    }

    /**
     * Patch only the named fields. When updateTime is given it is sent as
     * a precondition: the write fails with FAILED_PRECONDITION if someone
     * else changed the document since we read it (stock safety).
     */
    public static void patch(String collection, String id, JSONObject fields,
                             String updateTime) throws Exception {
        StringBuilder path = new StringBuilder("/" + collection + "/" + enc(id) + "?");
        JSONArray names = fields.names();
        if (names != null) {
            for (int i = 0; i < names.length(); i++) {
                if (i > 0) path.append("&");
                path.append("updateMask.fieldPaths=").append(enc(names.getString(i)));
            }
        }
        if (updateTime != null) {
            path.append("&currentDocument.updateTime=").append(enc(updateTime));
        }
        JSONObject b = new JSONObject();
        b.put("fields", fields);
        fs("PATCH", path.toString(), b);
    }

    public static void delete(String collection, String id) throws Exception {
        fs("DELETE", "/" + collection + "/" + enc(id), null);
    }

    private static Doc parseDoc(JSONObject r) {
        Doc d = new Doc();
        d.id = docId(r.optString("name", ""));
        d.updateTime = r.optString("updateTime", null);
        JSONObject f = r.optJSONObject("fields");
        if (f != null) d.fields = f;
        return d;
    }

    private static String docId(String name) {
        int i = name.lastIndexOf('/');
        return i >= 0 ? name.substring(i + 1) : name;
    }

    static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8").replace("+", "%20");
    }

    // ---------------- Firestore value encoding ----------------

    public static JSONObject str(String v) throws Exception {
        return new JSONObject().put("stringValue", v == null ? "" : v);
    }
    public static JSONObject integer(long v) throws Exception {
        return new JSONObject().put("integerValue", String.valueOf(v));
    }
    public static JSONObject dbl(double v) throws Exception {
        return new JSONObject().put("doubleValue", v);
    }
    public static JSONObject bool(boolean v) throws Exception {
        return new JSONObject().put("booleanValue", v);
    }
    public static JSONObject strArray(List<String> values) throws Exception {
        JSONArray arr = new JSONArray();
        for (String v : values) arr.put(str(v));
        return new JSONObject().put("arrayValue", new JSONObject().put("values", arr));
    }

    public static String getStr(JSONObject f, String key, String fallback) {
        JSONObject v = f.optJSONObject(key);
        return v == null ? fallback : v.optString("stringValue", fallback);
    }
    public static long getLong(JSONObject f, String key, long fallback) {
        JSONObject v = f.optJSONObject(key);
        if (v == null) return fallback;
        if (v.has("integerValue")) {
            try { return Long.parseLong(v.optString("integerValue", "0")); }
            catch (NumberFormatException e) { return fallback; }
        }
        if (v.has("doubleValue")) return (long) v.optDouble("doubleValue", fallback);
        return fallback;
    }
    public static double getDouble(JSONObject f, String key, double fallback) {
        JSONObject v = f.optJSONObject(key);
        if (v == null) return fallback;
        if (v.has("doubleValue")) return v.optDouble("doubleValue", fallback);
        if (v.has("integerValue")) return getLong(f, key, (long) fallback);
        return fallback;
    }
    public static boolean getBool(JSONObject f, String key, boolean fallback) {
        JSONObject v = f.optJSONObject(key);
        return v == null ? fallback : v.optBoolean("booleanValue", fallback);
    }
    public static List<String> getStrArray(JSONObject f, String key) {
        List<String> out = new ArrayList<>();
        JSONObject v = f.optJSONObject(key);
        if (v == null) return out;
        JSONObject arr = v.optJSONObject("arrayValue");
        if (arr == null) return out;
        JSONArray values = arr.optJSONArray("values");
        if (values != null) for (int i = 0; i < values.length(); i++) {
            JSONObject item = values.optJSONObject(i);
            if (item != null) out.add(item.optString("stringValue", ""));
        }
        return out;
    }
}
