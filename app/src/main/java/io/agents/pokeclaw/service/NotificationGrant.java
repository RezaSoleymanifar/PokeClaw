// Copyright 2026 Reza Soleymanifar. Licensed under the Apache License, Version 2.0.

package io.agents.pokeclaw.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;

import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.agents.pokeclaw.utils.XLog;
import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/**
 * Every app may post notifications (Reza 2026-12-07): the notification buffer only sees what apps post, so a new app
 * gets its notification permission the moment it is installed, before it can ask (no "Allow notifications?" prompt
 * to refuse). A full sweep also runs whenever Shizuku comes up (after a reboot) and when the listener connects, so
 * anything installed or refused meanwhile is caught. The grant runs `pm grant` through Shizuku (shell rights); the
 * allow list in NotificationBuffer still decides what stays on screen.
 */
public final class NotificationGrant {
    private static final String TAG = "NotificationGrant";
    static final String PERM = "android.permission.POST_NOTIFICATIONS";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static boolean started;

    private NotificationGrant() {}

    /** Idempotent: hooks the install broadcast and the Shizuku binder once, then sweeps. */
    public static synchronized void start(Context c) {
        Context app = c.getApplicationContext();
        if (!started) {
            started = true;
            IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
            f.addDataScheme("package");
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent i) {
                    Uri d = i.getData();
                    if (d != null) {
                        WORKER.execute(() -> grantIfOff(app, d.getSchemeSpecificPart()));
                    }
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            } else {
                app.registerReceiver(r, f);
            }
            Shizuku.addBinderReceivedListenerSticky(() -> WORKER.execute(() -> sweep(app)));
        }
        WORKER.execute(() -> sweep(app));
    }

    /** Grant every installed non-system app that asks for the permission and lacks it. */
    static void sweep(Context app) {
        if (!shellReady()) {
            return;
        }
        int granted = 0;
        for (PackageInfo p : app.getPackageManager().getInstalledPackages(PackageManager.GET_PERMISSIONS)) {
            ApplicationInfo a = p.applicationInfo;
            boolean asks = a != null && (a.flags & ApplicationInfo.FLAG_SYSTEM) == 0 && p.requestedPermissions != null
                    && Arrays.asList(p.requestedPermissions).contains(PERM);
            if (asks && grantIfOff(app, p.packageName)) {
                granted++;
            }
        }
        XLog.i(TAG, "sweep done, granted " + granted);
    }

    /** True when it granted. Quiet no-op when already granted or Shizuku is not up yet (the next sweep catches it). */
    static boolean grantIfOff(Context app, String pkg) {
        if (pkg == null || app.getPackageManager().checkPermission(PERM, pkg) == PackageManager.PERMISSION_GRANTED
                || !shellReady()) {
            return false;
        }
        try {
            IShizukuService shell = IShizukuService.Stub.asInterface(Shizuku.getBinder());
            IRemoteProcess proc = shell.newProcess(new String[]{"pm", "grant", pkg, PERM}, null, null);
            int rc = proc.waitFor();
            proc.destroy();
            XLog.i(TAG, "grant " + pkg + " rc=" + rc);
            return rc == 0;
        } catch (Exception e) {
            XLog.w(TAG, "grant " + pkg + " failed: " + e);
            return false;
        }
    }

    private static boolean shellReady() {
        try {
            if (!Shizuku.pingBinder()) {
                return false;
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                return true;
            }
            XLog.w(TAG, "Shizuku has not authorized PokeClaw");
            return false;
        } catch (Exception e) {
            return false;
        }
    }
}
