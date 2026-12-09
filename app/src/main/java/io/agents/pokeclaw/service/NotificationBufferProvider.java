// Copyright 2026 Reza Soleymanifar. Licensed under the Apache License, Version 2.0.

package io.agents.pokeclaw.service;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.UriMatcher;
import android.database.Cursor;
import android.net.Uri;

/**
 * The box's door to NotificationBuffer (Reza 2026-12-04), used through `content` over bin/phone:
 *   content query  --uri content://io.agents.pokeclaw.buffer/notifications --where "_id>N" --sort _id
 *   content query  --uri content://io.agents.pokeclaw.buffer/allow
 *   content query  --uri content://io.agents.pokeclaw.buffer/locations --where "_id>N" --sort _id   (read only)
 *   content insert --uri content://io.agents.pokeclaw.buffer/allow --bind pkg:s:com.example
 *   content insert --uri content://io.agents.pokeclaw.buffer/allow --bind pkg:s:com.example/some_channel_id   (one channel only)
 *   content delete --uri content://io.agents.pokeclaw.buffer/allow --where "pkg='com.example'"
 * Guarded by android.permission.DUMP (manifest): the shell user (Shizuku) holds it, ordinary apps cannot.
 */
public final class NotificationBufferProvider extends ContentProvider {
    private static final UriMatcher M = new UriMatcher(UriMatcher.NO_MATCH);
    private static final int NOTIFS = 1, ALLOW = 2, LOCS = 3;
    static {
        M.addURI("io.agents.pokeclaw.buffer", "notifications", NOTIFS);
        M.addURI("io.agents.pokeclaw.buffer", "allow", ALLOW);
        M.addURI("io.agents.pokeclaw.buffer", "locations", LOCS);
    }

    @Override public boolean onCreate() { return true; }

    private NotificationBuffer buf() { return NotificationBuffer.get(getContext()); }

    private static String table(Uri u) {
        switch (M.match(u)) {
            case NOTIFS: return "notifications";
            case ALLOW: return "allow";
            case LOCS: return "locations";
            default: throw new IllegalArgumentException("unknown uri " + u);
        }
    }

    @Override public Cursor query(Uri u, String[] proj, String sel, String[] args, String sort) {
        return buf().getReadableDatabase().query(table(u), proj, sel, args, null, null, sort);
    }

    @Override public Uri insert(Uri u, ContentValues v) {
        if (M.match(u) != ALLOW) throw new IllegalArgumentException("only the allow list is writable");
        buf().getWritableDatabase().insertWithOnConflict("allow", null, v, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE);
        buf().invalidateAllow();
        return u;
    }

    @Override public int delete(Uri u, String sel, String[] args) {
        if (M.match(u) != ALLOW) throw new IllegalArgumentException("only the allow list is writable");
        int n = buf().getWritableDatabase().delete("allow", sel, args);
        buf().invalidateAllow();
        return n;
    }

    @Override public int update(Uri u, ContentValues v, String sel, String[] args) { return 0; }

    @Override public String getType(Uri u) { return null; }
}
