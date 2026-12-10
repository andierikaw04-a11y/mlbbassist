
package com.asus.mlbbassist;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.ByteBuffer;

public class MlbbOverlayService extends Service {

    private WindowManager windowManager;
    private View overlayView;
    private View expandedView;
    private View layoutHeader;

    private View layoutThreats;
    private View layoutBuild;
    private View layoutStrategy;

    private ImageView btnFloating;
    private ImageView btnClose;

    private TextView tvHeroInfo;
    private TextView tvThreats;
    private TextView tvBuildItems;
    private TextView tvBuildReason;
    private TextView tvStrategy;
    private TextView tvStatusOverlay;

    private Button btnAnalyze;
    private ProgressBar progressBar;

    private MediaProjectionManager mediaProjectionManager;
    private MediaProjection mediaProjection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;

    private int screenWidth;
    private int screenHeight;
    private int screenDensity;

    private GeminiHelper geminiHelper;
    private GroqHelper groqHelper;
    private KeyManager keyManager;

    private HandlerThread imageThread;
    private Handler imageHandler;

    private int mResultCode = -1;
    private Intent mResultData;

    private MediaProjection.Callback mediaProjectionCallback;

    private volatile boolean isCaptureRequested = false;
    private boolean isAnalyzing = false;

    private static final String CHANNEL_ID =
            "OverlayServiceChannel";

    public static boolean isServiceRunning = false;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();

        isServiceRunning = true;

        createNotificationChannel();
        startForeground(1, createNotification());

        windowManager =
                (WindowManager) getSystemService(WINDOW_SERVICE);

        keyManager = new KeyManager(this);

        geminiHelper = new GeminiHelper(keyManager);
        groqHelper = new GroqHelper(keyManager);

        imageThread = new HandlerThread("ImageListener");
        imageThread.start();

        imageHandler = new Handler(imageThread.getLooper());

        mediaProjectionCallback =
                new MediaProjection.Callback() {

                    @Override
                    public void onStop() {
                        super.onStop();

                        if (mediaProjection != null) {
                            mediaProjection.unregisterCallback(
                                    mediaProjectionCallback
                            );

                            mediaProjection = null;
                            virtualDisplay = null;
                        }
                    }
                };

        DisplayMetrics metrics =
                getResources().getDisplayMetrics();

        screenWidth = metrics.widthPixels;
        screenHeight = metrics.heightPixels;
        screenDensity = metrics.densityDpi;

