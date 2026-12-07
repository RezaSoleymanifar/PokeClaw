// Copyright 2026 Reza Soleymanifar. Licensed under the Apache License, Version 2.0.

package io.agents.pokeclaw.service;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.HashSet;
import java.util.Set;

/**
 * Ephemeral store of every notification the phone shows (Reza 2026-12-04). Android keeps no readable history of
 * notifications, so this is the phone-side store the box polls and pulls, exactly like Android's own texts and
 * call log (push-poll-pull, see ~/box/CLAUDE.md). Rows older than 30 days are deleted; the box keeps the history.
 *
 * Also holds the allow list: only notifications from these apps stay on the phone's screen; every other one is
 * captured here, then cleared from the screen. An empty allow list clears nothing (safe default).
 * Read and written from the box through NotificationBufferProvider.
 */
public final class NotificationBuffer extends SQLiteOpenHelper {
    static final long KEEP_MS = 30L * 24 * 3600 * 1000;
    private static NotificationBuffer instance;
    private volatile Set<String> allowCache;

    public static synchronized NotificationBuffer get(Context c) {
        if (instance == null) instance = new NotificationBuffer(c.getApplicationContext());
        return instance;
    }

    private final Context app;

    private NotificationBuffer(Context c) { super(c, "notification_buffer.db", null, 2); app = c; }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notifications (_id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT, pkg TEXT, app TEXT, "
                + "title TEXT, text TEXT, big_text TEXT, sub_text TEXT, category TEXT, channel TEXT, posted INTEGER, "
                + "captured INTEGER, shown INTEGER)");
        db.execSQL("CREATE INDEX notifications_key ON notifications(key)");
        db.execSQL("CREATE TABLE allow (pkg TEXT PRIMARY KEY)");
        createLocations(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) { if (o < 2) createLocations(db); }

    /** Where the phone was (LocationLog): every fix, dense (Reza 2026-12-05); the box pulls it with the notifications. */
    private static void createLocations(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS locations (_id INTEGER PRIMARY KEY AUTOINCREMENT, time INTEGER, lat REAL, "
                + "lon REAL, accuracy REAL, speed REAL, provider TEXT, captured INTEGER)");
    }

    /** Store every fix. Only an exact repeat (same time and provider, delivered twice) is skipped. */
    public synchronized long addLocation(android.location.Location l) {
        if (l == null) return -1;
        SQLiteDatabase db = getWritableDatabase();
        try (Cursor c = db.rawQuery("SELECT time, provider FROM locations ORDER BY _id DESC LIMIT 1", null)) {
            if (c.moveToFirst() && l.getTime() == c.getLong(0) && String.valueOf(l.getProvider()).equals(c.getString(1))) return -1;
        }
        ContentValues v = new ContentValues();
        v.put("time", l.getTime()); v.put("lat", l.getLatitude()); v.put("lon", l.getLongitude());
        v.put("accuracy", l.hasAccuracy() ? l.getAccuracy() : null); v.put("speed", l.hasSpeed() ? l.getSpeed() : null);
        v.put("provider", l.getProvider()); v.put("captured", System.currentTimeMillis());
        db.delete("locations", "captured < ?", new String[]{String.valueOf(System.currentTimeMillis() - KEEP_MS)});
        return db.insert("locations", null, v);   // no ring: fixes arrive up to once a second; the box's poll and
                                                  // every memory search already read the newest location
    }

    /** Store one notification unless it repeats the last stored text for the same key (progress updates). */
    public synchronized long add(ContentValues v) {
        SQLiteDatabase db = getWritableDatabase();
        try (Cursor c = db.rawQuery("SELECT title, text, big_text FROM notifications WHERE key=? ORDER BY _id DESC LIMIT 1",
                new String[]{v.getAsString("key")})) {
            if (c.moveToFirst() && eq(c.getString(0), v.getAsString("title")) && eq(c.getString(1), v.getAsString("text"))
                    && eq(c.getString(2), v.getAsString("big_text"))) return -1;
        }
        db.delete("notifications", "captured < ?", new String[]{String.valueOf(System.currentTimeMillis() - KEEP_MS)});
        long id = db.insert("notifications", null, v);
        if (id > 0) {
            Doorbell.ring(app);
        }
        return id;
    }

    public Set<String> allowList() {
        Set<String> s = allowCache;
        if (s != null) return s;
        s = new HashSet<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT pkg FROM allow", null)) {
            while (c.moveToNext()) s.add(c.getString(0));
        }
        allowCache = s;
        return s;
    }

    void invalidateAllow() { allowCache = null; }

    private static boolean eq(String a, String b) { return a == null ? b == null : a.equals(b); }
}
