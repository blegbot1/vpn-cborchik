package com.cyberportal.lite;

import org.json.JSONException;
import org.json.JSONObject;

public final class ConfigItem {
    public static final String TYPE_XRAY = "xray";
    public static final String TYPE_WARP = "warp";

    public final String type;
    public final String name;
    public final String raw;

    public ConfigItem(String type, String name, String raw) {
        this.type = type;
        this.name = name;
        this.raw = raw;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("type", type);
        o.put("name", name);
        o.put("raw", raw);
        return o;
    }

    public static ConfigItem fromJson(JSONObject o) {
        return new ConfigItem(o.optString("type", TYPE_XRAY),
                o.optString("name", "config"),
                o.optString("raw", ""));
    }

    @Override
    public String toString() {
        return (TYPE_WARP.equals(type) ? "[WARP] " : "[VLESS/VMESS/SS] ") + name;
    }
}
