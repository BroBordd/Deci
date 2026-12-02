package com.brotherboard.deci;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;

public class BatteryUtils {
    public static double getMah(Context context) {
        Object mPowerProfile;
        double batteryCapacity = 0;
        final String POWER_PROFILE_CLASS = "com.android.internal.os.PowerProfile";
        try {
            mPowerProfile = Class.forName(POWER_PROFILE_CLASS)
                .getConstructor(Context.class)
                .newInstance(context);
            batteryCapacity = (double) Class
                .forName(POWER_PROFILE_CLASS)
                .getMethod("getBatteryCapacity")
                .invoke(mPowerProfile);
        } catch (Exception e) {}
        return batteryCapacity;
    }

    /** Instantaneous current in mA (auto-detects uA vs mA). Needs no service. */
    public static int readCurrentMa(Context context) {
        BatteryManager bm = context.getSystemService(BatteryManager.class);
        int rawCurrent = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        SharedPreferences prefs = context.getSharedPreferences("deci_prefs", Context.MODE_PRIVATE);

        int currentScale = prefs.getInt("current_scale", 0);
        if (currentScale == 0 && rawCurrent != 0) {
            int absRaw = Math.abs(rawCurrent);
            if (absRaw > 20000) {
                currentScale = 1000;
                prefs.edit().putInt("current_scale", currentScale).apply();
            } else if (absRaw < 100) {
                currentScale = 1;
                prefs.edit().putInt("current_scale", currentScale).apply();
            }
        }

        if (currentScale == 1000 || (currentScale == 0 && Math.abs(rawCurrent) > 20000)) {
            return rawCurrent / 1000;
        }
        return rawCurrent;
    }

    /** Sticky battery broadcast; readable without a service. May be null. */
    public static Intent getBatteryIntent(Context context) {
        return context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
    }
}
