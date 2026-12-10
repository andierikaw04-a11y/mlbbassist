
package com.asus.mlbbassist;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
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

    public static void fetchHero(
            String heroSlug,
            Callback callback) {

        try {
            validateSlug(heroSlug);
        } catch (Exception e) {
            callback.onError(e.getMessage());
            return;
        }

        executeRequest(API + "/heroes/" + heroSlug, callback);
    }

    /*
     * Mengambil build dan counter khusus rank Epic.
     * Build disimpan berdasarkan lane.
     */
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

                JSONObject buildsRoot =
                        new JSONObject(buildsResponse);

                JSONObject countersRoot =
                        new JSONObject(countersResponse);

                JSONObject buildsData =
                        buildsRoot.optJSONObject("data");

                JSONObject countersData =
                        countersRoot.optJSONObject("data");

                if (buildsData == null || countersData == null) {
                    throw new Exception(
                            "Struktur data meta tidak ditemukan."
                    );
                }

                // Ambil build Epic dari setiap lane.
                JSONObject epicBuilds = new JSONObject();

                String[] lanes = {
                        "Exp", "Gold", "Jungle", "Mid", "Roam"
                };

                for (String lane : lanes) {
                    JSONObject laneData =
                            buildsData.optJSONObject(lane);

                    if (laneData != null) {
                        JSONArray epic =
                                laneData.optJSONArray("epic");

                        if (epic != null) {
                            epicBuilds.put(lane, epic);
                        }
                    }
                }

                // Ambil counter Epic.
                JSONObject epicCounters =
                        countersData.optJSONObject("epic");

                if (epicCounters == null) {
                    throw new Exception(
                            "Data counter Epic tidak tersedia."
                    );
                }

                JSONObject result = new JSONObject();

                result.put("hero", heroSlug);
                result.put("rank", "epic");
                result.put("builds_epic", epicBuilds);
                result.put("counters_epic", epicCounters);

                // Informasi atribusi sumber.
                JSONObject source = new JSONObject();
                source.put("name", "MLBBDex");
                source.put("url", "https://mlbbdex.com");
                source.put(
                        "underlying_data",
                        "Mobile Legends Wiki, CC BY-SA"
                );

                result.put("source", source);

                String finalData = result.toString();

                Log.d(TAG, "Epic meta loaded: " + finalData);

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
                API + "/items?locale=id",
                callback
        );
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
