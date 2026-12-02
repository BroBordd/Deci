package com.brotherboard.deci;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

public class MainActivity extends Activity {

    private EditText etDivisor;
    private TextView tvPercent;
    private TextView tvCurrentNow;
    private TextView tvMah;
    private TextView tvCounter;
    private Button btnApply;
    private ProgressBar pbMain;
    private TextView tvWatts;
    private TextView tvVoltage;
    private TextView tvTemp;

    private Button btnToggle;
    private LinearLayout llNote;
    private TextView tvNote;

    private boolean applied = false;

    private Handler uiHandler = new Handler();
    private Runnable uiTicker = new Runnable() {
        @Override
        public void run() {
            updateCurrentLabel();
            uiHandler.postDelayed(this, 500); // Fast 500ms for smooth progress bar updates
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                    new String[]{"android.permission.POST_NOTIFICATIONS"},
                    1001);
            }
        }
        
        getWindow().requestFeature(Window.FEATURE_NO_TITLE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // create notification channel
        NotificationChannel channel = new NotificationChannel(
            "channel_id", "Deci", NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);

        // calibrate divisor
        BatteryService.loadDivisor(this);

        // battery optimization
        Intent batteryIntent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
        batteryIntent.setData(Uri.parse("package:" + getPackageName()));
        startActivity(batteryIntent);

        // bind views
        etDivisor    = findViewById(R.id.et_divisor);
        btnApply     = findViewById(R.id.btn_apply);
        pbMain       = findViewById(R.id.pb_main);
        tvPercent    = findViewById(R.id.tv_percent);
        tvCurrentNow = findViewById(R.id.tv_current_now);
        tvMah        = findViewById(R.id.tv_mah);
        tvCounter    = findViewById(R.id.tv_counter);
        tvWatts      = findViewById(R.id.tv_watts);
        tvVoltage    = findViewById(R.id.tv_voltage);
        tvTemp       = findViewById(R.id.tv_temp);

        btnToggle    = findViewById(R.id.btn_toggle);
        llNote       = findViewById(R.id.ll_note);
        tvNote       = findViewById(R.id.tv_note);

        etDivisor.setHint(formatDivisor(BatteryService.DIVISOR));
        SharedPreferences prefs = getSharedPreferences("deci_prefs", MODE_PRIVATE);
        float manual = prefs.getFloat("manual_divisor", -1f);
        if (manual != -1f) {
            etDivisor.setText(formatDivisor(manual));
            setApplied(true);
        }

        updateCurrentLabel();

        findViewById(R.id.btn_calibrate).setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    float divisor = calibrate();
                    etDivisor.setText(formatDivisor(divisor));
                    updateCurrentLabel();
                }
            });

        btnApply.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        String input = etDivisor.getText().toString().trim();
                        SharedPreferences prefs = getSharedPreferences("deci_prefs", MODE_PRIVATE);

                        if (input.isEmpty()) {
                            // Revert mapping to dynamically automatic tracking & calibrations
                            prefs.edit().remove("manual_divisor").apply();
                            BatteryService.loadDivisor(MainActivity.this);
                            etDivisor.setHint(formatDivisor(BatteryService.DIVISOR));
                            setApplied(false);
                        } else {
                            // Set direct constraint override
                            float divisor = Float.parseFloat(input);
                            prefs.edit().putFloat("manual_divisor", divisor).apply();
                            BatteryService.DIVISOR = divisor;
                            setApplied(true);
                        }

                        // Resync exact math strictly to new divisor state context
                        BatteryService.lastCharge = -1;
                        BatteryService.integral_since_tick = 0.0;
                        BatteryService.learned_ratio = -1.0;
                        BatteryService.lastTickTime = SystemClock.elapsedRealtime();

                        updateCurrentLabel();
                    } catch (NumberFormatException e) {
                        etDivisor.setError("Invalid");
                    }
                }
            });

        etDivisor.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
                public void onTextChanged(CharSequence s, int st, int b, int c) {
                    if (applied) setApplied(false);
                }
                public void afterTextChanged(Editable s) {}
            });

        btnToggle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (BatteryService.isServiceRunning && BatteryService.isTracking) {
                        Intent stopIntent = new Intent(MainActivity.this, BatteryService.class);
                        stopIntent.setAction("STOP");
                        startService(stopIntent);
                    } else {
                        Intent startIntent = new Intent(MainActivity.this, BatteryService.class);
                        startIntent.setAction("START");
                        startForegroundService(startIntent);
                    }
                    updateCurrentLabel();
                }
            });
    }

    @Override
    protected void onResume() {
        super.onResume();
        uiHandler.post(uiTicker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiHandler.removeCallbacks(uiTicker);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Service idle (stopped) and app closed/backgrounded: kill it, no need to use the notification.
        if (BatteryService.isServiceRunning && !BatteryService.isTracking) {
            try {
                Intent exitIntent = new Intent(this, BatteryService.class);
                exitIntent.setAction("EXIT");
                startService(exitIntent);
            } catch (IllegalStateException e) {}
        }
    }

    private void setApplied(boolean state) {
        applied = state;
        if (state) {
            btnApply.setBackgroundTintList(ColorStateList.valueOf(Color.WHITE));
            btnApply.setTextColor(Color.BLACK);
        } else {
            btnApply.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#222222")));
            btnApply.setTextColor(Color.WHITE);
        }
    }

    private float calibrate() {
        SharedPreferences prefs = getSharedPreferences("deci_prefs", MODE_PRIVATE);
        float autoDivisor = prefs.getFloat("auto_divisor", -1f);
        if (autoDivisor != -1f) return autoDivisor;

        BatteryManager bm = getSystemService(BatteryManager.class);
        int charge = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
        int pct = (int) bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);

        if (pct == 100) return charge / 100f;

        if (pct > 0) {
            float base = (float) charge / pct;
            float magnitude = (float) Math.pow(10, Math.floor(Math.log10(base)));
            float fallback = Math.round(base / magnitude) * magnitude;
            if (fallback > 0) return fallback;
        }
        return 20000f;
    }

    private String formatDivisor(float d) {
        if (d == (int) d) return String.valueOf((int) d);
        return String.valueOf(d);
    }

    private void updateNoteUI() {
        SharedPreferences prefs = getSharedPreferences("deci_prefs", MODE_PRIVATE);
        float auto = prefs.getFloat("auto_divisor", -1f);

        if (BatteryService.isServiceRunning && BatteryService.isTracking && BatteryService.isIndeterminate) {
            llNote.setVisibility(View.VISIBLE);
            tvNote.setText("Waiting for a 0.1% change. This shouldn't take long.");
        } else if (auto != -1f) {
            llNote.setVisibility(View.VISIBLE);
            tvNote.setText("Your divisor may be: " + formatDivisor(auto));
        } else {
            llNote.setVisibility(View.GONE);
        }
    }

    private void updateCurrentLabel() {
        // Toggle Button Style
        if (BatteryService.isTracking) {
            btnToggle.setText("STOP");
            btnToggle.setBackgroundTintList(ColorStateList.valueOf(Color.parseColor("#333333")));
            btnToggle.setTextColor(Color.WHITE);
        } else {
            btnToggle.setText("START");
            btnToggle.setBackgroundTintList(ColorStateList.valueOf(Color.WHITE));
            btnToggle.setTextColor(Color.BLACK);
        }

        updateNoteUI();

        BatteryManager bm = getSystemService(BatteryManager.class);
        int charge = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
        boolean live = BatteryService.isTracking && BatteryService.isServiceRunning;

        // Values readable straight from Android: shown whether or not the service runs
        int currentNow;
        float voltageV;
        float tempC;
        if (live) {
            // Grab values directly from Service to ensure exact sync
            currentNow = BatteryService.cachedCurrentNow;
            voltageV = BatteryService.cachedVoltageMv / 1000f;
            tempC = BatteryService.cachedTempC;
        } else {
            currentNow = BatteryUtils.readCurrentMa(this);
            Intent bi = BatteryUtils.getBatteryIntent(this);
            voltageV = bi != null ? bi.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f : 0f;
            tempC = bi != null ? bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 250) / 10f : 25f;
        }
        String sign = currentNow >= 0 ? "+" : "";
        float watts = voltageV * Math.abs(currentNow) / 1000f;

        tvCurrentNow.setText(sign + currentNow + " mA");
        tvWatts.setText(String.format("%.2f W", watts));
        tvVoltage.setText(String.format("%.3f V", voltageV));
        tvTemp.setText(String.format("%.1f °C", tempC));
        tvCounter.setText(String.valueOf(charge));

        if (!live) {
            // Only the service-dependent values stay "--"
            tvPercent.setText("--.--%");
            tvMah.setText("-- mAh");

            pbMain.setVisibility(View.INVISIBLE);
            pbMain.setIndeterminate(false);
            pbMain.setProgress(0);
            return;
        }

        String mahStr = BatteryService.displayedMah > 0
            ? String.format("%.0f mAh", BatteryService.displayedMah)
            : "-- mAh";

        // Append the '?' conditionally to text UI as requested
        String pctStr = BatteryService.getPercentString() + (BatteryService.isIndeterminate ? "%?" : "%");
        tvPercent.setText(pctStr);
        tvMah.setText(mahStr);

        pbMain.setVisibility(View.VISIBLE);
        pbMain.setIndeterminate(BatteryService.isIndeterminate);
        if (!BatteryService.isIndeterminate) {
            pbMain.setMax(BatteryService.progressMax);
            pbMain.setProgress(Math.max(0, Math.min(BatteryService.progressMax, BatteryService.progressNow)));
        }
    }
}
