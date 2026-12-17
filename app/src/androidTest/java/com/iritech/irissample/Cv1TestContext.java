package com.iritech.irissample;

import android.content.Context;
import android.content.ContextWrapper;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;

/** All test storage is under one dedicated cache directory, including the singleton's context. */
final class Cv1TestContext extends ContextWrapper {
    private final File root;
    Cv1TestContext(Context base) {
        super(base);
        root = new File(base.getCacheDir(), "cv1-instrumentation");
        root.mkdirs();
    }
    @Override public Context getApplicationContext() { return this; }
    @Override public android.content.SharedPreferences getSharedPreferences(String name, int mode) {
        return super.getSharedPreferences("cv1_instrumentation_" + name, mode);
    }
    @Override public File getDatabasePath(String name) {
        // SQLiteOpenHelper may supply an absolute path for the audit database.
        return new File(getFilesDir(), new File(name).getName());
    }
    @Override public File getFilesDir() { File dir = new File(root, "files"); dir.mkdirs(); return dir; }
    @Override public File getCacheDir() { return root; }
    @Override public File getExternalFilesDir(String type) {
        File dir = new File(root, type == null ? "external" : "external/" + type);
        dir.mkdirs(); return dir;
    }
    @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode, SQLiteDatabase.CursorFactory factory) {
        return SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name), factory);
    }
    @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode, SQLiteDatabase.CursorFactory factory,
                                                        DatabaseErrorHandler handler) {
        return SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).getPath(), factory, handler);
    }
    @Override public boolean deleteDatabase(String name) { return SQLiteDatabase.deleteDatabase(getDatabasePath(name)); }
}
