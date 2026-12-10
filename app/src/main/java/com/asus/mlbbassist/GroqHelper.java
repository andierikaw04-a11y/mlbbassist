
package com.asus.mlbbassist;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class GroqHelper {

    private static final String TAG = "GroqHelper";

    private static final String API_URL =
            "https://api.groq.com/openai/v1/chat/completions";

    private static final String MODEL =
            "qwen/qwen3.8-27b";

    private final KeyManager keyManager;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    public interface Callback {
        void onSuccess(String result, long duration);
        void onError(String error, boolean isRateLimit);
    }

    public GroqHelper(KeyManager keyManager) {
        this.keyManager = keyManager;
    }

    // ==========================================
    // VALIDATE GROQ API KEY
    // ==========================================

    public void validateKey(Callback callback) {

        executor.execute(() -> {

            long startTime = System.currentTimeMillis();

            try {

                String apiKey = keyManager.getGroqKey();

                if (apiKey == null || apiKey.trim().isEmpty()) {
                    throw new Exception("Groq API Key is empty");
                }

                JSONObject message = new JSONObject();
                message.put("role", "user");
                message.put(
                        "content",
                        "Reply with: Groq connection successful"
                );

                JSONArray messages = new JSONArray();
                messages.put(message);

                JSONObject body = new JSONObject();
                body.put("model", MODEL);
                body.put("messages", messages);
                body.put("max_completion_tokens", 100);
                body.put("temperature", 0.2);

                JSONObject response = postRequest(body, apiKey);

                String result = getResponseText(response);

                if (result.isEmpty()) {
                    throw new Exception("Empty response from Groq");
                }

                long duration =
                        System.currentTimeMillis() - startTime;

                mainHandler.post(() ->
                        callback.onSuccess(
                                "Groq Connected: " + duration + " ms",
                                duration
                        )
                );

            } catch (Exception e) {

                sendError(callback, e);
            }
        });
    }

    // ==========================================
    // ANALYZE SCREENSHOT
    // ==========================================

    public void analyzeImage(Bitmap bitmap, Callback callback) {

        executor.execute(() -> {

            long startTime = System.currentTimeMillis();

            try {

                String apiKey = keyManager.getGroqKey();

                if (apiKey == null || apiKey.trim().isEmpty()) {
                    throw new Exception("Groq API Key is empty");
                }

                if (bitmap == null) {
                    throw new Exception("Screenshot is empty");
                }

                // STEP 1: IDENTIFY HERO

                String imageBase64 = bitmapToBase64(bitmap);

                String heroPrompt =
                        "Analyze this Mobile Legends Bang Bang screenshot. " +
                        "Identify the player's hero. " +
                        "Return ONLY valid JSON with these fields: " +
                        "{\"hero_name\":\"exact hero name\"," +
                        "\"hero_slug\":\"hero slug in lowercase English\"}. " +
                        "Do not guess if the hero cannot be identified.";

                JSONObject heroResponse = sendImageRequest(
                        apiKey,
                        imageBase64,
                        heroPrompt,
                        false
                );

                String heroText = getResponseText(heroResponse);

                JSONObject heroData = parseJson(heroText);

                String heroName =
                        heroData.optString("hero_name", "");

                String heroSlug =
                        heroData.optString("hero_slug", "");

                if (heroSlug.isEmpty()) {
                    throw new Exception(
                            "Groq could not identify the hero. " +
                            "Please try another screenshot."
                    );
                }

                Log.d(TAG, "Hero identified: " + heroName);
                Log.d(TAG, "Hero slug: " + heroSlug);

                // STEP 2: FETCH MLBB META DATA

                MlbbMetaHelper metaHelper =
                        new MlbbMetaHelper();

                metaHelper.fetchHeroMeta(
                        heroSlug,
                        new MlbbMetaHelper.Callback() {

                            @Override
                            public void onSuccess(String metaData) {

                                executor.execute(() -> {

                                    try {

                                        String finalPrompt =
                                                buildFinalPrompt(
                                                        heroName,
                                                        metaData
                                                );

                                        JSONObject finalResponse =
                                                sendImageRequest(
                                                        apiKey,
                                                        imageBase64,
                                                        finalPrompt,
                                                        true
                                                );

                                        String result =
                                                getResponseText(finalResponse);

                                        JSONObject finalJson =
                                                parseJson(result);

                                        normalizeAnalysis(finalJson);

                                        long duration =
                                                System.currentTimeMillis()
                                                        - startTime;

                                        mainHandler.post(() ->
                                                callback.onSuccess(
                                                        finalJson.toString(),
                                                        duration
                                                )
                                        );

                                    } catch (Exception e) {

                                        sendError(callback, e);
                                    }
                                });
                            }

                            @Override
                            public void onError(String error) {

                                sendError(
                                        callback,
                                        new Exception(
                                                "MLBB meta data error: " + error
                                        )
                                );
                            }
                        }
                );

            } catch (Exception e) {

                sendError(callback, e);
            }
        });
    }

    // ==========================================
    // FINAL ANALYSIS PROMPT
    // ==========================================

    private String buildFinalPrompt(
            String heroName,
            String metaData
    ) {

        return "You are an expert Mobile Legends Bang Bang coach. " +

                "Analyze the provided MLBB screenshot carefully. " +

                "The player's identified hero is: " + heroName + ". " +

                "PLAYER INFORMATION: " +
                "Read the player's KDA, gold, level, equipment, " +
                "and match situation from the screenshot. " +

                "MLBB META DATA: " +
                metaData + " " +

                "IMPORTANT RULES: " +
                "1. Use the supplied meta data as the reference. " +
                "2. Recommend only valid MLBB equipment names found " +
                "in the supplied current item catalog. " +
                "3. Do not invent equipment names. " +
                "4. Consider enemy heroes and their threats. " +
                "5. Adapt recommendations to the player's current situation. " +
                "6. Do not recommend items that are already fully equipped. " +
                "7. Provide practical teamfight advice. " +
                "8. If screenshot information is unclear, say so instead " +
                "of inventing statistics. " +

                "RETURN ONLY VALID JSON. No Markdown and no code fences. " +

                "Use exactly this structure: " +

                "{ " +
                "\"player_status\": { " +
                "\"hero\": \"\", " +
                "\"kda\": \"\", " +
                "\"gold\": \"\", " +
                "\"level\": \"\", " +
                "\"analysis\": \"\" " +
                "}, " +

                "\"top_threats\": [ " +
                "{ " +
                "\"hero\": \"\", " +
                "\"reason\": \"\", " +
                "\"counter_item\": \"\" " +
                "} " +
                "], " +

                "\"recommended_build\": { " +
                "\"items\": [ " +
                "{ " +
                "\"name\": \"\", " +
                "\"reason\": \"\" " +
                "} " +
                "] " +
                "}, " +

                "\"teamfight_strategy\": \"\" " +
                "} ";
    }

    // ==========================================
    // SEND IMAGE REQUEST
    // ==========================================

    private JSONObject sendImageRequest(
            String apiKey,
            String imageBase64,
            String prompt,
            boolean jsonMode
    ) throws Exception {

        JSONArray content = new JSONArray();

        JSONObject textContent = new JSONObject();
        textContent.put("type", "text");
        textContent.put("text", prompt);

        content.put(textContent);

        JSONObject imageUrl = new JSONObject();
        imageUrl.put(
                "url",
                "data:image/jpeg;base64," + imageBase64
        );

        JSONObject imageContent = new JSONObject();
        imageContent.put("type", "image_url");
        imageContent.put("image_url", imageUrl);

        content.put(imageContent);

        JSONObject message = new JSONObject();
        message.put("role", "user");
        message.put("content", content);

        JSONArray messages = new JSONArray();
        messages.put(message);

        JSONObject body = new JSONObject();
        body.put("model", MODEL);
        body.put("messages", messages);
        body.put("temperature", 0.2);
        body.put("max_completion_tokens", 2048);

        if (jsonMode) {
            JSONObject responseFormat = new JSONObject();
            responseFormat.put("type", "json_object");
            body.put("response_format", responseFormat);
        }

        return postRequest(body, apiKey);
    }

    // ==========================================
    // HTTP REQUEST
    // ==========================================

    private JSONObject postRequest(
            JSONObject body,
            String apiKey
    ) throws Exception {

        HttpURLConnection connection = null;

        try {

            URL url = new URL(API_URL);

            connection =
                    (HttpURLConnection) url.openConnection();

            connection.setRequestMethod("POST");
            connection.setConnectTimeout(30000);
            connection.setReadTimeout(90000);
            connection.setDoOutput(true);

            connection.setRequestProperty(
                    "Content-Type",
                    "application/json"
            );

            connection.setRequestProperty(
                    "Authorization",
                    "Bearer " + apiKey
            );

            byte[] data = body.toString().getBytes(
                    StandardCharsets.UTF_8
            );

            try (OutputStream output =
                         connection.getOutputStream()) {

                output.write(data);
                output.flush();
            }

            int status = connection.getResponseCode();

            InputStream stream =
                    status >= 200 && status < 300
                            ? connection.getInputStream()
                            : connection.getErrorStream();

            String responseText = readStream(stream);

            if (status < 200 || status >= 300) {

                String message = responseText;

                try {

                    JSONObject errorJson =
                            new JSONObject(responseText);

                    JSONObject errorObject =
                            errorJson.optJSONObject("error");

                    if (errorObject != null) {
                        message = errorObject.optString(
                                "message",
                                responseText
                        );
                    }

                } catch (Exception ignored) {
                }

                throw new Exception(
                        "Groq API Error (" + status + "): " + message
                );
            }

            return new JSONObject(responseText);

        } finally {

            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    // ==========================================
    // READ HTTP RESPONSE
    // ==========================================

    private String readStream(InputStream stream)
            throws Exception {

        if (stream == null) {
            return "";
        }

        StringBuilder result = new StringBuilder();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        stream,
                        StandardCharsets.UTF_8
                )
        )) {

            String line;

            while ((line = reader.readLine()) != null) {
                result.append(line);
            }
        }

        return result.toString();
    }

    // ==========================================
    // GET RESPONSE TEXT
    // ==========================================

    private String getResponseText(JSONObject response)
            throws Exception {

        JSONArray choices =
                response.optJSONArray("choices");

        if (choices == null || choices.length() == 0) {
            throw new Exception("Groq returned no choices");
        }

        JSONObject choice = choices.getJSONObject(0);

        JSONObject message = choice.optJSONObject("message");

        if (message == null) {
            throw new Exception("Groq response message is empty");
        }

        String result = message.optString("content", "");

        if (result.trim().isEmpty()) {
            throw new Exception("Groq returned empty content");
        }

        return result.trim();
    }

    // ==========================================
    // BITMAP TO BASE64
    // ==========================================

    private String bitmapToBase64(Bitmap bitmap)
            throws Exception {

        ByteArrayOutputStream output =
                new ByteArrayOutputStream();

        boolean compressed = bitmap.compress(
                Bitmap.CompressFormat.JPEG,
                85,
                output
        );

        if (!compressed) {
            throw new Exception("Failed to encode screenshot");
        }

        byte[] bytes = output.toByteArray();

        return Base64.encodeToString(
                bytes,
                Base64.NO_WRAP
        );
    }

    // ==========================================
    // JSON PARSER
    // ==========================================

    private JSONObject parseJson(String text)
            throws Exception {

        if (text == null || text.trim().isEmpty()) {
            throw new Exception("AI returned empty JSON");
        }

        String cleaned = text.trim();

        cleaned = cleaned.replace("```json", "");
        cleaned = cleaned.replace("```JSON", "");
        cleaned = cleaned.replace("```", "");
        cleaned = cleaned.trim();

        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');

        if (start < 0 || end <= start) {
            throw new Exception(
                    "Invalid JSON response: " + cleaned
            );
        }

        cleaned = cleaned.substring(start, end + 1);

        return new JSONObject(cleaned);
    }

    // ==========================================
    // NORMALIZE ANALYSIS
    // ==========================================

    private void normalizeAnalysis(JSONObject json)
            throws Exception {

        if (!json.has("player_status")) {
            json.put("player_status", new JSONObject());
        }

        if (!json.has("top_threats")) {
            json.put("top_threats", new JSONArray());
        }

        if (!json.has("recommended_build")) {
            json.put("recommended_build", new JSONObject());
        }

        if (!json.has("teamfight_strategy")) {
            json.put("teamfight_strategy", "");
        }

        JSONObject build =
                json.optJSONObject("recommended_build");

        if (build == null) {

            Object buildObject =
                    json.opt("recommended_build");

            if (buildObject instanceof String) {

                try {

                    build = new JSONObject(
                            (String) buildObject
                    );

                    json.put("recommended_build", build);

                } catch (Exception ignored) {

                    build = new JSONObject();
                    json.put("recommended_build", build);
                }

            } else {

                build = new JSONObject();
                json.put("recommended_build", build);
            }
        }

        if (!build.has("items")) {
            build.put("items", new JSONArray());
        }
    }

    // ==========================================
    // ERROR HANDLING
    // ==========================================

    private void sendError(
            Callback callback,
            Exception exception
    ) {

        String error = exception.getMessage();

        if (error == null || error.isEmpty()) {
            error = "Unknown Groq error";
        }

        Log.e(TAG, error, exception);

        final String finalError = error;
        final boolean rateLimit = isRateLimitError(error);

        mainHandler.post(() ->
                callback.onError(
                        finalError,
                        rateLimit
                )
        );
    }

    private boolean isRateLimitError(String error) {

        if (error == null) {
            return false;
        }

        String lower = error.toLowerCase();

        return lower.contains("rate_limit")
                || lower.contains("rate limit")
                || lower.contains("429")
                || lower.contains("quota")
                || lower.contains("too many requests");
    }
}
