package com.iritech.irissample;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.iritech.irissample.database.face.FaceDatabase;
import java.io.File;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class StudentRetentionMigrationRobolectricTest {
    private static final String[] LEGACY_BUSINESS_DDL = {
        "CREATE TABLE admin(admin_id TEXT PRIMARY KEY,email TEXT UNIQUE NOT NULL,password TEXT NOT NULL,full_name TEXT NOT NULL,date_of_birth TEXT,phone TEXT,gender TEXT,photo_path TEXT,description TEXT,role TEXT NOT NULL DEFAULT 'ADMIN',admin_code TEXT,reset_token TEXT,expire_at INTEGER,is_first_login INTEGER DEFAULT 1,has_iris INTEGER DEFAULT 0)",
        "CREATE TABLE subjects(subject_id TEXT PRIMARY KEY,subject_name TEXT NOT NULL,time_slot TEXT,created_by TEXT,instructor_id TEXT,subject_status TEXT NOT NULL DEFAULT 'UNASSIGNED',created_at TEXT,semester_start_date TEXT,semester_end_date TEXT,FOREIGN KEY(created_by) REFERENCES admin(admin_id) ON DELETE SET NULL,FOREIGN KEY(instructor_id) REFERENCES admin(admin_id) ON DELETE SET NULL)",
        "CREATE TABLE enrollments(student_id TEXT,subject_id TEXT,enrollment_status TEXT,PRIMARY KEY(student_id,subject_id),FOREIGN KEY(student_id) REFERENCES students(student_id),FOREIGN KEY(subject_id) REFERENCES subjects(subject_id))",
        "CREATE TABLE checkin_history(checkin_id INTEGER PRIMARY KEY AUTOINCREMENT,student_id TEXT,subject_id TEXT,checkin_time TEXT,checkin_date TEXT,FOREIGN KEY(student_id) REFERENCES students(student_id),FOREIGN KEY(subject_id) REFERENCES subjects(subject_id))",
        "CREATE TABLE email_recipients(email_id INTEGER PRIMARY KEY AUTOINCREMENT,subject_id TEXT NOT NULL,email_address TEXT NOT NULL,recipient_name TEXT,added_date TEXT,UNIQUE(subject_id,email_address),FOREIGN KEY(subject_id) REFERENCES subjects(subject_id) ON DELETE CASCADE)"
    };

    @After public void cleanup() {
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void version20UpgradePreservesLegacyRowsWithoutGeneratingChanges() throws Exception {
        verifyLegacyUpgrade(20);
    }

    @Test public void version21UpgradeBackfillsSyncAndOpensWithRoom() throws Exception {
        verifyLegacyUpgrade(21);
    }

    @Test public void version22UpgradePreservesPendingSyncAndReplacesOldTrigger() throws Exception {
        verifyLegacyUpgrade(22);
    }

    @Test public void version23UpgradePreservesNullablePasswordAndSyncIdentity() throws Exception {
        verifyLegacyUpgrade(23);
    }

    @Test public void mainVersion25Preserves512EmbeddingAndAddsRetention() throws Exception {
        verifyVersion25Upgrade(false);
    }

    @Test public void upgradeVersion25PreservesTombstonesAndAdds512Embedding() throws Exception {
        verifyVersion25Upgrade(true);
    }

    private void verifyVersion25Upgrade(boolean retentionBranch) throws Exception {
        createLegacy(23);
        byte[] original = new byte[]{1, 2, 3, 4};
        try (SQLiteDatabase old = SQLiteDatabase.openDatabase(databaseFile().getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            old.execSQL("ALTER TABLE students ADD COLUMN "
                    + (retentionBranch ? "deleted_at INTEGER" : "embedding_512 BLOB"));
            if (retentionBranch) old.execSQL("UPDATE students SET deleted_at=1234 WHERE student_id='MIGRATE'");
            else old.execSQL("UPDATE students SET embedding_512=? WHERE student_id='MIGRATE'", new Object[]{original});
            old.setVersion(25);
        }
        SQLiteDatabase upgraded = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication()).getWritableDatabase();
        assertEquals(com.iritech.irissample.database.StudentSchema.VERSION, upgraded.getVersion());
        try (Cursor row = upgraded.rawQuery("SELECT deleted_at,embedding_512 FROM students WHERE student_id='MIGRATE'", null)) {
            assertTrue(row.moveToFirst());
            if (retentionBranch) { assertEquals(1234, row.getLong(0)); assertTrue(row.isNull(1)); }
            else { assertTrue(row.isNull(0)); assertArrayEquals(original, row.getBlob(1)); }
        }
        assertEquals(1, scalar(upgraded, "SELECT COUNT(*) FROM enrollments"));
        assertEquals(1, scalar(upgraded, "SELECT COUNT(*) FROM checkin_history"));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            assertEquals("Original", worker.submit(() -> FaceDatabase.getInstance(RuntimeEnvironment.getApplication())
                    .studentDao().getById("MIGRATE").fullName).get(30, TimeUnit.SECONDS));
        } finally { worker.shutdownNow(); }
    }

    @Test public void invalidLegacyPrimaryKeyRollsBackWithoutDroppingOriginalRows() {
        createLegacy(20);
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(databaseFile().getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            db.execSQL("INSERT INTO students(student_id,full_name) VALUES(NULL,'Invalid synthetic row')");
        }
        assertThrows(android.database.sqlite.SQLiteException.class,
                () -> DatabaseHelper.getInstance(RuntimeEnvironment.getApplication()).getWritableDatabase());
        DatabaseHelper.resetInstance();
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(databaseFile().getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
            assertEquals(20, db.getVersion());
            assertEquals(2, scalar(db, "SELECT COUNT(*) FROM students"));
            assertEquals(1, scalar(db, "SELECT COUNT(*) FROM enrollments"));
            assertEquals(1, scalar(db, "SELECT COUNT(*) FROM checkin_history"));
            try (Cursor columns = db.rawQuery("PRAGMA table_info(students)", null)) {
                assertEquals(6, columns.getCount());
            }
        }
    }

    private File databaseFile() {
        return RuntimeEnvironment.getApplication().getDatabasePath("attendance.db");
    }

    /** Real old table shapes, not a current database with a lower user_version. */
    private void createLegacy(int version) {
        cleanup();
        databaseFile().getParentFile().mkdirs();
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(databaseFile(), null)) {
            for (String ddl : LEGACY_BUSINESS_DDL) {
                db.execSQL(version >= 23 ? ddl.replace("password TEXT NOT NULL", "password TEXT") : ddl);
            }
            db.execSQL("CREATE TABLE students(student_id TEXT " + (version == 20 ? "" : "NOT NULL ")
                    + "PRIMARY KEY,full_name TEXT,email TEXT,phone TEXT,photo_path TEXT,checkin_password TEXT"
                    + (version >= 21 ? ",embedding BLOB" : "") + ")");
            db.execSQL("INSERT INTO admin(admin_id,email,password,full_name,role) VALUES('A','migration@example.invalid','synthetic-placeholder','Migration QA','SUPER_ADMIN')");
            db.execSQL("INSERT INTO students(student_id,full_name,email,phone) VALUES('MIGRATE','Original','student@example.invalid','synthetic-contact')");
            db.execSQL("INSERT INTO subjects(subject_id,subject_name,created_by,instructor_id) VALUES('M','Migration','A','A')");
            db.execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('MIGRATE','M','Enrolled')");
            db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES('MIGRATE','M','27/11/2026','07:00')");
            db.execSQL("INSERT INTO email_recipients(subject_id,email_address) VALUES('M','recipient@example.invalid')");
            if (version >= 22) {
                for (String table : new String[]{"admin", "subjects", "students", "enrollments", "checkin_history", "email_recipients"}) {
                    db.execSQL("ALTER TABLE " + table + " ADD COLUMN uuid TEXT");
                    db.execSQL("ALTER TABLE " + table + " ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0");
                    db.execSQL("UPDATE " + table + " SET uuid='legacy-" + table + "',updated_at=4102444800000");
                }
                db.execSQL("CREATE TABLE sync_state(id INTEGER PRIMARY KEY,is_suppressed INTEGER NOT NULL DEFAULT 0)");
                db.execSQL("INSERT INTO sync_state VALUES(1,0)");
                db.execSQL("CREATE TABLE sync_meta(meta_key TEXT PRIMARY KEY,meta_value TEXT)");
                db.execSQL("INSERT INTO sync_meta VALUES('last_seq','123'),('device_id','synthetic-legacy-device')");
                db.execSQL("CREATE TABLE sync_outbox(change_id INTEGER PRIMARY KEY AUTOINCREMENT,uuid TEXT NOT NULL,table_name TEXT NOT NULL,operation TEXT NOT NULL,payload TEXT,updated_at INTEGER NOT NULL,status TEXT NOT NULL DEFAULT 'PENDING',retry_count INTEGER NOT NULL DEFAULT 0,next_retry_at INTEGER NOT NULL DEFAULT 0,last_error TEXT)");
                db.execSQL("INSERT INTO sync_outbox(change_id,uuid,table_name,operation,payload,updated_at,retry_count,next_retry_at,last_error) VALUES(17,'legacy-students','students','UPDATE','{}',4102444800000,2,123456,'synthetic-retry')");
                db.execSQL("CREATE TRIGGER trg_students_update AFTER UPDATE ON students "
                        + "WHEN (SELECT is_suppressed FROM sync_state WHERE id=1)=0 "
                        + "AND NEW.updated_at IS OLD.updated_at AND NEW.uuid IS OLD.uuid BEGIN "
                        + "UPDATE students SET updated_at=(strftime('%s','now')*1000) WHERE rowid=NEW.rowid; "
                        + "INSERT INTO sync_outbox(uuid,table_name,operation,updated_at) "
                        + "VALUES(NEW.uuid,'students','UPDATE',strftime('%s','now')*1000); END");
            }
            if (version >= 21) {
                db.execSQL("CREATE TABLE room_master_table(id INTEGER PRIMARY KEY,identity_hash TEXT)");
                db.execSQL("INSERT INTO room_master_table VALUES(42,'old-synthetic-schema')");
            }
            if (version >= 23) db.execSQL("UPDATE admin SET password=NULL");
            db.setVersion(version);
        }
    }

    private void verifyLegacyUpgrade(int version) throws Exception {
        createLegacy(version);
        DatabaseHelper helper = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        SQLiteDatabase db = helper.getWritableDatabase();
        assertEquals(com.iritech.irissample.database.StudentSchema.VERSION, db.getVersion());
        assertEquals(1, scalar(db, "SELECT COUNT(*) FROM subjects WHERE created_by='A' AND instructor_id='A'"));
        assertEquals(1, scalar(db, "SELECT COUNT(*) FROM enrollments WHERE student_id='MIGRATE' AND subject_id='M'"));
        assertEquals(1, scalar(db, "SELECT COUNT(*) FROM checkin_history WHERE student_id='MIGRATE' AND subject_id='M'"));
        for (String table : new String[]{"admin", "subjects", "students", "enrollments", "checkin_history", "email_recipients"}) {
            assertEquals(table, 1, scalar(db, "SELECT COUNT(*) FROM " + table));
            assertEquals(table, 0, scalar(db, "SELECT COUNT(*) FROM " + table + " WHERE uuid IS NULL OR uuid=''") );
        }
        assertEquals(version >= 22 ? 123 : 0, helper.getLastSeq());
        assertEquals(0, scalar(db, "SELECT is_suppressed FROM sync_state WHERE id=1"));
        assertEquals(version >= 22 ? 1 : 0, scalar(db, "SELECT COUNT(*) FROM sync_outbox"));
        try (Cursor row = db.rawQuery("SELECT full_name,email,phone,deleted_at FROM students WHERE student_id='MIGRATE'", null)) {
            assertTrue(row.moveToFirst());
            assertEquals("Original", row.getString(0));
            assertEquals("student@example.invalid", row.getString(1));
            assertEquals("synthetic-contact", row.getString(2));
            assertTrue(row.isNull(3));
        }
        if (version >= 22) {
            try (Cursor row = db.rawQuery("SELECT uuid,updated_at FROM students", null)) {
                assertTrue(row.moveToFirst());
                assertEquals("legacy-students", row.getString(0));
                assertEquals(4102444800000L, row.getLong(1));
            }
            try (Cursor row = db.rawQuery("SELECT change_id,uuid,payload,retry_count,next_retry_at,last_error,password_changed FROM sync_outbox", null)) {
                assertTrue(row.moveToFirst());
                assertEquals(17, row.getInt(0)); assertEquals("legacy-students", row.getString(1));
                assertEquals("{}", row.getString(2)); assertEquals(2, row.getInt(3));
                assertEquals(123456, row.getLong(4)); assertEquals("synthetic-retry", row.getString(5));
                assertEquals(0, row.getInt(6));
            }
            db.execSQL("UPDATE students SET full_name='Updated' WHERE student_id='MIGRATE'");
            assertTrue(scalar(db, "SELECT updated_at FROM students") > 4102444800000L);
            assertEquals(2, scalar(db, "SELECT COUNT(*) FROM sync_outbox"));
        }
        if (version >= 23) assertEquals(1, scalar(db, "SELECT COUNT(*) FROM admin WHERE password IS NULL"));
        try (Cursor violations = db.rawQuery("PRAGMA foreign_key_check", null)) { assertFalse(violations.moveToFirst()); }
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            assertEquals(version >= 22 ? "Updated" : "Original", worker.submit(() ->
                    FaceDatabase.getInstance(RuntimeEnvironment.getApplication()).studentDao().getById("MIGRATE").fullName)
                    .get(30, TimeUnit.SECONDS));
        } finally { worker.shutdownNow(); }
    }

    private static long scalar(SQLiteDatabase db, String sql) {
        try (Cursor row = db.rawQuery(sql, null)) { assertTrue(row.moveToFirst()); return row.getLong(0); }
    }
    @Test public void version24UpgradePreservesProfileHistoryUuidAndOutbox() throws Exception {
        cleanup();
        DatabaseHelper helper = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        SQLiteDatabase db = helper.getWritableDatabase();
        db.execSQL("INSERT INTO students(student_id,full_name) VALUES('MIGRATE','Original')");
        db.execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('M','Migration')");
        db.execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('MIGRATE','M')");
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES('MIGRATE','M','27/11/2026','07:00')");
        // Build the exact v24 student table in this synthetic fixture only.
        db.execSQL("PRAGMA foreign_keys=OFF");
        db.execSQL("CREATE TABLE students_v24(student_id TEXT NOT NULL PRIMARY KEY,full_name TEXT,email TEXT,phone TEXT,photo_path TEXT,checkin_password TEXT,embedding BLOB,uuid TEXT,updated_at INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("INSERT INTO students_v24 SELECT student_id,full_name,email,phone,photo_path,checkin_password,embedding,uuid,updated_at FROM students");
        db.execSQL("DROP TABLE students");
        db.execSQL("ALTER TABLE students_v24 RENAME TO students");
        db.setVersion(24);
        String uuid;
        int pending;
        try (Cursor c = db.rawQuery("SELECT uuid FROM students", null)) { assertTrue(c.moveToFirst()); uuid = c.getString(0); }
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM sync_outbox", null)) { assertTrue(c.moveToFirst()); pending = c.getInt(0); }
        DatabaseHelper.resetInstance();
        File backup = File.createTempFile("schema24-qa-", ".enc", RuntimeEnvironment.getApplication().getCacheDir());
        assertTrue(EncryptionHelper.encryptFile(RuntimeEnvironment.getApplication().getDatabasePath("attendance.db"), backup, "synthetic-backup-only"));
        try {
            db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication()).getReadableDatabase();
            assertEquals(com.iritech.irissample.database.StudentSchema.VERSION, db.getVersion());
            try (Cursor c = db.rawQuery("SELECT uuid,full_name,deleted_at FROM students", null)) {
                assertTrue(c.moveToFirst()); assertEquals(uuid, c.getString(0)); assertEquals("Original", c.getString(1)); assertTrue(c.isNull(2));
            }
            for (String table : new String[]{"checkin_history", "enrollments"}) {
                try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM " + table, null)) { assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)); }
            }
            try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM sync_outbox", null)) { assertTrue(c.moveToFirst()); assertEquals(pending, c.getInt(0)); }
            ExecutorService worker = Executors.newSingleThreadExecutor();
            try {
                assertEquals("Original", worker.submit(() -> FaceDatabase.getInstance(RuntimeEnvironment.getApplication()).studentDao().getById("MIGRATE").fullName).get(30, TimeUnit.SECONDS));
            } finally { worker.shutdownNow(); }
        } finally { backup.delete(); }
    }
}
