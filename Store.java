package cat.mewrm.cloud;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The plugin's own settings and the use-time numbers. Everything lives in the plugin's own SharedPreferences file,
 * nothing else is touched. The AI key is kept under a name with the word "secret" in it, so SafeNet never copies it
 * into its backups.
 */
final class Store implements Usage.Sink {
    static final String PREFS = "mewrm_cloud";

    static final int STYLE_AUTO = 0, STYLE_M3 = 1, STYLE_GLASS = 2, STYLE_FLUENT = 3;
    static final int THEME_AUTO = 0, THEME_DARK = 1, THEME_LIGHT = 2, THEME_AMOLED = 3;
    static final int MODE_DAY = 0, MODE_SESSION = 1;
    static final int POS_CENTER = 0, POS_RIGHT = 1, POS_LEFT = 2;
    static final int AI_ANTHROPIC = 0, AI_COMPAT = 1;

    static final String DEFAULT_MODEL_ANTHROPIC = "claude-haiku-5-5";
    static final String DEFAULT_MODEL_COMPAT = "gpt-4o-mini";
    static final String DEFAULT_BASE_COMPAT = "https://api.openai.com/v1";

    private static final String K_STYLE = "style", K_THEME = "theme", K_ACCENT = "accent", K_ROUND = "round", K_TEXT = "text_size";
    private static final String K_LIMIT_ON = "limit_on", K_LIMIT_MODE = "limit_mode", K_LIMIT_MIN = "limit_min", K_SNOOZE = "snooze_min";
    private static final String K_HANDLE = "handle_on", K_POS = "handle_pos";
    private static final String K_PROVIDER = "ai_provider", K_MODEL = "ai_model", K_BASE = "ai_base", K_SECRET = "secret_ai_key";
    private static final String K_SEND_STATS = "ai_send_stats";
    private static final String DAY_PREFIX = "u.";

    private final SharedPreferences sp;

    Store(Context c) {
        sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private int num(String key, int def) {
        try {
            return sp.getInt(key, def);
        } catch (Throwable t) {
            return def;
        }
    }

    private void put(String key, int v) {
        sp.edit().putInt(key, v).apply();
    }

    private String str(String key, String def) {
        try {
            String s = sp.getString(key, null);
            return s == null ? def : s;
        } catch (Throwable t) {
            return def;
        }
    }

    // ---- look --------------------------------------------------------------
    int style() { return num(K_STYLE, STYLE_AUTO); }
    int theme() { return num(K_THEME, THEME_AUTO); }
    int accent() { return num(K_ACCENT, 0); }
    int round() { return num(K_ROUND, 1); }
    int textSize() { return num(K_TEXT, 1); }
    void setStyle(int v) { put(K_STYLE, v); }
    void setTheme(int v) { put(K_THEME, v); }
    void setAccent(int v) { put(K_ACCENT, v); }
    void setRound(int v) { put(K_ROUND, v); }
    void setTextSize(int v) { put(K_TEXT, v); }

    // ---- self-control (off until the person turns it on) ---------------------
    boolean limitOn() { return num(K_LIMIT_ON, 0) == 1; }
    int limitMode() { return num(K_LIMIT_MODE, MODE_DAY); }
    int limitMinutes() { return Math.max(5, Math.min(600, num(K_LIMIT_MIN, 60))); }
    int snoozeMinutes() { return Math.max(1, Math.min(60, num(K_SNOOZE, 10))); }
    void setLimitOn(boolean v) { put(K_LIMIT_ON, v ? 1 : 0); }
    void setLimitMode(int v) { put(K_LIMIT_MODE, v); }
    void setLimitMinutes(int v) { put(K_LIMIT_MIN, v); }
    void setSnoozeMinutes(int v) { put(K_SNOOZE, v); }

    // ---- the cloud at the end of the settings --------------------------------
    boolean handleOn() { return num(K_HANDLE, 1) == 1; }
    int handlePos() { return num(K_POS, POS_CENTER); }
    void setHandleOn(boolean v) { put(K_HANDLE, v ? 1 : 0); }
    void setHandlePos(int v) { put(K_POS, v); }

    // ---- assistant -----------------------------------------------------------
    int provider() { return num(K_PROVIDER, AI_ANTHROPIC); }
    void setProvider(int v) { put(K_PROVIDER, v); }

    String model() {
        String m = str(K_MODEL, "").trim();
        if (m.length() > 0) return m;
        return provider() == AI_COMPAT ? DEFAULT_MODEL_COMPAT : DEFAULT_MODEL_ANTHROPIC;
    }

    boolean hasCustomModel() { return str(K_MODEL, "").trim().length() > 0; }
    void setModel(String m) { sp.edit().putString(K_MODEL, m == null ? "" : m.trim()).apply(); }

    String baseUrl() {
        String b = str(K_BASE, "").trim();
        if (b.length() > 0) return b;
        return provider() == AI_COMPAT ? DEFAULT_BASE_COMPAT : "https://api.anthropic.com";
    }

    boolean hasCustomBase() { return str(K_BASE, "").trim().length() > 0; }
    void setBaseUrl(String b) { sp.edit().putString(K_BASE, b == null ? "" : b.trim()).apply(); }

    String key() { return str(K_SECRET, "").trim(); }
    boolean hasKey() { return key().length() > 0; }
    void setKey(String k) { sp.edit().putString(K_SECRET, k == null ? "" : k.trim()).apply(); }

    /** The key with its middle hidden, for the screen: "sk-a…f3Qz". */
    String keyMasked() {
        String k = key();
        if (k.length() == 0) return "";
        if (k.length() <= 10) return "…" + k.substring(k.length() - 2);
        return k.substring(0, 4) + "…" + k.substring(k.length() - 4);
    }

    boolean sendStats() { return num(K_SEND_STATS, 0) == 1; }
    void setSendStats(boolean v) { put(K_SEND_STATS, v ? 1 : 0); }

    /** Look and limit settings only. Use-time numbers and the AI key stay. */
    void resetSettings() {
        sp.edit().remove(K_STYLE).remove(K_THEME).remove(K_ACCENT).remove(K_ROUND).remove(K_TEXT)
                .remove(K_LIMIT_ON).remove(K_LIMIT_MODE).remove(K_LIMIT_MIN).remove(K_SNOOZE)
                .remove(K_HANDLE).remove(K_POS).remove(K_SEND_STATS).apply();
    }

    /** Throws away the use-time numbers (the person asked for it). */
    void clearUsage() {
        SharedPreferences.Editor ed = sp.edit();
        try {
            for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                if (e.getKey().startsWith(DAY_PREFIX)) ed.remove(e.getKey());
            }
        } catch (Throwable t) {
            // nothing to remove
        }
        ed.apply();
    }

    // ---- Usage.Sink: one string per day --------------------------------------

    @Override
    public String get(String dayKey) {
        return str(DAY_PREFIX + dayKey, null);
    }

    @Override
    public void put(String dayKey, String value) {
        sp.edit().putString(DAY_PREFIX + dayKey, value).apply();
    }

    @Override
    public void prune(String keepFromKey) {
        try {
            SharedPreferences.Editor ed = sp.edit();
            boolean any = false;
            List<String> names = new ArrayList<String>(sp.getAll().keySet());
            for (int i = 0; i < names.size(); i++) {
                String n = names.get(i);
                if (n.startsWith(DAY_PREFIX) && n.substring(DAY_PREFIX.length()).compareTo(keepFromKey) < 0) {
                    ed.remove(n);
                    any = true;
                }
            }
            if (any) ed.apply();
        } catch (Throwable t) {
            // old days simply stay
        }
    }
}