        setupOverlay();
    }

    // ==========================================
    // NOTIFICATION
    // ==========================================

    private void createNotificationChannel() {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {

            NotificationChannel serviceChannel =
                    new NotificationChannel(
                            CHANNEL_ID,
                            "Overlay Service Channel",
                            NotificationManager.IMPORTANCE_DEFAULT
                    );

            NotificationManager manager =
                    getSystemService(NotificationManager.class);

            manager.createNotificationChannel(serviceChannel);
        }
    }

    private Notification createNotification() {

        Intent notificationIntent =
                new Intent(this, MainActivity.class);

        PendingIntent pendingIntent =
                PendingIntent.getActivity(
                        this,
                        0,
                        notificationIntent,
                        PendingIntent.FLAG_IMMUTABLE
                );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("MLBB Assist Overlay")
                .setContentText("Tap overlay to analyze")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentIntent(pendingIntent)
                .build();
    }

    // ==========================================
    // OVERLAY UI
    // ==========================================

    private void setupOverlay() {

        android.view.ContextThemeWrapper contextThemeWrapper =
                new android.view.ContextThemeWrapper(
                        this,
                        R.style.Theme_MlbbAssist
                );

        overlayView =
                LayoutInflater.from(contextThemeWrapper)
                        .inflate(R.layout.overlay_layout, null);

        btnFloating =
                overlayView.findViewById(R.id.btnFloating);

        expandedView =
                overlayView.findViewById(R.id.layoutExpanded);

        layoutHeader =
                overlayView.findViewById(R.id.layoutHeader);

        tvStatusOverlay =
                overlayView.findViewById(R.id.tvStatusOverlay);

        tvHeroInfo =
                overlayView.findViewById(R.id.tvHeroInfo);

        layoutThreats =
                overlayView.findViewById(R.id.layoutThreats);

        tvThreats =
                overlayView.findViewById(R.id.tvThreats);

        layoutBuild =
                overlayView.findViewById(R.id.layoutBuild);

        tvBuildItems =
                overlayView.findViewById(R.id.tvBuildItems);

        tvBuildReason =
                overlayView.findViewById(R.id.tvBuildReason);

        layoutStrategy =
                overlayView.findViewById(R.id.layoutStrategy);

        tvStrategy =
                overlayView.findViewById(R.id.tvStrategy);

        btnClose =
                overlayView.findViewById(R.id.btnClose);

        btnAnalyze =
                overlayView.findViewById(R.id.btnAnalyze);

        progressBar =
                overlayView.findViewById(R.id.progressBar);

        WindowManager.LayoutParams params =
                new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                                : WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                        PixelFormat.TRANSLUCENT
                );

        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 0;
        params.y = 100;

        View.OnTouchListener dragListener =
                new View.OnTouchListener() {

                    private int initialX;
                    private int initialY;

                    private float initialTouchX;
                    private float initialTouchY;

                    @Override
                    public boolean onTouch(
                            View v,
                            MotionEvent event
                    ) {

                        switch (event.getAction()) {

                            case MotionEvent.ACTION_DOWN:

                                initialX = params.x;
                                initialY = params.y;

                                initialTouchX = event.getRawX();
                                initialTouchY = event.getRawY();

                                return true;

                            case MotionEvent.ACTION_MOVE:

                                params.x = initialX +
                                        (int) (
                                                event.getRawX()
                                                        - initialTouchX
                                        );

                                params.y = initialY +
                                        (int) (
                                                event.getRawY()
                                                        - initialTouchY
                                        );

                                windowManager.updateViewLayout(
                                        overlayView,
                                        params
                                );

                                return true;

                            case MotionEvent.ACTION_UP:

                                if (v == btnFloating) {

                                    int Xdiff =
                                            (int) (
                                                    event.getRawX()
                                                            - initialTouchX
                                            );

                                    int Ydiff =
                                            (int) (
                                                    event.getRawY()
                                                            - initialTouchY
                                            );

                                    if (Math.abs(Xdiff) < 10
                                            && Math.abs(Ydiff) < 10) {

                                        toggleView();
                                    }
                                }

                                return true;
                        }

                        return false;
                    }
                };

        btnFloating.setOnTouchListener(dragListener);
        layoutHeader.setOnTouchListener(dragListener);

        btnClose.setOnClickListener(v -> {

            expandedView.setVisibility(View.GONE);
            btnFloating.setVisibility(View.VISIBLE);
        });

        windowManager.addView(overlayView, params);

        btnAnalyze.setOnClickListener(v -> startAnalysis());
    }

    private void toggleView() {

        if (expandedView.getVisibility() == View.VISIBLE) {

            expandedView.setVisibility(View.GONE);
            btnFloating.setVisibility(View.VISIBLE);

        } else {

            expandedView.setVisibility(View.VISIBLE);
            btnFloating.setVisibility(View.GONE);
        }
    }

    // ==========================================
    // START SERVICE
    // ==========================================

    @Override
    public int onStartCommand(
            Intent intent,
            int flags,
            int startId
    ) {

        if (intent != null) {

            int resultCode =
                    intent.getIntExtra("RESULT_CODE", 0);

            Intent data =
                    intent.getParcelableExtra("DATA");

            if (resultCode == -1 && data != null) {

                mResultCode = resultCode;
                mResultData = data;

                mediaProjectionManager =
                        (MediaProjectionManager)
                                getSystemService(
                                        MEDIA_PROJECTION_SERVICE
                                );

                mediaProjection =
                        mediaProjectionManager.getMediaProjection(
                                mResultCode,
                                mResultData
                        );

                mediaProjection.registerCallback(
                        mediaProjectionCallback,
                        null
                );

                createVirtualDisplay();

                new Handler(Looper.getMainLooper()).post(
                        () -> Toast.makeText(
                                this,
                                "Overlay Service Ready",
                                Toast.LENGTH_SHORT
                        ).show()
                );

            } else {

                new Handler(Looper.getMainLooper()).post(
                        () -> Toast.makeText(
                                this,
                                "Overlay Error: Missing Permissions",
                                Toast.LENGTH_LONG
                        ).show()
                );
            }
        }

        return START_NOT_STICKY;
    }

    // ==========================================
    // SCREEN CAPTURE
    // ==========================================

    private void createVirtualDisplay() {

        if (imageReader != null) {
            imageReader.close();
        }

        imageReader = ImageReader.newInstance(
                screenWidth,
                screenHeight,
                PixelFormat.RGBA_8888,
                2
        );

        imageReader.setOnImageAvailableListener(
                reader -> {

                    Image image = null;

                    try {

                        image = reader.acquireLatestImage();

                        if (image != null) {

                            if (isCaptureRequested) {

                                processImage(image);
                                isCaptureRequested = false;

                            } else {

                                image.close();
                            }
                        }

                    } catch (Exception e) {

                        if (image != null) {
                            image.close();
                        }

                        e.printStackTrace();
                    }
                },
                imageHandler
        );

        if (virtualDisplay == null) {

            virtualDisplay =
                    mediaProjection.createVirtualDisplay(
                            "ScreenCapture",
                            screenWidth,
                            screenHeight,
                            screenDensity,
                            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                            imageReader.getSurface(),
                            null,
                            null
                    );

        } else {

            virtualDisplay.resize(
                    screenWidth,
                    screenHeight,
                    screenDensity
            );

            virtualDisplay.setSurface(
                    imageReader.getSurface()
            );
        }
    }

    // ==========================================
    // PROCESS SCREENSHOT
    // ==========================================

    private void processImage(Image image) {

        new Handler(Looper.getMainLooper()).post(() -> {

            if (overlayView != null) {
                overlayView.setVisibility(View.VISIBLE);
            }
        });

        try {

            Image.Plane[] planes = image.getPlanes();

            ByteBuffer buffer = planes[0].getBuffer();

            int pixelStride = planes[0].getPixelStride();
            int rowStride = planes[0].getRowStride();

            int rowPadding =
                    rowStride - pixelStride * screenWidth;

            Bitmap bitmap = Bitmap.createBitmap(
                    screenWidth + rowPadding / pixelStride,
                    screenHeight,
                    Bitmap.Config.ARGB_8888
            );

            bitmap.copyPixelsFromBuffer(buffer);

            image.close();

            int marginX = (int) (screenWidth * 0.10f);
            int marginBottom = (int) (screenHeight * 0.10f);

            int startX = marginX;
            int startY = 0;

            int cropWidth = screenWidth - (marginX * 2);
            int cropHeight = screenHeight - marginBottom;

            Bitmap cleanBitmap = Bitmap.createBitmap(
                    bitmap,
                    startX,
                    startY,
                    cropWidth,
                    cropHeight
            );

            bitmap.recycle();

            saveDebugBitmap(cleanBitmap);

            new Handler(Looper.getMainLooper()).post(
                    () -> analyzeWithGemini(cleanBitmap)
            );

        } catch (Exception e) {

            e.printStackTrace();

            if (image != null) {
                image.close();
            }

            new Handler(Looper.getMainLooper()).post(() -> {

                if (overlayView != null) {
                    overlayView.setVisibility(View.VISIBLE);
                }

                tvStatusOverlay.setText("Error");
                tvHeroInfo.setText("Image processing failed.");
                tvStrategy.setText("-");

                progressBar.setVisibility(View.GONE);
                btnAnalyze.setEnabled(true);

                isAnalyzing = false;
            });
        }
    }

    // ==========================================
    // DEBUG SCREENSHOT
    // ==========================================

    private void saveDebugBitmap(Bitmap bitmap) {

        try {

            java.io.File directory =
                    getExternalFilesDir(
                            android.os.Environment.DIRECTORY_PICTURES
                    );

            if (directory == null) {
                return;
            }

            java.io.File file =
                    new java.io.File(
                            directory,
                            "mlbb_debug.png"
                    );

            java.io.FileOutputStream fos =
                    new java.io.FileOutputStream(file);

            bitmap.compress(
                    Bitmap.CompressFormat.PNG,
                    100,
                    fos
            );

            fos.close();

            android.util.Log.i(
                    "MLBBDebug",
                    "Saved debug image: " + file.getAbsolutePath()
            );

        } catch (Exception e) {

            e.printStackTrace();
        }
    }

    // ==========================================
    // START ANALYSIS
    // ==========================================

    private void startAnalysis() {

        if (isAnalyzing) {
            return;
        }

        if (mediaProjection == null || virtualDisplay == null) {

            tvStatusOverlay.setText("Error");

            tvHeroInfo.setText(
                    "Screen capture service not ready. Restart app."
            );

            return;
        }

        isAnalyzing = true;

        tvStatusOverlay.setText("Capturing...");
        tvHeroInfo.setText("Analyzing screen...");

        layoutThreats.setVisibility(View.GONE);
        layoutBuild.setVisibility(View.GONE);
        layoutStrategy.setVisibility(View.GONE);

        progressBar.setVisibility(View.VISIBLE);
        btnAnalyze.setEnabled(false);

        overlayView.setVisibility(View.GONE);

        new Handler(Looper.getMainLooper()).postDelayed(
                () -> {

                    createVirtualDisplay();

                    isCaptureRequested = true;

                    new Handler(Looper.getMainLooper()).postDelayed(
                            () -> {

                                if (isCaptureRequested) {

                                    isCaptureRequested = false;

                                    if (overlayView != null) {
                                        overlayView.setVisibility(View.VISIBLE);
                                    }

                                    tvStatusOverlay.setText("Error");
                                    tvHeroInfo.setText("Capture timed out.");

                                    progressBar.setVisibility(View.GONE);
                                    btnAnalyze.setEnabled(true);

                                    isAnalyzing = false;
                                }
                            },
                            3000
                    );
                },
                300
        );
    }

    // ==========================================
    // SELECT AI PROVIDER
    // ==========================================

    private void analyzeWithGemini(Bitmap bitmap) {

        String provider = keyManager.getProvider();

        if (provider == null) {
            provider = "Gemini";
        }

        if ("Groq".equalsIgnoreCase(provider)) {

            analyzeWithGroq(bitmap);

        } else {

            analyzeWithGeminiProvider(bitmap);
        }
    }

    // ==========================================
    // GEMINI ANALYSIS
    // ==========================================

    private void analyzeWithGeminiProvider(Bitmap bitmap) {

        String activeKeyIndex =
                String.valueOf(
                        keyManager.getActiveKeyIndex() + 1
                );

        String modelName = keyManager.getModel();

        tvStatusOverlay.setText(
                "Gemini | Key " + activeKeyIndex + " | " + modelName
        );

        geminiHelper.analyzeImage(
                bitmap,
                new GeminiHelper.Callback() {

                    @Override
                    public void onSuccess(
                            String result,
                            long duration
                    ) {

                        new Handler(Looper.getMainLooper()).post(() -> {

                            tvStatusOverlay.setText(
                                    "Gemini Ready (" + duration + "ms)"
                            );

                            handleAnalysisResult(result);

                            progressBar.setVisibility(View.GONE);
                            btnAnalyze.setEnabled(true);

                            isAnalyzing = false;

                            if (bitmap != null && !bitmap.isRecycled()) {
                                bitmap.recycle();
                            }
                        });
                    }

                    @Override
                    public void onError(
                            String error,
                            boolean isRateLimit
                    ) {

                        new Handler(Looper.getMainLooper()).post(() -> {

                            showAnalysisError(
                                    "Gemini",
                                    error,
                                    isRateLimit
                            );

                            if (bitmap != null && !bitmap.isRecycled()) {
                                bitmap.recycle();
                            }
                        });
                    }
                }
        );
    }

    // ==========================================
    // GROQ ANALYSIS
    // ==========================================

    private void analyzeWithGroq(Bitmap bitmap) {

        tvStatusOverlay.setText("Groq | Analyzing...");

        groqHelper.analyzeImage(
                bitmap,
                new GroqHelper.Callback() {

                    @Override
                    public void onSuccess(
                            String result,
                            long duration
                    ) {

                        new Handler(Looper.getMainLooper()).post(() -> {

                            tvStatusOverlay.setText(
                                    "Groq Ready (" + duration + "ms)"
                            );

                            handleAnalysisResult(result);

                            progressBar.setVisibility(View.GONE);
                            btnAnalyze.setEnabled(true);

                            isAnalyzing = false;

                            if (bitmap != null && !bitmap.isRecycled()) {
                                bitmap.recycle();
                            }
                        });
                    }

                    @Override
                    public void onError(
                            String error,
                            boolean isRateLimit
                    ) {

                        new Handler(Looper.getMainLooper()).post(() -> {

                            showAnalysisError(
                                    "Groq",
                                    error,
                                    isRateLimit
                            );

                            if (bitmap != null && !bitmap.isRecycled()) {
                                bitmap.recycle();
                            }
                        });
                    }
                }
        );
    }

    // ==========================================
    // SHARED RESULT HANDLER
    // ==========================================

    private void handleAnalysisResult(String result) {

        if (result == null) {
            showAnalysisError(
                    "AI",
                    "Empty response",
                    false
            );
            return;
        }

        if (result.trim().contains("INVALID_IMAGE")) {

            tvHeroInfo.setText("Invalid Image");

            layoutStrategy.setVisibility(View.VISIBLE);

            tvStrategy.setText(
                    "Please open the MLBB Scoreboard to analyze!"
            );

            layoutThreats.setVisibility(View.GONE);
            layoutBuild.setVisibility(View.GONE);

        } else {

            parseAndDisplayResult(result);
        }
    }

    // ==========================================
    // SHARED ERROR HANDLER
    // ==========================================

    private void showAnalysisError(
            String provider,
            String error,
            boolean isRateLimit
    ) {

        tvStatusOverlay.setText(provider + " Error");

        layoutStrategy.setVisibility(View.VISIBLE);

        tvStrategy.setText(
                "Error: " + error +
                        (isRateLimit ? " (Rate Limit)" : "")
        );

        tvHeroInfo.setText("Analysis Failed");

        progressBar.setVisibility(View.GONE);
        btnAnalyze.setEnabled(true);

        isAnalyzing = false;
    }

    // ==========================================
    // PARSE AND DISPLAY AI RESULT
    // SUPPORT GEMINI + GROQ
    // ==========================================

    private void parseAndDisplayResult(String jsonString) {

        try {

            String cleanJson = jsonString.trim();

            cleanJson = cleanJson
                    .replace("```json", "")
                    .replace("```JSON", "")
                    .replace("```", "")
                    .trim();

            int start = cleanJson.indexOf('{');
            int end = cleanJson.lastIndexOf('}');

            if (start >= 0 && end > start) {
                cleanJson = cleanJson.substring(start, end + 1);
            }

            JSONObject json = new JSONObject(cleanJson);

            // ==================================
            // 1. PLAYER STATUS
            // ==================================

            JSONObject playerStatus =
                    json.optJSONObject("player_status");

            if (playerStatus != null) {

                String hero =
                        playerStatus.optString(
                                "hero_name",
                                playerStatus.optString(
                                        "hero",
                                        "Unknown"
                                )
                        );

                String kda =
                        playerStatus.optString(
                                "kda",
                                "-/-/-"
                        );

                String gold =
                        playerStatus.optString("gold", "");

                String level =
                        playerStatus.optString("level", "");

                String analysis =
                        playerStatus.optString("analysis", "");

                StringBuilder heroText =
                        new StringBuilder();

                heroText.append("Hero: ").append(hero);
                heroText.append(" | KDA: ").append(kda);

                if (!gold.isEmpty()) {
                    heroText.append(" | Gold: ").append(gold);
                }

                if (!level.isEmpty()) {
                    heroText.append(" | Level: ").append(level);
                }

                if (!analysis.isEmpty()) {
                    heroText.append("\n").append(analysis);
                }

                tvHeroInfo.setText(heroText.toString());
            }

            // ==================================
            // 2. TOP THREATS
            // ==================================

            layoutThreats.setVisibility(View.VISIBLE);

            JSONArray threats =
                    json.optJSONArray("top_threats");

            StringBuilder threatList =
                    new StringBuilder();

            if (threats != null) {

                for (int i = 0; i < threats.length(); i++) {

                    Object threat = threats.opt(i);

                    if (i > 0) {
                        threatList.append("\n");
                    }

                    if (threat instanceof JSONObject) {

                        JSONObject threatObject =
                                (JSONObject) threat;

                        String hero =
                                threatObject.optString(
                                        "hero",
                                        "Unknown"
                                );

                        String reason =
                                threatObject.optString(
                                        "reason",
                                        ""
                                );

                        String counter =
                                threatObject.optString(
                                        "counter_item",
                                        ""
                                );

                        threatList.append(hero);

                        if (!reason.isEmpty()) {
                            threatList.append(": ").append(reason);
                        }

                        if (!counter.isEmpty()) {
                            threatList.append(
                                    " | Counter: "
                            ).append(counter);
                        }

                    } else {

                        threatList.append(String.valueOf(threat));
                    }
                }
            }

            tvThreats.setText(
                    threatList.length() > 0
                            ? threatList.toString()
                            : "No threats detected."
            );

            // ==================================
            // 3. RECOMMENDED BUILD
            // ==================================

            layoutBuild.setVisibility(View.VISIBLE);

            Object buildObj =
                    json.opt("recommended_build");

            JSONObject build = null;

            if (buildObj instanceof JSONObject) {

                build = (JSONObject) buildObj;

            } else if (buildObj instanceof String) {

                try {
                    build = new JSONObject((String) buildObj);
                } catch (JSONException e) {
                    android.util.Log.e(
                            "MLBBDebug",
                            "Failed to parse build string",
                            e
                    );
                }
            }

            StringBuilder fullBuildText =
                    new StringBuilder();

            StringBuilder reasonText =
                    new StringBuilder();

            if (build != null) {

                // Gemini counter_items

                JSONArray counterItems =
                        build.optJSONArray("counter_items");

                if (counterItems != null
                        && counterItems.length() > 0) {

                    fullBuildText.append("Counter: ");

                    for (int i = 0; i < counterItems.length(); i++) {

                        if (i > 0) {
                            fullBuildText.append(", ");
                        }

                        fullBuildText.append(
                                counterItems.optString(i)
                        );
                    }
                }

                // Gemini damage_items

                String damageItem =
                        build.optString("damage_items", "");

                if (!damageItem.isEmpty()) {

                    if (fullBuildText.length() > 0) {
                        fullBuildText.append("\n");
                    }

                    fullBuildText.append("Damage: ")
                            .append(damageItem);
                }

                // Groq items

                JSONArray items =
                        build.optJSONArray("items");

                if (items != null && items.length() > 0) {

                    if (fullBuildText.length() > 0) {
                        fullBuildText.append("\n");
                    }

                    fullBuildText.append("Recommended Build: ");

                    for (int i = 0; i < items.length(); i++) {

                        Object item = items.opt(i);

                        if (i > 0) {
                            fullBuildText.append("\n");
                        }

                        if (item instanceof JSONObject) {

                            JSONObject itemObject =
                                    (JSONObject) item;

                            fullBuildText.append("• ")
                                    .append(
                                            itemObject.optString(
                                                    "name",
                                                    "Unknown Item"
                                            )
                                    );

                            String itemReason =
                                    itemObject.optString(
                                            "reason",
                                            ""
                                    );

                            if (!itemReason.isEmpty()) {

                                reasonText.append(
                                        itemObject.optString(
                                                "name",
                                                "Item"
                                        )
                                ).append(": ")
                                        .append(itemReason)
                                        .append("\n");
                            }

                        } else {

                            fullBuildText.append("• ")
                                    .append(String.valueOf(item));
                        }
                    }
                }

                // Gemini reasoning

                String reasoning =
                        build.optString("reasoning", "");

                if (!reasoning.isEmpty()) {

                    if (reasonText.length() > 0) {
                        reasonText.append("\n");
                    }

                    reasonText.append(reasoning);
                }
            }

            tvBuildItems.setText(
                    fullBuildText.length() > 0
                            ? fullBuildText.toString()
                            : "No build recommendation."
            );

            tvBuildReason.setText(
                    reasonText.length() > 0
                            ? reasonText.toString().trim()
                            : "No additional item explanation."
            );

            // ==================================
            // 4. TEAMFIGHT STRATEGY
            // ==================================

            layoutStrategy.setVisibility(View.VISIBLE);

            tvStrategy.setText(
                    json.optString(
                            "teamfight_strategy",
                            "No strategy provided."
                    )
            );

        } catch (JSONException e) {

            e.printStackTrace();

            String errorMsg =
                    "Error parsing AI response.\nRaw: " + jsonString;

            if (errorMsg.length() > 200) {
                errorMsg =
                        errorMsg.substring(0, 200) + "...";
            }

            layoutStrategy.setVisibility(View.VISIBLE);
            tvStrategy.setText(errorMsg);
        }
    }

    // ==========================================
    // DESTROY SERVICE
    // ==========================================

    @Override
    public void onDestroy() {

        super.onDestroy();

        isServiceRunning = false;
        isAnalyzing = false;
        isCaptureRequested = false;

        if (overlayView != null && windowManager != null) {

            try {
                windowManager.removeView(overlayView);
            } catch (Exception e) {
                e.printStackTrace();
            }

            overlayView = null;
        }

        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }

        if (imageReader != null) {
            imageReader.close();
            imageReader = null;
        }

        if (mediaProjection != null) {

            try {
                mediaProjection.unregisterCallback(
                        mediaProjectionCallback
                );

                mediaProjection.stop();

            } catch (Exception e) {
                e.printStackTrace();
            }

            mediaProjection = null;
        }

        if (imageThread != null) {
            imageThread.quitSafely();
            imageThread = null;
        }
    }
}
