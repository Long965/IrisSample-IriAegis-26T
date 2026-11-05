package com.iritech.irissample.database.face;

import android.content.Context;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.TypeConverters;

@Database(entities = {FaceEmbeddingEntity.class}, version = 1, exportSchema = false)
@TypeConverters({FaceEmbeddingConverter.class})
public abstract class FaceDatabase extends RoomDatabase {

    private static final String DATABASE_NAME = "face_biometrics.db";
    private static volatile FaceDatabase INSTANCE;

    public abstract FaceEmbeddingDao faceEmbeddingDao();

    public static FaceDatabase getInstance(Context context) {
        if (INSTANCE == null) {
            synchronized (FaceDatabase.class) {
                if (INSTANCE == null) {
                    INSTANCE = Room.databaseBuilder(
                            context.getApplicationContext(),
                            FaceDatabase.class,
                            DATABASE_NAME
                    ).build();
                }
            }
        }
        return INSTANCE;
    }
}
