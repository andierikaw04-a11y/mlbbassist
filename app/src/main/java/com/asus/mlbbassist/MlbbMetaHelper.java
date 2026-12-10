
package com.asus.mlbbassist;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MlbbMetaHelper {

    private static final String TAG = "MlbbMetaHelper";
    private static final String API =
            "https://mlbbdex.com/api/v1/rankings";

    private static final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    public interface Callback {
        void onSuccess(String data);
        void onError(String error);
    }

    public static void fetchRankings(Callback callback) {
        executor.execute(() -> {
            HttpURLConnection connection = null;

            try {
                URL url = new URL(API);
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(15000);
                connection.setRequestProperty(
                        "Accept", "application/json");

                int status = connection.getResponseCode();

                if (status != HttpURLConnection.HTTP_OK) {
                    throw new Exception("HTTP error: " + status);
                }

                InputStream input = connection.getInputStream();
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(
                                input, StandardCharsets.UTF_8));

                StringBuilder result = new StringBuilder();
                String line;

                while ((line = reader.readLine()) != null) {
                    result.append(line);
                }

                reader.close();
                input.close();

                String data = result.toString();

                new Handler(Looper.getMainLooper()).post(
                        () -> callback.onSuccess(data));

            } catch (Exception e) {
                Log.e(TAG, "Failed to fetch MLBB meta", e);

                new Handler(Looper.getMainLooper()).post(
                        () -> callback.onError(e.getMessage()));

            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });
    }
}
