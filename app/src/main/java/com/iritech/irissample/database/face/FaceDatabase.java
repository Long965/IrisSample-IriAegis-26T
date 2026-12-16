package com.iritech.irissample.database.face;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.iritech.irissample.DatabaseHelper;
import com.iritech.irissample.database.StudentDao;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.StudentSchema;

@Database(entities = {StudentEntity.class, FaceEmbeddingEntity.class},
        version = StudentSchema.VERSION, exportSchema = true)
@TypeConverters({FaceEmbeddingConverter.class})
public abstract class FaceDatabase extends RoomDatabase {

    public static final String DATABASE_NAME = "attendance.db";
    private static volatile FaceDatabase INSTANCE;
    private Context appContext;

    public Context context() { return appContext; }

    public static final Migration MIGRATION_24_25 = new Migration(24, 25) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE students ADD COLUMN embedding_512 BLOB");
        }
    };
    public static final Migration MIGRATION_25_26 = new Migration(25, 26) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE students ADD COLUMN embedding_512_source_sha TEXT");
        }
    };

    public abstract FaceEmbeddingDao faceEmbeddingDao();
    public abstract StudentDao studentDao();

    public static FaceDatabase getInstance(Context context) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (INSTANCE == null) {
                synchronized (FaceDatabase.class) {
                    if (INSTANCE == null) {
                        // Bootstrap/upgrade legacy business tables before Room validates its two tables.
                        // Both APIs use the same physical database; there is no student mirror to drift.
                        try (DatabaseHelper legacy = new DatabaseHelper(context.getApplicationContext())) {
                            legacy.getWritableDatabase();
                        }
                        FaceDatabase created = Room.databaseBuilder(
                                context.getApplicationContext(),
                                FaceDatabase.class,
                                DATABASE_NAME
                        ).setJournalMode(JournalMode.TRUNCATE)
                                .addCallback(new Callback() {
                                    @Override public void onOpen(SupportSQLiteDatabase db) {
                                        db.execSQL("PRAGMA foreign_keys = ON");
                                    }
                                }).build();
                        created.appContext = context.getApplicationContext();
                        INSTANCE = created;
                    }
                }
            }
            return INSTANCE;
        }
    }

    /** Backup/restore must release the Room connection before replacing attendance.db. */
    public static void closeInstance() {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (INSTANCE != null) INSTANCE.close();
            INSTANCE = null;
            FaceRepository.resetInstance();
        }
    }
}
