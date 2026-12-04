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

    private NotificationBuffer(Context c) { super(c, "notification_buffer.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notifications (_id INTEGER PRIMARY KEY AUTOINCREMENT, key TEXT, pkg TEXT, app TEXT, "
                + "title TEXT, text TEXT, big_text TEXT, sub_text TEXT, category TEXT, channel TEXT, posted INTEGER, "
                + "captured INTEGER, shown INTEGER)");
        db.execSQL("CREATE INDEX notifications_key ON notifications(key)");
        db.execSQL("CREATE TABLE allow (pkg TEXT PRIMARY KEY)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) { }

    /** Store one notification unless it repeats the last stored text for the same key (progress updates). */
    public synchronized long add(ContentValues v) {
        SQLiteDatabase db = getWritableDatabase();
        try (Cursor c = db.rawQuery("SELECT title, text, big_text FROM notifications WHERE key=? ORDER BY _id DESC LIMIT 1",
                new String[]{v.getAsString("key")})) {
            if (c.moveToFirst() && eq(c.getString(0), v.getAsString("title")) && eq(c.getString(1), v.getAsString("text"))
                    && eq(c.getString(2), v.getAsString("big_text"))) return -1;
        }
        db.delete("notifications", "captured < ?", new String[]{String.valueOf(System.currentTimeMillis() - KEEP_MS)});
        return db.insert("notifications", null, v);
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
