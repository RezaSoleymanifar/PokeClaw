// Copyright 2026 Reza Soleymanifar. Licensed under the Apache License, Version 2.0.

package io.agents.pokeclaw.service;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Looper;
import android.util.Log;

/**
 * Where the phone is (Reza 2026-12-05: "every time you read something from my phone, also read the GPS location").
 * Writes each meaningful move into NotificationBuffer's locations table, which the box pulls every minute with the
 * notifications. Two feeds: fused at balanced power, one fix a minute whether moving or still (Reza 2026-12-05:
 * collect everything, dense; standing still is data too), and the passive provider, which costs nothing and catches
 * every fix other apps (Maps navigation) already ask for. Every fix is stored.
 * Runs inside the notification listener's process, which Android keeps alive. Needs fine and background location,
 * granted from the box with pm grant.
 */
public final class LocationLog implements LocationListener {
    private static final String TAG = "LocationLog";
    private static LocationLog instance;
    private final Context ctx;

    private LocationLog(Context c) { ctx = c; }

    /** Start once; cheap to call again (each notification calls it, so a later permission grant takes effect). */
    public static synchronized void start(Context c) {
        if (instance != null) return;
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        try {
            LocationManager lm = c.getSystemService(LocationManager.class);
            LocationLog l = new LocationLog(c.getApplicationContext());
            if (lm.hasProvider(LocationManager.FUSED_PROVIDER))
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, 60_000L, 0f, l, Looper.getMainLooper());
            else if (lm.hasProvider(LocationManager.NETWORK_PROVIDER))
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 60_000L, 0f, l, Looper.getMainLooper());
            lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 0L, 0f, l, Looper.getMainLooper());
            for (String p : new String[]{LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                try { Location last = lm.getLastKnownLocation(p); if (last != null) l.onLocationChanged(last); } catch (Exception ignored) { }
            }
            instance = l;
            Log.i(TAG, "location log started");
        } catch (Exception e) { Log.w(TAG, "location log failed to start", e); }
    }

    @Override public void onLocationChanged(Location loc) {
        try { NotificationBuffer.get(ctx).addLocation(loc); } catch (Exception e) { Log.w(TAG, "store failed", e); }
    }

    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }
}
