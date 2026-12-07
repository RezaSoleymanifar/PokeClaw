package io.agents.pokeclaw.service;

import android.content.Context;

import io.agents.pokeclaw.utils.XLog;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Push signal to a box (Reza 2026-12-05): after each new notification lands in the buffer (texts and calls arrive as
 * notifications), ring the box's doorbell so it pulls the phone at once instead of on its next poll. The ring carries
 * no data: the box reads this app's buffer by its bookmark, as always.
 *
 * Off unless set: the box URL is a setting, the file files/doorbell_url (one line; the box writes it with run-as, see
 * the box's notes/phone.md), read on every ring so a change takes effect at once. The host lookup has a 2 s limit, so
 * a ring never hangs when the box's network (Tailscale) is down. Rings that pile up while one is in flight fold into one more. A failed ring is dropped: the box's
 * one-minute poll is the safety net, and the box's own freshness alarm covers a feed that stops.
 */
final class Doorbell {
    private static final String TAG = "Doorbell";
    static final String URL_FILE = "doorbell_url";
    private static final ExecutorService LOOKUP = Executors.newCachedThreadPool();
    private static final ExecutorService ONE = Executors.newSingleThreadExecutor();
    private static final AtomicBoolean PENDING = new AtomicBoolean(false);

    private Doorbell() {}

    static void ring(Context c) {
        String url = configuredUrl(c);
        if (url.isEmpty()) {
            XLog.d(TAG, "doorbell off: no box URL set");
            return;
        }
        if (PENDING.getAndSet(true)) {
            XLog.d(TAG, "ring folded into the one already queued");
            return;
        }
        XLog.d(TAG, "ring queued");
        ONE.execute(() -> send(url));
    }

    private static void send(String url) {
        PENDING.set(false);                           // items after this point queue another ring
        HttpURLConnection h = null;
        try {
            URL u = new URL(url);
            Future<InetAddress> f = LOOKUP.submit(() -> InetAddress.getByName(u.getHost()));
            try {
                f.get(2, TimeUnit.SECONDS);
            } catch (Exception e) {
                f.cancel(true);
                XLog.w(TAG, "ring skipped: cannot reach " + u.getHost() + " (the box polls anyway): " + e);
                return;
            }
            h = (HttpURLConnection) u.openConnection();
            h.setRequestMethod("POST");
            h.setConnectTimeout(3000);
            h.setReadTimeout(3000);
            h.setDoOutput(true);
            h.getOutputStream().close();
            int code = h.getResponseCode();
            if (code == 204) {
                XLog.i(TAG, "rang the box");
            } else {
                XLog.w(TAG, "box answered " + code);
            }
        } catch (Exception e) {
            XLog.w(TAG, "ring failed (the box polls anyway): " + e);
        } finally {
            if (h != null) {
                h.disconnect();
            }
        }
    }

    private static String configuredUrl(Context c) {
        try {
            File f = new File(c.getFilesDir(), URL_FILE);
            return f.exists() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim() : "";
        } catch (Exception e) {
            XLog.w(TAG, "could not read the doorbell URL: " + e);
            return "";
        }
    }
}
