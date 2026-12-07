package com.cyberportal.lite;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class Store {
    private static final String PREF = "cyberportal_lite";
    private static final String KEY = "configs";

    private Store() {
    }

    public static List<ConfigItem> load(Context ctx) {
        List<ConfigItem> out = new ArrayList<>();
        SharedPreferences sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String s = sp.getString(KEY, "");
        if (s == null || s.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                out.add(ConfigItem.fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void save(Context ctx, List<ConfigItem> items) {
        JSONArray arr = new JSONArray();
        for (ConfigItem it : items) {
            try {
                arr.put(it.toJson());
            } catch (Exception ignored) {
            }
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit().putString(KEY, arr.toString()).apply();
    }
}
