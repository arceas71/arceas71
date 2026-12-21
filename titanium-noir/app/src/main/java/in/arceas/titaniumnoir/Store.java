package in.arceas.titaniumnoir;

import android.content.ComponentName;
import android.content.SharedPreferences;
import java.util.function.Predicate;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Where everything sits on the home screen: three pages of 5 by 6 cells and a bottom row of five. */
final class Store {
    static final int COLS = 5, ROWS = 6, PAGES = 3, DOCK = -1, ANY = Integer.MIN_VALUE;

    private final SharedPreferences prefs;
    /** Whether an app key still leads to an app. Items that do not count as empty space. */
    private final Predicate<String> installed;
    JSONArray items = new JSONArray();

    Store(SharedPreferences prefs, Predicate<String> installed) {
        this.prefs = prefs;
        this.installed = installed;
    }

    boolean load() {
        String saved = prefs.getString("layout", null);
        if (saved == null) return false;
        try {
            items = new JSONArray(saved);
            return true;
        } catch (JSONException broken) {
            return false;
        }
    }

    void save() { prefs.edit().putString("layout", items.toString()).apply(); }

    static JSONObject item(String type, int page, int x, int y, int w, int h) {
        JSONObject o = new JSONObject();
        set(o, "t", type);
        set(o, "p", page);
        set(o, "x", x);
        set(o, "y", y);
        set(o, "w", w);
        set(o, "h", h);
        return o;
    }

    static void set(JSONObject o, String key, Object value) {
        try { o.put(key, value); } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    static boolean is(JSONObject o, String type) { return o != null && o.optString("t").equals(type); }

    JSONObject at(int page, int x, int y, JSONObject except) {
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == except || o.optInt("p") != page) continue;
            if (is(o, "app") && !installed.test(o.optString("key"))) continue;
            if (x >= o.optInt("x") && x < o.optInt("x") + o.optInt("w")
                    && y >= o.optInt("y") && y < o.optInt("y") + o.optInt("h")) return o;
        }
        return null;
    }

    boolean free(int page, int x, int y, int w, int h, JSONObject except) {
        if (x < 0 || y < 0 || x + w > COLS || y + h > (page == DOCK ? 1 : ROWS)) return false;
        for (int i = x; i < x + w; i++)
            for (int j = y; j < y + h; j++)
                if (at(page, i, j, except) != null) return false;
        return true;
    }

    /** The first space of this size, as {page, x, y}, looking at page `from` first. */
    int[] room(int from, int w, int h) {
        for (int n = 0; n < PAGES; n++) {
            int page = (from + n) % PAGES;
            for (int y = 0; y < ROWS; y++)
                for (int x = 0; x < COLS; x++)
                    if (free(page, x, y, w, h, null)) return new int[]{page, x, y};
        }
        return null;
    }

    void add(JSONObject o) {
        items.put(o);
        save();
    }

    void remove(JSONObject o) {
        for (int i = items.length() - 1; i >= 0; i--)
            if (items.optJSONObject(i) == o) items.remove(i);
        save();
    }

    /** Takes an uninstalled app off the home screen and out of folders. */
    void forget(String pkg) {
        for (int i = items.length() - 1; i >= 0; i--) {
            JSONObject o = items.optJSONObject(i);
            if (is(o, "widget")) {
                if (pkg.equals(o.optString("pkg"))) items.remove(i);
            } else if (is(o, "app")) {
                if (belongs(o.optString("key"), pkg)) items.remove(i);
            } else if (is(o, "folder")) {
                JSONArray keys = o.optJSONArray("keys");
                for (int k = keys.length() - 1; k >= 0; k--)
                    if (belongs(keys.optString(k), pkg)) keys.remove(k);
                if (keys.length() == 0) items.remove(i);
                else if (keys.length() == 1) unfold(o);
            }
        }
        save();
    }

    /** Takes an app out of a folder. A folder left with one app turns back into that app. */
    void leave(JSONObject folder, String key) {
        JSONArray keys = folder.optJSONArray("keys");
        for (int k = keys.length() - 1; k >= 0; k--)
            if (keys.optString(k).equals(key)) keys.remove(k);
        if (keys.length() == 0) remove(folder);
        else if (keys.length() == 1) unfold(folder);
        save();
    }

    private static void unfold(JSONObject folder) {
        set(folder, "t", "app");
        set(folder, "key", folder.optJSONArray("keys").optString(0));
        folder.remove("keys");
        folder.remove("name");
    }

    /** Keys of every app that is on the home screen, in folders too. */
    java.util.Set<String> keys() { return keys(ANY); }

    /** Keys of the apps on one page, or in the bottom row, in folders too. */
    java.util.Set<String> keys(int page) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null || (page != ANY && o.optInt("p") != page)) continue;
            if (is(o, "app")) out.add(o.optString("key"));
            if (is(o, "folder")) {
                JSONArray keys = o.optJSONArray("keys");
                for (int k = 0; k < keys.length(); k++) out.add(keys.optString(k));
            }
        }
        return out;
    }

    /** The page a widget is on. */
    int pageOf(int widgetId) {
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (is(o, "widget") && o.optInt("id") == widgetId) return o.optInt("p");
        }
        return 0;
    }

    private static boolean belongs(String key, String pkg) {
        ComponentName name = ComponentName.unflattenFromString(key);
        return name != null && name.getPackageName().equals(pkg);
    }
}
