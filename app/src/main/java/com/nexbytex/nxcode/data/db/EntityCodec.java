package com.nexbytex.nxcode.data.db;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON encoding for registry rows. Never throws: a corrupt stored value degrades to an empty
 * map instead of crashing the workspace list.
 */
final class EntityCodec {

    private EntityCodec() {
    }

    @NonNull
    static String writeMap(@NonNull Map<String, String> map) {
        try {
            JSONObject json = new JSONObject();
            for (Map.Entry<String, String> entry : map.entrySet()) {
                json.put(entry.getKey(),
                        entry.getValue() == null ? "" : entry.getValue());
            }
            return json.toString();
        } catch (JSONException e) {
            return "{}";
        }
    }

    @NonNull
    static Map<String, String> readMap(@Nullable String json) {
        if (json == null || json.trim().isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            JSONObject object = new JSONObject(json);
            Map<String, String> result = new LinkedHashMap<>();
            Iterator<String> keys = object.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                Object value = object.get(key);
                result.put(key, value == JSONObject.NULL ? "" : String.valueOf(value));
            }
            return result;
        } catch (JSONException e) {
            return Collections.emptyMap();
        }
    }
}
