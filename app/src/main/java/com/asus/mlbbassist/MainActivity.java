
package com.asus.mlbbassist;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity {

    private static final int REQUEST_OVERLAY_PERMISSION = 1001;
    private static final int REQUEST_NOTIFICATION_PERMISSION = 1002;
    private static final int REQUEST_MEDIA_PROJECTION = 1003;

    private TextInputEditText etUsername;
    private TextInputEditText etKey1, etKey2, etKey3;
    private TextInputEditText etGroqKey;

    private MaterialAutoCompleteTextView spinnerModel;
    private MaterialAutoCompleteTextView spinnerKeySelection;
    private MaterialAutoCompleteTextView spinnerProvider;

    private TextView tvStatus;
    private KeyManager keyManager;

    private android.media.projection.MediaProjectionManager mediaProjectionManager;

    private final String[] models = {
            "gemini-3-flash-preview",
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-2.0-flash",
            "gemini-2.0-flash-exp",
            "gemini-1.5-flash",
            "gemini-1.5-pro"
    };

    private final String[] keys = {
            "Key 1",
            "Key 2",
            "Key 3"
    };

    private final String[] providers = {
            "Gemini",
            "Groq"
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        keyManager = new KeyManager(this);

        etUsername = findViewById(R.id.etUsername);
        etKey1 = findViewById(R.id.etKey1);
        etKey2 = findViewById(R.id.etKey2);
        etKey3 = findViewById(R.id.etKey3);
        etGroqKey = findViewById(R.id.etGroqKey);

        spinnerModel = findViewById(R.id.spinnerModel);
        spinnerKeySelection = findViewById(R.id.spinnerKeySelection);
        spinnerProvider = findViewById(R.id.spinnerProvider);

        tvStatus = findViewById(R.id.tvStatus);

        Button btnTestKeys = findViewById(R.id.btnTestKeys);
        Button btnToggleOverlay = findViewById(R.id.btnStartOverlay);
        Button btnToggleApi = findViewById(R.id.btnToggleApi);

        android.view.View layoutApiConfig =
                findViewById(R.id.layoutApiConfig);

        setupSpinner();
        loadSavedData();

        spinnerProvider.setOnItemClickListener((parent, view, position, id) -> {
            saveData();
            updateProviderVisibility();
            updateStatusLabel();
        });

        spinnerModel.setOnItemClickListener((parent, view, position, id) -> {
            saveData();
        });

        spinnerKeySelection.setOnItemClickListener((parent, view, position, id) -> {
            saveData();
            updateStatusLabel();
        });

        btnTestKeys.setOnClickListener(v -> testKeys());
        btnToggleOverlay.setOnClickListener(v -> toggleOverlay());

        if (BuildConfig.VERSION_NAME != null) {
            TextView tvAppTitle = findViewById(R.id.tvAppTitle);
            tvAppTitle.setText("MLBB Assist AI v" + BuildConfig.VERSION_NAME);
        }

        btnToggleOverlay.setText(
                MlbbOverlayService.isServiceRunning
                        ? "Stop Overlay"
                        : "Start Overlay"
        );

        btnToggleApi.setOnClickListener(v -> {
            if (layoutApiConfig.getVisibility() == android.view.View.VISIBLE) {
                layoutApiConfig.setVisibility(android.view.View.GONE);
                btnToggleApi.setText("Show API Configuration");
            } else {
                layoutApiConfig.setVisibility(android.view.View.VISIBLE);
                btnToggleApi.setText("Hide API Configuration");
            }
        });
    }

    private void setupSpinner() {
        spinnerModel.setAdapter(new ArrayAdapter<>(
                this,
                android.R.layout.simple_dropdown_item_1line,
                models
        ));

        spinnerKeySelection.setAdapter(new ArrayAdapter<>(
                this,
                android.R.layout.simple_dropdown_item_1line,
                keys
        ));

        spinnerProvider.setAdapter(new ArrayAdapter<>(
                this,
                android.R.layout.simple_dropdown_item_1line,
                providers
        ));
    }

    private void loadSavedData() {
        etUsername.setText(keyManager.getUsername());

        etKey1.setText(keyManager.getKey(0));
        etKey2.setText(keyManager.getKey(1));
        etKey3.setText(keyManager.getKey(2));

        etGroqKey.setText(keyManager.getGroqKey());

        String savedModel = keyManager.getModel();

        boolean validModel = false;

        for (String model : models) {
            if (model.equals(savedModel)) {
                validModel = true;
                break;
            }
        }

        if (!validModel) {
            savedModel = "gemini-3-flash-preview";
            keyManager.saveModel(savedModel);
        }

        spinnerModel.setText(savedModel, false);

        int activeIndex = keyManager.getActiveKeyIndex();

        if (activeIndex >= 0 && activeIndex < keys.length) {
            spinnerKeySelection.setText(keys[activeIndex], false);
        } else {
            spinnerKeySelection.setText(keys[0], false);
        }

        String provider = keyManager.getProvider();

        if (!provider.equals("Groq") && !provider.equals("Gemini")) {
            provider = "Gemini";
        }

        spinnerProvider.setText(provider, false);

        updateProviderVisibility();
        updateStatusLabel();
    }

    // Mengatur tampilan berdasarkan provider yang dipilih
    private void updateProviderVisibility() {
        boolean useGroq =
                spinnerProvider.getText().toString().equals("Groq");

        int groqVisibility;
        int geminiVisibility;

        if (useGroq) {
            groqVisibility = android.view.View.VISIBLE;
            geminiVisibility = android.view.View.GONE;
        } else {
            groqVisibility = android.view.View.GONE;
            geminiVisibility = android.view.View.VISIBLE;
        }

        // Konfigurasi Groq
        findViewById(R.id.tvGroqTitle)
                .setVisibility(groqVisibility);

        findViewById(R.id.layoutGroqKey)
                .setVisibility(groqVisibility);

        // Konfigurasi Gemini
        findViewById(R.id.tvGeminiTitle)
                .setVisibility(geminiVisibility);

        findViewById(R.id.layoutKey1)
                .setVisibility(geminiVisibility);

        findViewById(R.id.layoutKey2)
                .setVisibility(geminiVisibility);

        findViewById(R.id.layoutKey3)
                .setVisibility(geminiVisibility);

        findViewById(R.id.tvActiveKeyTitle)
                .setVisibility(geminiVisibility);

        findViewById(R.id.layoutKeySelection)
                .setVisibility(geminiVisibility);

        findViewById(R.id.tvModelTitle)
                .setVisibility(geminiVisibility);

        findViewById(R.id.layoutModel)
                .setVisibility(geminiVisibility);
    }

    private void saveData() {
        keyManager.saveUsername(etUsername.getText().toString());

        keyManager.saveKeys(
                etKey1.getText().toString(),
                etKey2.getText().toString(),
                etKey3.getText().toString()
        );

        keyManager.saveGroqKey(etGroqKey.getText().toString());

        String provider = spinnerProvider.getText().toString();

        if (provider.equals("Gemini") || provider.equals("Groq")) {
            keyManager.saveProvider(provider);
        }

        String model = spinnerModel.getText().toString();

        if (!model.isEmpty()) {
            keyManager.saveModel(model);
        }

        String selectedKey = spinnerKeySelection.getText().toString();

        int index = 0;

        if (selectedKey.equals("Key 2")) {
            index = 1;
        } else if (selectedKey.equals("Key 3")) {
            index = 2;
        }

        keyManager.saveActiveKeyIndex(index);
    }

    private void updateStatusLabel() {
        String provider = keyManager.getProvider();

        if (provider.equals("Groq")) {
            tvStatus.setText(
                    keyManager.isGroqKeySet()
                            ? "Provider: Groq | API Key Saved"
                            : "Provider: Groq | API Key Not Set"
            );
        } else {
            tvStatus.setText(
                    "Provider: Gemini | Active Key: "
                            + (keyManager.getActiveKeyIndex() + 1)
            );
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveData();
    }

    @Override
    protected void onResume() {
        super.onResume();

        Button btnToggleOverlay = findViewById(R.id.btnStartOverlay);

        btnToggleOverlay.setText(
                MlbbOverlayService.isServiceRunning
                        ? "Stop Overlay"
                        : "Start Overlay"
        );
    }

    private void testKeys() {
        saveData();

        String provider = keyManager.getProvider();

        // Tes koneksi Groq
        if (provider.equals("Groq")) {
            if (!keyManager.isGroqKeySet()) {
                tvStatus.setText("Groq API Key belum diisi.");

                Toast.makeText(
                        this,
                        "Please enter Groq API Key",
                        Toast.LENGTH_LONG
                ).show();

                return;
            }

            tvStatus.setText("Connecting to Groq...");

            GroqHelper helper = new GroqHelper(keyManager);

            helper.validateKey(new GroqHelper.Callback() {
                @Override
                public void onSuccess(String result, long duration) {
                    runOnUiThread(() -> {
                        tvStatus.setText(
                                "Groq Connected | " + duration + " ms"
                        );

                        Toast.makeText(
                                MainActivity.this,
                                "Groq connection successful!",
                                Toast.LENGTH_LONG
                        ).show();
                    });
                }

                @Override
                public void onError(String error, boolean isRateLimit) {
                    runOnUiThread(() -> {
                        tvStatus.setText("Groq Failed: " + error);

                        Toast.makeText(
                                MainActivity.this,
                                "Groq Error: " + error,
                                Toast.LENGTH_LONG
                        ).show();
                    });
                }
            });

            return;
        }

        // Tes koneksi Gemini
        if (!keyManager.areKeysSet()) {
            tvStatus.setText("Gemini API Key belum diisi.");

            Toast.makeText(
                    this,
                    "Please enter at least one Gemini API key",
                    Toast.LENGTH_SHORT
            ).show();

            return;
        }

        tvStatus.setText("Validating Gemini API Key...");

        GeminiHelper helper = new GeminiHelper(keyManager);

        helper.validateKey(new GeminiHelper.Callback() {
            @Override
            public void onSuccess(String result, long duration) {
                runOnUiThread(() -> {
                    tvStatus.setText(result);

                    Toast.makeText(
                            MainActivity.this,
                            result,
                            Toast.LENGTH_SHORT
                    ).show();
                });
            }

            @Override
            public void onError(String error, boolean isRateLimit) {
                runOnUiThread(() -> {
                    tvStatus.setText("Validation Failed: " + error);

                    Toast.makeText(
                            MainActivity.this,
                            "Error: " + error,
                            Toast.LENGTH_LONG
                    ).show();
                });
            }
        });
    }

    private void toggleOverlay() {
        saveData();

        if (MlbbOverlayService.isServiceRunning) {
            stopOverlayService();
        } else {
            checkPermissionsAndStart();
        }
    }

    private void stopOverlayService() {
        Intent intent = new Intent(this, MlbbOverlayService.class);

        stopService(intent);

        MlbbOverlayService.isServiceRunning = false;

        Button btnToggleOverlay = findViewById(R.id.btnStartOverlay);
        btnToggleOverlay.setText("Start Overlay");

        Toast.makeText(
                this,
                "Overlay Stopped",
                Toast.LENGTH_SHORT
        ).show();
    }

    private void checkPermissionsAndStart() {
        saveData();

        if (!Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())
            );

            startActivityForResult(
                    intent,
                    REQUEST_OVERLAY_PERMISSION
            );

            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) {

                ActivityCompat.requestPermissions(
                        this,
                        new String[]{
                                android.Manifest.permission.POST_NOTIFICATIONS
                        },
                        REQUEST_NOTIFICATION_PERMISSION
                );

                return;
            }
        }

        requestScreenCapture();
    }

    private void requestScreenCapture() {
        mediaProjectionManager =
                (android.media.projection.MediaProjectionManager)
                        getSystemService(MEDIA_PROJECTION_SERVICE);

        startActivityForResult(
                mediaProjectionManager.createScreenCaptureIntent(),
                REQUEST_MEDIA_PROJECTION
        );
    }

    private void startOverlayService(int resultCode, Intent data) {
        Intent intent = new Intent(this, MlbbOverlayService.class);

        intent.putExtra("RESULT_CODE", resultCode);
        intent.putExtra("DATA", data);

        startForegroundService(intent);

        MlbbOverlayService.isServiceRunning = true;

        Button btnToggleOverlay = findViewById(R.id.btnStartOverlay);
        btnToggleOverlay.setText("Stop Overlay");

        Toast.makeText(
                this,
                "Overlay Started",
                Toast.LENGTH_SHORT
        ).show();
    }

    @Override
    protected void onActivityResult(
            int requestCode,
            int resultCode,
            Intent data
    ) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_OVERLAY_PERMISSION) {
            if (Settings.canDrawOverlays(this)) {
                checkPermissionsAndStart();
            } else {
                Toast.makeText(
                        this,
                        "Overlay permission is required",
                        Toast.LENGTH_SHORT
                ).show();
            }
        } else if (requestCode == REQUEST_MEDIA_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                startOverlayService(resultCode, data);
            } else {
                Toast.makeText(
                        this,
                        "Screen capture permission is required",
                        Toast.LENGTH_SHORT
                ).show();
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode == REQUEST_NOTIFICATION_PERMISSION) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {

                requestScreenCapture();

            } else {
                Toast.makeText(
                        this,
                        "Notification permission is required",
                        Toast.LENGTH_SHORT
                ).show();
            }
        }
    }
}
