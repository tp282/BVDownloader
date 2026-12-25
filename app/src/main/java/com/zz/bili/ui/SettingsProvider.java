package com.zz.bili.ui;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import com.zz.bili.core.Prefs;

/**
 * 导出的设置读取入口：B 站进程内的 Hook 通过 ContentResolver.call("getAll") 读取当前设置。
 */
public class SettingsProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        return true;
    }

    private SharedPreferences sp() {
        return getContext().getSharedPreferences(Prefs.SP_NAME, Context.MODE_PRIVATE);
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if ("getAll".equals(method)) {
            SharedPreferences p = sp();
            Bundle b = new Bundle();
            b.putBoolean(Prefs.KEY_ENABLED, p.getBoolean(Prefs.KEY_ENABLED, true));
            b.putBoolean(Prefs.KEY_SHOW_BUTTON, p.getBoolean(Prefs.KEY_SHOW_BUTTON, true));
            return b;
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
                        String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}