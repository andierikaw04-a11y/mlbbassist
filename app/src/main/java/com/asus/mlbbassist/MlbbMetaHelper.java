
package com.asus.mlbbassist;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MlbbMetaHelper {

    private static final String TAG = "MlbbMetaHelper";

    private static final String API =
            "https://mlbbdex.com/api/v1";

    private static final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private static final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    public interface Callback {
        void onSuccess(String data);
        void onError(String error);
    }

    // Get general hero rankings
    public static void fetchRankings(Callback callback) {
        executor.execute(() -> {
            try {
                String data = getJson(API + "/rankings");

                mainHandler.post(() ->
                        callback.onSuccess(data));

            } catch (Exception e) {
                Log.e(TAG, "Ranking error", e);

                mainHandler.post(() ->
                        callback.onError(e.getMessage()));
            }
        });
    }

    // Get hero profile
    public static void fetchHero(
            String heroSlug,
            Callback callback) {

        executor.execute(() -> {
            try {
                validateSlug(heroSlug);

                String data = getJson(
                        API + "/heroes/" + heroSlug
                );

                mainHandler.post(() ->
                        callback.onSuccess(data));

            } catch (Exception e) {
                Log.e(TAG, "Hero error", e);

                mainHandler.post(() ->
                        callback.onError(e.getMessage()));
            }
        });
    }

    // Get hero builds and counters
    public static void fetchHeroMeta(
            String heroSlug,
            Callback callback) {

        executor.execute(() -> {
            try {
                validateSlug(heroSlug);

                String builds = getJson(
                        API + "/heroes/"
                        + heroSlug + "/builds"
                );

                String counters = getJson(
                        API + "/heroes/"
                        + heroSlug + "/counters"
                );

                String result =
                        "{\n" +
                        "\"rank_priority\":\"Epic\",\n" +
                        "\"hero\":\"" + heroSlug + "\",\n" +
                        "\"builds\":" + builds + ",\n" +
                        "\"counters\":" + counters + "\n" +
                        "}";

                mainHandler.post(() ->
                        callback.onSuccess(result));

            } catch (Exception e) {
                Log.e(TAG, "Hero meta error", e);

                mainHandler.post(() ->
                        callback.onError(e.getMessage()));
            }
        });
    }

    // Get latest patch list
    public static void fetchPatches(Callback callback) {
        executor.execute(() -> {
            try {
                String data = getJson(
                        API + "/patches"
                );

                mainHandler.post(() ->
                        callback.onSuccess(data));

            } catch (Exception e) {
                Log.e(TAG, "Patch error", e);

                mainHandler.post(() ->
                        callback.onError(e.getMessage()));
            }
        });
    }

    // Get item database
    public static void fetchItems(Callback callback) {
        executor.execute(() -> {
            try {
                String data = getJson(
                        API + "/items?locale=id"
                );

                mainHandler.post(() ->
                        callback.onSuccess(data));

            } catch (Exception e) {
                Log.e(TAG, "Items error", e);

                mainHandler.post(() ->
                        callback.onError(e.getMessage()));
            }
        });
    }

    // Validate hero slug
    private static void validateSlug(String slug)
            throws Exception {

        if (slug == null ||
                !slug.matches("[a-z0-9-]+")) {

            throw new Exception(
                    "Invalid hero slug"
            );
        }
    }

    // HTTP GET request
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

            BufferedReader reader =
                    new BufferedReader(
                            new InputStreamReader(
                                    connection.getInputStream(),
                                    StandardCharsets.UTF_8
                            )
                    );

            StringBuilder result =
                    new StringBuilder();

            String line;

            while ((line = reader.readLine()) != null) {
                result.append(line);
            }

            reader.close();

            return result.toString();

        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
