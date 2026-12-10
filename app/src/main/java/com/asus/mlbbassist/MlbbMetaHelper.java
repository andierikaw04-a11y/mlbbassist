
package com.asus.mlbbassist;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MlbbMetaHelper {

    private static final String TAG = "MlbbMetaHelper";
    private static final String API = "https://mlbbdex.com/api/v1";

    private static final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private static final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    public interface Callback {
        void onSuccess(String data);
        void onError(String error);
    }

    public static void fetchRankings(Callback callback) {
        executeRequest(API + "/rankings", callback);
    }

    public static void fetchHero(String heroSlug, Callback callback) {
        try {
            validateSlug(heroSlug);
        } catch (Exception e) {
            callback.onError(e.getMessage());
            return;
        }

        executeRequest(API + "/heroes/" + heroSlug, callback);
    }

    public static void fetchHeroMeta(
            String heroSlug,
            Callback callback) {

        try {
            validateSlug(heroSlug);
        } catch (Exception e) {
            callback.onError(e.getMessage());
            return;
        }

        executor.execute(() -> {
            try {
                String buildsResponse = getJson(
                        API + "/heroes/" + heroSlug + "/builds"
                );

                String countersResponse = getJson(
                        API + "/heroes/" + heroSlug + "/counters"
                );

                // Ambil katalog item terbaru dalam bahasa Inggris.
                String itemsResponse = getJson(
                        API + "/items?locale=en"
                );

                JSONObject buildsRoot =
                        new JSONObject(buildsResponse);

                JSONObject countersRoot =
                        new JSONObject(countersResponse);

                JSONObject itemsRoot =
                        new JSONObject(itemsResponse);

                JSONObject buildsData =
                        buildsRoot.optJSONObject("data");

                JSONObject countersData =
                        countersRoot.optJSONObject("data");

                if (buildsData == null || countersData == null) {
                    throw new Exception(
                            "Struktur build atau counter MLBBDex tidak ditemukan."
                    );
                }

                JSONObject epicBuilds = new JSONObject();

                String[] lanes = {
                        "Exp", "Gold", "Jungle", "Mid", "Roam"
                };

                for (String lane : lanes) {
                    JSONObject laneData =
                            getObjectIgnoreCase(buildsData, lane);

                    if (laneData == null) {
                        continue;
                    }

                    JSONArray epic =
                            getArrayIgnoreCase(laneData, "epic");

                    if (epic != null) {
                        epicBuilds.put(lane, epic);
                    }
                }

                JSONObject epicCounters =
                        getObjectIgnoreCase(countersData, "epic");

                if (epicCounters == null) {
                    throw new Exception(
                            "Data counter Epic tidak tersedia."
                    );
                }

                JSONArray currentItems =
                        extractCurrentItemNames(itemsRoot);

                if (currentItems.length() == 0) {
                    throw new Exception(
                            "Katalog item terbaru tidak berhasil dibaca."
                    );
                }

                JSONObject result = new JSONObject();

                result.put("hero", heroSlug);
                result.put("rank", "epic");
                result.put("builds_epic", epicBuilds);
                result.put("counters_epic", epicCounters);
                result.put("current_items", currentItems);

                JSONObject source = new JSONObject();
                source.put("name", "MLBBDex");
                source.put("url", "https://mlbbdex.com");
                source.put(
                        "underlying_data",
                        "Mobile Legends Wiki"
                );
                source.put("license", "CC BY-SA");

                result.put("source", source);

                String finalData = result.toString();

                Log.d(
                        TAG,
                        "Epic meta loaded. Current item count: " +
                                currentItems.length()
                );

                mainHandler.post(() ->
                        callback.onSuccess(finalData));

            } catch (Exception e) {
                Log.e(TAG, "Hero meta error", e);

                String message = e.getMessage();

                mainHandler.post(() ->
                        callback.onError(
                                message != null
                                        ? message
                                        : "Gagal mengambil data meta."
                        ));
            }
        });
    }

    public static void fetchPatches(Callback callback) {
        executeRequest(API + "/patches", callback);
    }

    public static void fetchItems(Callback callback) {
        executeRequest(
                API + "/items?locale=en",
                callback
        );
    }

    /*
     * Membaca daftar nama item dari katalog resmi MLBBDex.
     * Hanya mengambil nilai dari field yang berkaitan dengan nama item.
     */
    private static JSONArray extractCurrentItemNames(
            JSONObject root) throws Exception {

        JSONArray data = root.optJSONArray("data");

        if (data == null) {
            throw new Exception(
                    "Format katalog item tidak sesuai."
            );
        }

        JSONArray names = new JSONArray();

        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);

            if (item == null) {
                continue;
            }

            String name = findItemName(item);

            if (name != null && !name.trim().isEmpty()) {
                addUniqueName(names, name.trim());
            }
        }

        return names;
    }

    private static String findItemName(JSONObject item) {

        String[] possibleFields = {
                "name",
                "name_en",
                "english_name",
                "title"
        };

        for (String field : possibleFields) {
            Object value = getValueIgnoreCase(item, field);

            if (value instanceof String) {
                String name = ((String) value).trim();

                if (!name.isEmpty()) {
                    return name;
                }
            }

            if (value instanceof JSONObject) {
                JSONObject names = (JSONObject) value;

                String english = names.optString(
                        "en",
                        names.optString("english", "")
                );

                if (!english.trim().isEmpty()) {
                    return english.trim();
                }
            }
        }

        return null;
    }

    private static void addUniqueName(
            JSONArray array,
            String name) throws Exception {

        for (int i = 0; i < array.length(); i++) {
            if (array.optString(i).equalsIgnoreCase(name)) {
                return;
            }
        }

        array.put(name);
    }

    private static JSONObject getObjectIgnoreCase(
            JSONObject object,
            String key) {

        Object value = getValueIgnoreCase(object, key);

        return value instanceof JSONObject
                ? (JSONObject) value
                : null;
    }

    private static JSONArray getArrayIgnoreCase(
            JSONObject object,
            String key) {

        Object value = getValueIgnoreCase(object, key);

        return value instanceof JSONArray
                ? (JSONArray) value
                : null;
    }

    private static Object getValueIgnoreCase(
            JSONObject object,
            String key) {

        if (object == null) {
            return null;
        }

        Iterator<String> keys = object.keys();

        while (keys.hasNext()) {
            String current = keys.next();

            if (current.equalsIgnoreCase(key)) {
                return object.opt(current);
            }
        }

        return null;
    }

    private static void executeRequest(
            String url,
            Callback callback) {

        executor.execute(() -> {
            try {
                String data = getJson(url);

                mainHandler.post(() ->
                        callback.onSuccess(data));

            } catch (Exception e) {
                Log.e(TAG, "Request error", e);

                String message = e.getMessage();

                mainHandler.post(() ->
                        callback.onError(
                                message != null
                                        ? message
                                        : "Gagal menghubungi server meta."
                        ));
            }
        });
    }

    private static void validateSlug(String slug)
            throws Exception {

        if (slug == null ||
                !slug.matches("[a-z0-9-]+")) {

            throw new Exception("Invalid hero slug.");
        }
    }

    private static String getJson(String urlString)
            throws Exception {

        HttpURLConnection connection = null;

        try {
            URL url = new URL(urlString);

            connection = (HttpURLConnection)
                    url.openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);

            connection.setRequestProperty(
                    "Accept",
                    "application/json"
            );

            int status = connection.getResponseCode();

            if (status != HttpURLConnection.HTTP_OK) {
                throw new Exception(
                        "HTTP Error: " + status
                );
            }

            StringBuilder result = new StringBuilder();

            try (BufferedReader reader =
                         new BufferedReader(
                                 new InputStreamReader(
                                         connection.getInputStream(),
                                         StandardCharsets.UTF_8
                                 ))) {

                String line;

                while ((line = reader.readLine()) != null) {
                    result.append(line);
                }
            }

            return result.toString();

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
