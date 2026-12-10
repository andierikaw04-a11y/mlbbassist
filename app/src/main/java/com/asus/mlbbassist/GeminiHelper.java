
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

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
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
            callback.onError(
                    "Screenshot tidak ditemukan.",
                    false
            );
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

                "Determine whether this is a valid in-game " +
                "scoreboard showing players, heroes, KDA or items.\n\n" +

                "If it is NOT a valid scoreboard, output exactly:\n" +
                "INVALID_IMAGE\n\n" +

                "If valid, identify the user's hero.\n" +

                (username == null || username.trim().isEmpty()
                        ? "Find the gold-highlighted row or YOU indicator.\n"
                        : "The user's username is '" + username +
                          "'. Identify that player's row.\n") +

                "Identify the hero's official English name.\n" +
                "Provide its MLBBDex API slug in lowercase, " +
                "using hyphens instead of spaces.\n\n" +

                "Return ONLY valid JSON. No markdown.\n\n" +

                "{\n" +
                "  \"player_status\": {\n" +
                "    \"hero_name\": \"Hero Name\",\n" +
                "    \"kda\": \"0/0/0\"\n" +
                "  },\n" +
                "  \"hero_slug\": \"hero-slug\",\n" +
                "  \"top_threats\": [],\n" +
                "  \"recommended_build\": {\n" +
                "    \"counter_items\": [],\n" +
                "    \"damage_items\": \"\",\n" +
                "    \"reasoning\": \"\"\n" +
                "  },\n" +
                "  \"teamfight_strategy\": \"\"\n" +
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
                                ).trim().toLowerCase(Locale.ROOT);

                        if (heroSlug.isEmpty() && !heroName.isEmpty()) {
                            heroSlug = heroName
                                    .toLowerCase(Locale.ROOT)
                                    .replaceAll("[^a-z0-9]+", "-")
                                    .replaceAll("^-|-$", "");
                        }

                        if (heroSlug.isEmpty() ||
                                !heroSlug.matches("[a-z0-9-]+")) {

                            callback.onError(
                                    "Hero tidak berhasil dikenali.",
                                    false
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
    // STAGE 2: FETCH EPIC META AND ITEM CATALOG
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

                        try {
                            Set<String> validItems =
                                    extractValidItems(metaData);

                            if (validItems.isEmpty()) {
                                throw new Exception(
                                        "Katalog item terbaru kosong."
                                );
                            }

                            Log.d(
                                    TAG,
                                    "Current item catalog loaded: " +
                                            validItems.size()
                            );

                            String prompt = buildFinalPrompt(
                                    firstAnalysis,
                                    metaData,
                                    validItems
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
                                                        normalizeAnalysis(
                                                                finalJson,
                                                                validItems
                                                        ),
                                                        System.currentTimeMillis()
                                                                - startTime
                                                );

                                            } catch (Exception e) {

                                                Log.e(
                                                        TAG,
                                                        "Final JSON parsing failed",
                                                        e
                                                );

                                                callback.onError(
                                                        "Format hasil analisis Gemini tidak valid: " +
                                                                getErrorMessage(e),
                                                        false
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

                        } catch (Exception e) {
                            Log.e(TAG, "Meta validation error", e);

                            callback.onError(
                                    getErrorMessage(e),
                                    false
                            );
                        }
                    }

                    @Override
                    public void onError(String error) {

                        Log.e(TAG, "Meta API unavailable: " + error);

                        callback.onError(
                                "Data MLBBDex gagal diambil. " +
                                        "Analisis dihentikan agar tidak " +
                                        "merekomendasikan item yang belum terverifikasi. " +
                                        error,
                                false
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
            String metaData,
            Set<String> validItems) {

        StringBuilder itemList = new StringBuilder();

        for (String item : validItems) {
            itemList.append("- ")
                    .append(item)
                    .append("\n");
        }

        return
                "You are an expert Mobile Legends Bang Bang coach.\n\n" +

                "Analyze the provided scoreboard screenshot.\n\n" +

                "INITIAL HERO IDENTIFICATION:\n" +
                firstAnalysis.toString() + "\n\n" +

                "REAL HERO META DATA FROM MLBBDex:\n" +
                metaData + "\n\n" +

                "CURRENT VERIFIED SHOP ITEM CATALOG:\n" +
                itemList.toString() + "\n" +

                "IMPORTANT RANK RULE:\n" +
                "The user's rank is EPIC.\n" +
                "Use ONLY builds_epic and counters_epic.\n" +
                "Never use data from other ranks.\n\n" +

                "IMPORTANT ITEM RULES:\n" +
                "1. Every recommended item MUST exactly match " +
                "one name in CURRENT VERIFIED SHOP ITEM CATALOG.\n" +
                "2. Never recommend an item that is not in that catalog.\n" +
                "3. Never use removed or outdated item names.\n" +
                "4. Winter Truncheon is an outdated name. " +
                "Use Winter Crown only if it fits the situation.\n" +
                "5. Athena's Shield is an outdated name. " +
                "Use Valkyrie's Shield only if it fits the situation.\n" +
                "6. Necklace of Durance is removed. Its anti-heal " +
                "effect was incorporated into Glowing Wand. " +
                "Recommend Glowing Wand only when its current effect " +
                "and the match situation make it appropriate.\n" +
                "7. Do not automatically replace an old item with " +
                "another item if their functions are different.\n" +
                "8. If no verified item fits, return an empty string " +
                "or an empty array instead of inventing an item.\n\n" +

                "ANALYSIS INSTRUCTIONS:\n" +
                "1. Keep the user's hero and KDA accurate.\n" +
                "2. Analyze the enemy team composition and scoreboard.\n" +
                "3. Use counters_epic to identify statistical counters.\n" +
                "4. Compare counters with actual enemy heroes visible " +
                "in the screenshot. Do not list absent heroes as threats.\n" +
                "5. Recommend two situational counter items based on " +
                "enemy damage, healing, sustain, attack speed and CC.\n" +
                "6. Use builds_epic as a reference for the user's hero " +
                "and available lane.\n" +
                "7. Recommend one damage_items entry if appropriate.\n" +
                "8. Explain why the selected items work together.\n" +
                "9. Give a practical teamfight strategy.\n\n" +

                "Return ONLY valid JSON. No markdown.\n\n" +

                "{\n" +
                "  \"player_status\": {\n" +
                "    \"hero_name\": \"string\",\n" +
                "    \"kda\": \"string\"\n" +
                "  },\n" +
                "  \"top_threats\": [\"Enemy Hero 1\", \"Enemy Hero 2\"],\n" +
                "  \"recommended_build\": {\n" +
                "    \"counter_items\": [\"Exact Catalog Item 1\", \"Exact Catalog Item 2\"],\n" +
                "    \"damage_items\": \"Exact Catalog Item\",\n" +
                "    \"reasoning\": \"Explain why these items work together.\"\n" +
                "  },\n" +
                "  \"teamfight_strategy\": \"string\"\n" +
                "}\n\n" +

                "At the end of teamfight_strategy, include source " +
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

        if (key == null || key.trim().isEmpty()) {

            if (retryCount < 3) {
                keyManager.rotateKey();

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

                            callback.onSuccess(responseText);
                        }

                        @Override
                        public void onFailure(Throwable t) {

                            Log.e(TAG, "Gemini request failed", t);

                            String error = getErrorMessage(t);
                            boolean rateLimit = isRateLimitError(t);

                            if (rateLimit && retryCount < 3) {

                                keyManager.rotateKey();

                                generateWithRetry(
                                        bitmap,
                                        prompt,
                                        retryCount + 1,
                                        callback
                                );

                            } else if (rateLimit) {

                                callback.onError(
                                        "All available keys are rate limited. " +
                                                "Check your Google AI Studio quota.",
                                        true
                                );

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
    // CURRENT ITEM VALIDATION
    // ==========================================

    private Set<String> extractValidItems(String metaData)
            throws Exception {

        JSONObject meta = new JSONObject(metaData);

        JSONArray items = meta.optJSONArray("current_items");

        if (items == null) {
            throw new Exception(
                    "Daftar current_items tidak ditemukan."
            );
        }

        Set<String> validItems = new HashSet<>();

        for (int i = 0; i < items.length(); i++) {
            String name = items.optString(i, "").trim();

            if (!name.isEmpty()) {
                validItems.add(name);
            }
        }

        return validItems;
    }

    private String findExactItem(
            String candidate,
            Set<String> validItems) {

        if (candidate == null || candidate.trim().isEmpty()) {
            return "";
        }

        String cleaned = candidate.trim();

        for (String valid : validItems) {
            if (valid.equalsIgnoreCase(cleaned)) {
                return valid;
            }
        }

        return "";
    }

    private JSONArray filterItemArray(
            JSONArray original,
            Set<String> validItems) throws Exception {

        JSONArray filtered = new JSONArray();

        if (original == null) {
            return filtered;
        }

        for (int i = 0; i < original.length(); i++) {
            String candidate = original.optString(i, "");

            String verified = findExactItem(
                    candidate,
                    validItems
            );

            if (!verified.isEmpty()) {
                filtered.put(verified);
            }
        }

        return filtered;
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
        cleaned = cleaned.replace("```JSON", "");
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

    private String normalizeAnalysis(
            JSONObject source,
            Set<String> validItems) {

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

            JSONArray threats =
                    source.optJSONArray("top_threats");

            result.put(
                    "top_threats",
                    threats != null
                            ? threats
                            : new JSONArray()
            );

            JSONObject originalBuild =
                    source.optJSONObject("recommended_build");

            JSONObject build = new JSONObject();

            JSONArray originalCounters =
                    originalBuild != null
                            ? originalBuild.optJSONArray("counter_items")
                            : null;

            String originalDamage =
                    originalBuild != null
                            ? originalBuild.optString("damage_items", "")
                            : "";

            String reasoning =
                    originalBuild != null
                            ? originalBuild.optString("reasoning", "")
                            : "";

            JSONArray verifiedCounters =
                    filterItemArray(
                            originalCounters,
                            validItems
                    );

            String verifiedDamage =
                    findExactItem(
                            originalDamage,
                            validItems
                    );

            build.put("counter_items", verifiedCounters);
            build.put("damage_items", verifiedDamage);
            build.put("reasoning", reasoning);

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

            try {
                JSONObject safe = new JSONObject();

                safe.put(
                        "player_status",
                        source.optJSONObject("player_status") != null
                                ? source.optJSONObject("player_status")
                                : new JSONObject()
                );

                safe.put("top_threats", new JSONArray());

                JSONObject build = new JSONObject();
                build.put("counter_items", new JSONArray());
                build.put("damage_items", "");
                build.put("reasoning", "");

                safe.put("recommended_build", build);
                safe.put(
                        "teamfight_strategy",
                        "Unable to normalize analysis."
                );

                return safe.toString();

            } catch (Exception ignored) {
                return "{}";
            }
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

        String error = getErrorMessage(t).toLowerCase(Locale.ROOT);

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
