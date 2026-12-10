
package com.asus.mlbbassist;

import android.graphics.Bitmap;
import android.util.Log;

import com.google.ai.client.generativeai.GenerativeModel;
import com.google.ai.client.generativeai.java.GenerativeModelFutures;
import com.google.ai.client.generativeai.type.Content;
import com.google.ai.client.generativeai.type.GenerateContentResponse;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONObject;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public class GeminiHelper {

    private static final String TAG = "GeminiHelper";

    private final KeyManager keyManager;

    private final Executor executor =
            Executors.newSingleThreadExecutor();

    public interface Callback {
        void onSuccess(String result, long duration);
        void onError(String error, boolean isRateLimit);
    }

    private interface TextCallback {
        void onSuccess(String result);
        void onError(String error, boolean isRateLimit);
    }

    public GeminiHelper(KeyManager keyManager) {
        this.keyManager = keyManager;
    }

    public void analyzeImage(Bitmap bitmap, Callback callback) {

        long startTime = System.currentTimeMillis();

        if (bitmap == null) {
            callback.onError("Screenshot tidak ditemukan.", false);
            return;
        }

        identifyHero(bitmap, callback, startTime);
    }

    public void validateKey(Callback callback) {

        String key = keyManager.getActiveKey();
        String modelName = keyManager.getModel();

        if (key == null || key.isEmpty()) {
            callback.onError("No API key set.", false);
            return;
        }

        try {
            GenerativeModel gm =
                    new GenerativeModel(modelName, key);

            GenerativeModelFutures model =
                    GenerativeModelFutures.from(gm);

            Content content = new Content.Builder()
                    .addText("Hello")
                    .build();

            ListenableFuture<GenerateContentResponse> response =
                    model.generateContent(content);

            Futures.addCallback(
                    response,
                    new FutureCallback<GenerateContentResponse>() {

                        @Override
                        public void onSuccess(
                                GenerateContentResponse result) {

                            callback.onSuccess(
                                    "Connection Successful",
                                    0
                            );
                        }

                        @Override
                        public void onFailure(Throwable t) {

                            callback.onError(
                                    getErrorMessage(t),
                                    isRateLimitError(t)
                            );
                        }
                    },
                    executor
            );

        } catch (Exception e) {
            callback.onError(
                    getErrorMessage(e),
                    false
            );
        }
    }

    // ==========================================
    // STAGE 1: IDENTIFY HERO
    // ==========================================

    private void identifyHero(
            Bitmap bitmap,
            Callback callback,
            long startTime) {

        String username = keyManager.getUsername();

        String prompt =
                "You are an expert Mobile Legends Bang Bang coach.\n" +
                "Analyze this Mobile Legends scoreboard screenshot.\n\n" +

                "First determine whether this is a valid in-game " +
                "scoreboard showing players, heroes, KDA or items.\n\n" +

                "If it is NOT a valid scoreboard, output exactly:\n" +
                "INVALID_IMAGE\n\n" +

                "If valid, identify the user's hero.\n" +

                (username == null || username.isEmpty()
                        ? "Find the gold-highlighted row or YOU indicator.\n"
                        : "The user's username is '" + username +
                          "'. Identify that player's row.\n") +

                "Identify the hero's official English name.\n" +
                "Also provide its MLBBDex API slug in lowercase, " +
                "using hyphens instead of spaces.\n\n" +

                "Return ONLY valid JSON. No markdown.\n\n" +

                "{\n" +
                "  \"player_status\": {\n" +
                "    \"hero_name\": \"Hero Name\",\n" +
                "    \"kda\": \"0/0/0\"\n" +
                "  },\n" +
                "  \"hero_slug\": \"hero-slug\",\n" +
                "  \"top_threats\": [\"Enemy 1\", \"Enemy 2\"],\n" +
                "  \"recommended_build\": {\n" +
                "    \"counter_items\": [\"Item 1\", \"Item 2\"],\n" +
                "    \"damage_items\": \"Item\",\n" +
                "    \"reasoning\": \"Reason\"\n" +
                "  },\n" +
                "  \"teamfight_strategy\": \"Short strategy\"\n" +
                "}\n\n" +

                "Do not invent a hero if the screenshot is unclear.";

        generateWithRetry(
                bitmap,
                prompt,
                0,
                new TextCallback() {

                    @Override
                    public void onSuccess(String result) {

                        if (isInvalidImage(result)) {
                            callback.onSuccess(
                                    "INVALID_IMAGE",
                                    System.currentTimeMillis() - startTime
                            );
                            return;
                        }

                        JSONObject firstAnalysis;

                        try {
                            firstAnalysis = parseJson(result);
                        } catch (Exception e) {
                            callback.onError(
                                    "Gemini returned invalid JSON: " +
                                            getErrorMessage(e),
                                    false
                            );
                            return;
                        }

                        JSONObject playerStatus =
                                firstAnalysis.optJSONObject("player_status");

                        String heroName = playerStatus != null
                                ? playerStatus.optString("hero_name", "")
                                : "";

                        String heroSlug =
                                firstAnalysis.optString(
                                        "hero_slug",
                                        ""
                                ).trim().toLowerCase();

                        // Fallback: create slug from hero name.
                        if (heroSlug.isEmpty() && !heroName.isEmpty()) {
                            heroSlug = heroName
                                    .toLowerCase()
                                    .replaceAll("[^a-z0-9]+", "-")
                                    .replaceAll("^-|-$", "");
                        }

                        if (heroSlug.isEmpty() ||
                                !heroSlug.matches("[a-z0-9-]+")) {

                            Log.w(
                                    TAG,
                                    "Hero slug invalid. Using initial analysis."
                            );

                            callback.onSuccess(
                                    normalizeAnalysis(firstAnalysis),
                                    System.currentTimeMillis() - startTime
                            );
                            return;
                        }

                        Log.i(TAG, "Detected hero: " + heroSlug);

                        fetchMetaAndFinalize(
                                bitmap,
                                firstAnalysis,
                                heroSlug,
                                callback,
                                startTime
                        );
                    }

                    @Override
                    public void onError(
                            String error,
                            boolean isRateLimit) {

                        callback.onError(error, isRateLimit);
                    }
                }
        );
    }

    // ==========================================
    // STAGE 2: FETCH EPIC META
    // ==========================================

    private void fetchMetaAndFinalize(
            Bitmap bitmap,
            JSONObject firstAnalysis,
            String heroSlug,
            Callback callback,
            long startTime) {

        MlbbMetaHelper.fetchHeroMeta(
                heroSlug,
                new MlbbMetaHelper.Callback() {

                    @Override
                    public void onSuccess(String metaData) {

                        Log.d(TAG, "Epic meta received.");

                        String prompt = buildFinalPrompt(
                                firstAnalysis,
                                metaData
                        );

                        generateWithRetry(
                                bitmap,
                                prompt,
                                0,
                                new TextCallback() {

                                    @Override
                                    public void onSuccess(String result) {

                                        if (isInvalidImage(result)) {
                                            callback.onSuccess(
                                                    "INVALID_IMAGE",
                                                    System.currentTimeMillis()
                                                            - startTime
                                            );
                                            return;
                                        }

                                        try {
                                            JSONObject finalJson =
                                                    parseJson(result);

                                            callback.onSuccess(
                                                    normalizeAnalysis(finalJson),
                                                    System.currentTimeMillis()
                                                            - startTime
                                            );

                                        } catch (Exception e) {

                                            Log.e(
                                                    TAG,
                                                    "Final JSON parsing failed",
                                                    e
                                            );

                                            callback.onSuccess(
                                                    normalizeAnalysis(firstAnalysis),
                                                    System.currentTimeMillis()
                                                            - startTime
                                            );
                                        }
                                    }

                                    @Override
                                    public void onError(
                                            String error,
                                            boolean isRateLimit) {

                                        callback.onError(
                                                error,
                                                isRateLimit
                                        );
                                    }
                                }
                        );
                    }

                    @Override
                    public void onError(String error) {

                        Log.e(TAG, "Meta API unavailable: " + error);

                        // Keep the first analysis if meta API fails.
                        callback.onSuccess(
                                normalizeAnalysis(firstAnalysis),
                                System.currentTimeMillis() - startTime
                        );
                    }
                }
        );
    }

    // ==========================================
    // FINAL PROMPT
    // ==========================================

    private String buildFinalPrompt(
            JSONObject firstAnalysis,
            String metaData) {

        return
                "You are an expert Mobile Legends Bang Bang coach.\n\n" +

                "Analyze the provided scoreboard screenshot.\n\n" +

                "Initial hero identification and analysis:\n" +
                firstAnalysis.toString() + "\n\n" +

                "REAL HERO META DATA FROM MLBBDex:\n" +
                metaData + "\n\n" +

                "IMPORTANT RANK RULE:\n" +
                "The user's rank is EPIC.\n" +
                "Use ONLY builds_epic and counters_epic.\n" +
                "Do not use data from other ranks.\n\n" +

                "ANALYSIS INSTRUCTIONS:\n" +

                "1. Keep the user's hero and KDA accurate.\n" +

                "2. Analyze the enemy team composition and scoreboard.\n" +

                "3. Use counters_epic.weak to understand which heroes " +
                "statistically counter the user's hero in Epic rank.\n" +

                "4. Compare those counters with the actual enemy heroes " +
                "visible in the screenshot. Do not list heroes that are " +
                "not on the enemy team as immediate threats.\n" +

                "5. Recommend two situational counter items based on " +
                "enemy damage, healing, sustain, attack speed and " +
                "crowd control.\n" +

                "6. Use builds_epic as a reference for the user's hero. " +
                "Consider the available lane builds and their items.\n" +

                "7. Recommend damage_items based on the hero and match.\n" +

                "8. Explain why the recommended items work together.\n" +

                "9. Give a practical teamfight strategy based on the " +
                "enemy composition and scoreboard.\n\n" +

                "Never invent item names or claim an item appears in " +
                "the API if it does not.\n" +

                "If the API lacks information, use your MLBB knowledge " +
                "and reason from the screenshot.\n\n" +

                "Return ONLY valid JSON. No markdown.\n\n" +

                "{\n" +
                "  \"player_status\": {\n" +
                "    \"hero_name\": \"string\",\n" +
                "    \"kda\": \"string\"\n" +
                "  },\n" +
                "  \"top_threats\": [\"Enemy Hero 1\", \"Enemy Hero 2\"],\n" +
                "  \"recommended_build\": {\n" +
                "    \"counter_items\": [\"Item 1\", \"Item 2\"],\n" +
                "    \"damage_items\": \"Item\",\n" +
                "    \"reasoning\": \"Explain why these items work together.\"\n" +
                "  },\n" +
                "  \"teamfight_strategy\": \"string\"\n" +
                "}\n\n" +

                "At the end of teamfight_strategy, include this source " +
                "attribution: MLBBDex, based on Mobile Legends Wiki " +
                "(CC BY-SA).";
    }

    // ==========================================
    // GEMINI REQUEST + API KEY ROTATION
    // ==========================================

    private void generateWithRetry(
            Bitmap bitmap,
            String prompt,
            int retryCount,
            TextCallback callback) {

        String key = keyManager.getActiveKey();
        String modelName = keyManager.getModel();

        if (key == null || key.isEmpty()) {

            keyManager.rotateKey();

            if (retryCount < 3) {
                generateWithRetry(
                        bitmap,
                        prompt,
                        retryCount + 1,
                        callback
                );
            } else {
                callback.onError(
                        "No valid API keys found.",
                        false
                );
            }

            return;
        }

        try {
            GenerativeModel gm =
                    new GenerativeModel(modelName, key);

            GenerativeModelFutures model =
                    GenerativeModelFutures.from(gm);

            Content.Builder contentBuilder =
                    new Content.Builder()
                            .addText(prompt);

            if (bitmap != null) {
                contentBuilder.addImage(bitmap);
            }

            Content content = contentBuilder.build();

            ListenableFuture<GenerateContentResponse> response =
                    model.generateContent(content);

            Futures.addCallback(
                    response,
                    new FutureCallback<GenerateContentResponse>() {

                        @Override
                        public void onSuccess(
                                GenerateContentResponse result) {

                            String responseText = result.getText();

                            if (responseText == null ||
                                    responseText.trim().isEmpty()) {

                                callback.onError(
                                        "Gemini returned an empty response.",
                                        false
                                );
                                return;
                            }

                            Log.d(TAG, "Gemini response: " + responseText);

                            callback.onSuccess(responseText);
                        }

                        @Override
                        public void onFailure(Throwable t) {

                            Log.e(TAG, "Gemini request failed", t);

                            String error = getErrorMessage(t);
                            boolean rateLimit = isRateLimitError(t);

                            if (rateLimit) {

                                keyManager.rotateKey();

                                if (retryCount < 3) {
                                    generateWithRetry(
                                            bitmap,
                                            prompt,
                                            retryCount + 1,
                                            callback
                                    );
                                } else {
                                    callback.onError(
                                            "All keys exhausted or rate limited.",
                                            true
                                    );
                                }

                            } else {
                                callback.onError(error, false);
                            }
                        }
                    },
                    executor
            );

        } catch (Exception e) {

            Log.e(TAG, "Gemini initialization failed", e);

            callback.onError(
                    getErrorMessage(e),
                    false
            );
        }
    }

    // ==========================================
    // JSON NORMALIZATION
    // ==========================================

    private JSONObject parseJson(String raw)
            throws Exception {

        if (raw == null) {
            throw new Exception("Empty JSON response.");
        }

        String cleaned = raw.trim();

        cleaned = cleaned.replace("```json", "");
        cleaned = cleaned.replace("```", "");
        cleaned = cleaned.trim();

        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');

        if (start < 0 || end <= start) {
            throw new Exception("JSON object not found.");
        }

        return new JSONObject(
                cleaned.substring(start, end + 1)
        );
    }

    /*
     * Ensures the response always uses the structure
     * expected by MlbbOverlayService.
     */
    private String normalizeAnalysis(JSONObject source) {

        try {
            JSONObject result = new JSONObject();

            JSONObject player =
                    source.optJSONObject("player_status");

            if (player == null) {
                player = new JSONObject();

                player.put(
                        "hero_name",
                        source.optString("hero_name", "Unknown")
                );

                player.put(
                        "kda",
                        source.optString("kda", "Unknown")
                );
            }

            result.put("player_status", player);

            result.put(
                    "top_threats",
                    source.optJSONArray("top_threats") != null
                            ? source.optJSONArray("top_threats")
                            : new org.json.JSONArray()
            );

            JSONObject build =
                    source.optJSONObject("recommended_build");

            if (build == null) {
                build = new JSONObject();

                build.put(
                        "counter_items",
                        new org.json.JSONArray()
                );

                build.put("damage_items", "");
                build.put("reasoning", "");
            }

            result.put("recommended_build", build);

            result.put(
                    "teamfight_strategy",
                    source.optString(
                            "teamfight_strategy",
                            "No strategy provided."
                    )
            );

            return result.toString();

        } catch (Exception e) {
            Log.e(TAG, "Normalization error", e);
            return source.toString();
        }
    }

    // ==========================================
    // UTILITIES
    // ==========================================

    private boolean isInvalidImage(String result) {

        if (result == null) {
            return false;
        }

        String cleaned = result.trim()
                .replace("```", "")
                .trim();

        return cleaned.equalsIgnoreCase("INVALID_IMAGE") ||
                cleaned.equalsIgnoreCase("'INVALID_IMAGE'") ||
                cleaned.equalsIgnoreCase("\"INVALID_IMAGE\"");
    }

    private boolean isRateLimitError(Throwable t) {

        String error = getErrorMessage(t).toLowerCase();

        return error.contains("429") ||
                error.contains("resource_exhausted") ||
                error.contains("quota exceeded") ||
                error.contains("rate limit");
    }

    private static String getErrorMessage(Throwable t) {

        if (t == null) {
            return "Unknown error.";
        }

        String message = t.getMessage();

        return message != null
                ? message
                : t.toString();
    }
}
