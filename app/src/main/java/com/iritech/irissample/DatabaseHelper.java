package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public class DatabaseHelper extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "attendance.db";
    private static final int DATABASE_VERSION = com.iritech.irissample.database.StudentSchema.VERSION;

    // ===================== ĐỒNG BỘ (v21) =====================
    // Theo quy ước sqlite_trigger_contract.md giữa Android Database và Android Sync.
    private static final String TABLE_SYNC_OUTBOX = "sync_outbox"; // hàng đợi thay đổi chờ gửi lên server
    private static final String TABLE_SYNC_STATE = "sync_state";   // cờ chặn trigger (is_suppressed)
    private static final String TABLE_SYNC_META = "sync_meta";     // last_seq, device_id

    /** 6 bảng dữ liệu được đồng bộ với server. */
    // Viết thẳng tên bảng (không dùng TABLE_*) vì các hằng TABLE_* được khai báo phía dưới (tránh lỗi illegal forward reference).
    private static final String[] SYNC_TABLES = {
            "admin", "subjects", "students",
            "enrollments", "checkin_history", "email_recipients"
    };

    /** Biểu thức SQLite sinh UUID v4 ngẫu nhiên. */
    private static final String UUID_SQL =
            "lower(hex(randomblob(4)))||'-'||lower(hex(randomblob(2)))||'-4'||" +
                    "substr(lower(hex(randomblob(2))),2)||'-'||substr('89ab',abs(random())%4+1,1)||" +
                    "substr(lower(hex(randomblob(2))),2)||'-'||lower(hex(randomblob(6)))";

    /** Thời điểm hiện tại, tính bằng mili giây. */
    private static final String NOW_SQL = "(strftime('%s','now')*1000 + CAST(substr(strftime('%f','now'),4,3) AS INTEGER))";

    /** Điều kiện bật trigger: chỉ chạy khi cờ chặn đang tắt (tức không phải đang ghi dữ liệu kéo từ server về). */
    private static final String SYNC_ON =
            "(SELECT is_suppressed FROM sync_state WHERE id=1)=0";

    // Bảng ADMIN
    public static final String TABLE_ADMIN = "admin";
    public static final String COL_ADMIN_ID = "admin_id";
    public static final String COL_ADMIN_EMAIL = "email";
    public static final String COL_ADMIN_PASSWORD = "password";
    public static final String COL_ADMIN_FULL_NAME = "full_name";
    public static final String COL_ADMIN_DOB = "date_of_birth";
    public static final String COL_ADMIN_PHONE = "phone";
    public static final String COL_ADMIN_GENDER = "gender";
    public static final String COL_ADMIN_PHOTO = "photo_path";
    public static final String COL_ADMIN_DESC = "description";
    public static final String COL_ADMIN_ROLE = "role";
    public static final String COL_ADMIN_CODE = "admin_code"; // Mã số giảng viên (chỉ Admin thường)
    public static final String COL_ADMIN_RESET_TOKEN = "reset_token"; // Token reset password
    public static final String COL_ADMIN_EXPIRE_AT = "expire_at"; // Thời gian hết hạn token (milliseconds)
    public static final String COL_ADMIN_IS_FIRST_LOGIN = "is_first_login"; // Cờ đánh dấu lần đăng nhập đầu (cần cập nhật avatar/password)
    public static final String COL_ADMIN_HAS_IRIS = "has_iris"; // Đánh dấu đã ghi danh mống mắt chưa (0 = chưa, 1 = rồi)

    // Bảng SUBJECTS
    public static final String TABLE_SUBJECTS = "subjects";
    public static final String COL_SUBJECT_ID = "subject_id";
    public static final String COL_SUBJECT_NAME = "subject_name";
    public static final String COL_TIME_SLOT = "time_slot";
    public static final String COL_SUBJECT_CREATED_BY = "created_by";
    public static final String COL_SUBJECT_INSTRUCTOR_ID = "instructor_id";
    public static final String COL_SUBJECT_STATUS = "subject_status";
    public static final String COL_SUBJECT_CREATED_AT = "created_at";
    public static final String COL_SUBJECT_SEMESTER_START = "semester_start_date"; // Ngày bắt đầu kì (dd/MM/yyyy)
    public static final String COL_SUBJECT_SEMESTER_END = "semester_end_date";     // Ngày kết thúc kì = bắt đầu + 90 ngày (dd/MM/yyyy)

    public static final String STATUS_UNASSIGNED = "UNASSIGNED";
    public static final String STATUS_ASSIGNED = "ASSIGNED";

    // Bảng STUDENTS
    public static final String TABLE_STUDENTS = "students";
    public static final String COL_STUDENT_ID = "student_id";
    public static final String COL_FULL_NAME = "full_name";
    public static final String COL_PHONE = "phone";
    public static final String COL_EMAIL = "email";
    public static final String COL_PHOTO_PATH = "photo_path";
    public static final String COL_CHECKIN_PASSWORD = "checkin_password";
    public static final String COL_FACE_EMBEDDING = "embedding";
    public static final String COL_FACE_EMBEDDING_512 = "embedding_512";
    public static final String COL_FACE_EMBEDDING_512_SOURCE_SHA = "embedding_512_source_sha";

    // Bảng ENROLLMENTS
    public static final String TABLE_ENROLLMENTS = "enrollments";
    public static final String COL_ENROLLMENT_STATUS = "enrollment_status";

    // Bảng CHECKIN_HISTORY
    public static final String TABLE_CHECKIN_HISTORY = "checkin_history";
    public static final String COL_CHECKIN_ID = "checkin_id";
    public static final String COL_CHECKIN_TIME = "checkin_time";
    public static final String COL_CHECKIN_DATE = "checkin_date"; // Ngày điểm danh để biết điểm danh ngày nào

    // Bảng EMAIL_RECIPIENTS - Lưu danh sách email nhận báo cáo điểm danh (per-subject)
    public static final String TABLE_EMAIL_RECIPIENTS = "email_recipients";
    public static final String COL_EMAIL_ID = "email_id";
    public static final String COL_EMAIL_ADDRESS = "email_address";
    public static final String COL_RECIPIENT_NAME = "recipient_name";
    public static final String COL_ADDED_DATE = "added_date";

    private static final java.util.Map<String, DatabaseHelper> INSTANCES = new java.util.HashMap<>();

    public static DatabaseHelper getInstance(Context context) {
        synchronized (DatabaseWriteLock.class) {
            if (context == null) throw new IllegalArgumentException("Context must not be null");
            Context appContext = context.getApplicationContext();
            java.io.File dbFile = appContext.getDatabasePath(DATABASE_NAME);
            String key = dbFile != null ? dbFile.getAbsolutePath() : DATABASE_NAME;
            synchronized (DatabaseHelper.class) {
                DatabaseHelper existing = INSTANCES.get(key);
                if (existing == null) {
                    existing = new DatabaseHelper(appContext);
                    INSTANCES.put(key, existing);
                }
                return existing;
            }
        }
    }

    public static void resetInstance() {
        synchronized (DatabaseWriteLock.class) {
            synchronized (DatabaseHelper.class) {
                for (DatabaseHelper helper : INSTANCES.values()) {
                    try { helper.close(); } catch (Exception ignored) {}
                }
                INSTANCES.clear();
            }
        }
    }

    private final Context context;

    public DatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
        this.context = context != null ? context.getApplicationContext() : null;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        // TẠO BẢNG ADMIN - Có phân quyền và thông tin đầy đủ
        String CREATE_ADMIN_TABLE = "CREATE TABLE " + TABLE_ADMIN + " (" +
                COL_ADMIN_ID + " TEXT PRIMARY KEY, " +
                COL_ADMIN_EMAIL + " TEXT UNIQUE NOT NULL, " +
                COL_ADMIN_PASSWORD + " TEXT, " +
                COL_ADMIN_FULL_NAME + " TEXT NOT NULL, " +
                COL_ADMIN_DOB + " TEXT, " +
                COL_ADMIN_PHONE + " TEXT, " +
                COL_ADMIN_GENDER + " TEXT, " +
                COL_ADMIN_PHOTO + " TEXT, " +
                COL_ADMIN_DESC + " TEXT, " +
                COL_ADMIN_ROLE + " TEXT NOT NULL DEFAULT 'ADMIN', " +
                COL_ADMIN_CODE + " TEXT, " +
                COL_ADMIN_RESET_TOKEN + " TEXT, " +
                COL_ADMIN_EXPIRE_AT + " INTEGER, " +
                COL_ADMIN_IS_FIRST_LOGIN + " INTEGER DEFAULT 1, " + // 1 = first login, 0 = đã cập nhật
                COL_ADMIN_HAS_IRIS + " INTEGER DEFAULT 0)"; // 0 = chưa ghi danh, 1 = đã ghi danh

        // TẠO BẢNG SUBJECTS - Có instructor_id, subject_status, created_at, semester_start/end
        String CREATE_SUBJECTS_TABLE = "CREATE TABLE " + TABLE_SUBJECTS + " (" +
                COL_SUBJECT_ID + " TEXT PRIMARY KEY, " +
                COL_SUBJECT_NAME + " TEXT NOT NULL, " +
                COL_TIME_SLOT + " TEXT, " +
                COL_SUBJECT_CREATED_BY + " TEXT, " +
                COL_SUBJECT_INSTRUCTOR_ID + " TEXT, " +
                COL_SUBJECT_STATUS + " TEXT NOT NULL DEFAULT 'UNASSIGNED', " +
                COL_SUBJECT_CREATED_AT + " TEXT, " +
                COL_SUBJECT_SEMESTER_START + " TEXT, " +
                COL_SUBJECT_SEMESTER_END + " TEXT, " +
                "FOREIGN KEY(" + COL_SUBJECT_CREATED_BY + ") REFERENCES " +
                TABLE_ADMIN + "(" + COL_ADMIN_ID + ") ON DELETE SET NULL, " +
                "FOREIGN KEY(" + COL_SUBJECT_INSTRUCTOR_ID + ") REFERENCES " +
                TABLE_ADMIN + "(" + COL_ADMIN_ID + ") ON DELETE SET NULL);";

        // TẠO BẢNG STUDENTS
        String CREATE_STUDENTS_TABLE = "CREATE TABLE " + TABLE_STUDENTS + " (" +
                COL_STUDENT_ID + " TEXT PRIMARY KEY, " +
                COL_FULL_NAME + " TEXT, " +
                COL_EMAIL + " TEXT, " +
                COL_PHONE + " TEXT, " +
                COL_PHOTO_PATH + " TEXT, " +
                COL_CHECKIN_PASSWORD + " TEXT);";

        // TẠO BẢNG ENROLLMENTS
        String CREATE_ENROLLMENTS_TABLE = "CREATE TABLE " + TABLE_ENROLLMENTS + " (" +
                COL_STUDENT_ID + " TEXT, " +
                COL_SUBJECT_ID + " TEXT, " +
                COL_ENROLLMENT_STATUS + " TEXT, " +
                "PRIMARY KEY (" + COL_STUDENT_ID + ", " + COL_SUBJECT_ID + "), " +
                "FOREIGN KEY(" + COL_STUDENT_ID + ") REFERENCES " + TABLE_STUDENTS + "(" + COL_STUDENT_ID + "), " +
                "FOREIGN KEY(" + COL_SUBJECT_ID + ") REFERENCES " + TABLE_SUBJECTS + "(" + COL_SUBJECT_ID + "));";

        // TẠO BẢNG CHECKIN_HISTORY
        String CREATE_CHECKIN_HISTORY_TABLE = "CREATE TABLE " + TABLE_CHECKIN_HISTORY + " (" +
                COL_CHECKIN_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                COL_STUDENT_ID + " TEXT, " +
                COL_SUBJECT_ID + " TEXT, " +
                COL_CHECKIN_TIME + " TEXT, " +
                COL_CHECKIN_DATE + " TEXT, " +
                "FOREIGN KEY(" + COL_STUDENT_ID + ") REFERENCES " + TABLE_STUDENTS + "(" + COL_STUDENT_ID + "), " +
                "FOREIGN KEY(" + COL_SUBJECT_ID + ") REFERENCES " + TABLE_SUBJECTS + "(" + COL_SUBJECT_ID + "));";

        // TẠO BẢNG EMAIL_RECIPIENTS
        String CREATE_EMAIL_RECIPIENTS_TABLE = "CREATE TABLE " + TABLE_EMAIL_RECIPIENTS + " (" +
                COL_EMAIL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                COL_SUBJECT_ID + " TEXT NOT NULL, " +
                COL_EMAIL_ADDRESS + " TEXT NOT NULL, " +
                COL_RECIPIENT_NAME + " TEXT, " +
                COL_ADDED_DATE + " TEXT, " +
                "UNIQUE(" + COL_SUBJECT_ID + ", " + COL_EMAIL_ADDRESS + "), " +
                "FOREIGN KEY(" + COL_SUBJECT_ID + ") REFERENCES " + TABLE_SUBJECTS + "(" + COL_SUBJECT_ID + ") ON DELETE CASCADE);";

        db.execSQL(CREATE_ADMIN_TABLE);
        db.execSQL(CREATE_SUBJECTS_TABLE);
        db.execSQL(com.iritech.irissample.database.StudentSchema.CREATE_STUDENTS);
        if (!hasColumn(db, TABLE_STUDENTS, "embedding_512")) {
            db.execSQL("ALTER TABLE students ADD COLUMN embedding_512 BLOB");
        }
        db.execSQL(com.iritech.irissample.database.StudentSchema.CREATE_FACES);
        db.execSQL(com.iritech.irissample.database.StudentSchema.CREATE_FACE_INDEX);
        db.execSQL(CREATE_ENROLLMENTS_TABLE);
        db.execSQL(CREATE_CHECKIN_HISTORY_TABLE);
        db.execSQL(CREATE_EMAIL_RECIPIENTS_TABLE);
        applySyncSchema(db);
    }

    @Override
    public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        if (!db.isReadOnly()) {
            db.execSQL("PRAGMA foreign_keys = ON;");
            db.execSQL("CREATE TABLE IF NOT EXISTS sync_deferred (seq INTEGER PRIMARY KEY, change_json TEXT NOT NULL)");
            if (hasColumn(db, TABLE_SYNC_OUTBOX, "status")
                    && !hasColumn(db, TABLE_SYNC_OUTBOX, "next_retry_at")) {
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN next_retry_at INTEGER NOT NULL DEFAULT 0");
            }
            boolean adminOutboxUpgraded = false;
            if (hasColumn(db, TABLE_SYNC_OUTBOX, "status")
                    && !hasColumn(db, TABLE_SYNC_OUTBOX, "password_changed")) {
                db.execSQL("ALTER TABLE sync_outbox ADD COLUMN password_changed INTEGER NOT NULL DEFAULT 0");
                adminOutboxUpgraded = true;
            }
            if (adminOutboxUpgraded) {
                db.execSQL("DROP TRIGGER IF EXISTS trg_admin_insert");
                db.execSQL("DROP TRIGGER IF EXISTS trg_admin_update");
                createAdminSyncTriggers(db);
            }
            TransactionalOperationAudit.install(db);
            AttendanceExceptionRepository.install(db);
            AttendanceAdjustments.install(db);
            SpotCheckStore.install(db);
            AttendanceArchive.install(db);
            // Also applies to deletions received during sync or from demo cleanup.
            db.execSQL("CREATE TRIGGER IF NOT EXISTS clear_class_notes AFTER DELETE ON subjects BEGIN "
                    + "DELETE FROM local_join_dates WHERE subject_id=OLD.subject_id; "
                    + "DELETE FROM local_attendance_excused WHERE subject_id=OLD.subject_id; "
                    + "DELETE FROM local_attendance_ignored_days WHERE subject_id=OLD.subject_id; "
                    + "DELETE FROM local_attendance_plan WHERE subject_id=OLD.subject_id; "
                    + "DELETE FROM local_spot_checks WHERE subject_id=OLD.subject_id; END");
            SyncVersionStore.install(db);
        }
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 20 || newVersion != com.iritech.irissample.database.StudentSchema.VERSION) {
            throw new android.database.sqlite.SQLiteException(
                    "Unsupported database migration " + oldVersion + " -> " + newVersion);
        }
        if (oldVersion == 20) {
            for (String sql : com.iritech.irissample.database.StudentSchema.MIGRATE_20_21) db.execSQL(sql);
        }
        if (!hasColumn(db, TABLE_STUDENTS, "embedding")) {
            db.execSQL("ALTER TABLE students ADD COLUMN embedding BLOB");
        }
        if (!hasColumn(db, TABLE_STUDENTS, "deleted_at")) {
            db.execSQL("ALTER TABLE students ADD COLUMN deleted_at INTEGER");
        }
        if (!hasColumn(db, TABLE_STUDENTS, "embedding_512")) {
            db.execSQL("ALTER TABLE students ADD COLUMN embedding_512 BLOB");
        }
        if (!hasColumn(db, TABLE_STUDENTS, COL_FACE_EMBEDDING_512_SOURCE_SHA)) {
            db.execSQL("ALTER TABLE students ADD COLUMN embedding_512_source_sha TEXT");
        }
        db.execSQL(com.iritech.irissample.database.StudentSchema.CREATE_FACES);
        db.execSQL(com.iritech.irissample.database.StudentSchema.CREATE_FACE_INDEX);
        applySyncSchema(db);
        migrateAdminPasswordNullable(db);
        for (String table : SYNC_TABLES) {
            db.execSQL("DROP TRIGGER IF EXISTS trg_" + table + "_insert");
            db.execSQL("DROP TRIGGER IF EXISTS trg_" + table + "_update");
            db.execSQL("DROP TRIGGER IF EXISTS trg_" + table + "_delete");
        }
        applySyncSchema(db);
        // Room shares attendance.db. Its schema identity must match the schema
        // produced by StudentEntity and FaceEmbeddingEntity after this upgrade.
        // Room validates the migrated business tables and regenerates its metadata.
        db.execSQL("DROP TABLE IF EXISTS room_master_table");
        try (Cursor violations = db.rawQuery("PRAGMA foreign_key_check", null)) {
            if (violations.moveToFirst()) {
                throw new android.database.sqlite.SQLiteException("Foreign key violation during CV1 migration");
            }
        }
    }

    private boolean hasColumn(SQLiteDatabase db, String table, String column) {
        Cursor c = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        try {
            while (c.moveToNext()) {
                if (column.equalsIgnoreCase(c.getString(c.getColumnIndexOrThrow("name")))) return true;
            }
            return false;
        } finally {
            c.close();
        }
    }

    /**
     * Phục vụ đồng bộ. Dùng chung cho cài mới (onCreate)
     * và nâng cấp từ v20 (onUpgrade). Chỉ thêm, không xóa dữ liệu cũ.
     */
    private void applySyncSchema(SQLiteDatabase db) {
        // Cờ chặn trigger (tránh vòng lặp khi ghi dữ liệu kéo từ server về)
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_SYNC_STATE + "(" +
                "id INTEGER PRIMARY KEY, is_suppressed INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("INSERT OR IGNORE INTO " + TABLE_SYNC_STATE + "(id,is_suppressed) VALUES (1,0)");

        // Thông tin đồng bộ khác: last_seq (đã lấy dữ liệu từ server đến đâu), device_id
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_SYNC_META + "(meta_key TEXT PRIMARY KEY, meta_value TEXT)");
        db.execSQL("INSERT OR IGNORE INTO " + TABLE_SYNC_META + "(meta_key,meta_value) VALUES " +
                "('last_seq','0'),('device_id',lower(hex(randomblob(16))))");

        // Hàng đợi thay đổi chờ gửi lên server
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_SYNC_OUTBOX + "(" +
                "change_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "uuid TEXT NOT NULL, " +
                "table_name TEXT NOT NULL, " +
                "operation TEXT NOT NULL, " +
                "payload TEXT, " +
                "updated_at INTEGER NOT NULL, " +
                "status TEXT NOT NULL DEFAULT 'PENDING', " +
                "retry_count INTEGER NOT NULL DEFAULT 0, " +
                "next_retry_at INTEGER NOT NULL DEFAULT 0, " +
                "last_error TEXT)");
        if (!hasColumn(db, TABLE_SYNC_OUTBOX, "password_changed")) {
            db.execSQL("ALTER TABLE sync_outbox ADD COLUMN password_changed INTEGER NOT NULL DEFAULT 0");
        }
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_outbox_pending ON " + TABLE_SYNC_OUTBOX +
                " (status, change_id ASC)");

        db.execSQL("CREATE TABLE IF NOT EXISTS sync_deferred (seq INTEGER PRIMARY KEY, change_json TEXT NOT NULL)");
        for (String t : SYNC_TABLES) {
            if (!hasColumn(db, t, "uuid")) {
                db.execSQL("ALTER TABLE " + t + " ADD COLUMN uuid TEXT");
            }
            if (!hasColumn(db, t, "updated_at")) {
                db.execSQL("ALTER TABLE " + t + " ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0");
            }

            // Điền uuid cho dữ liệu cũ TRƯỚC khi tạo trigger (để không sinh outbox)
            db.execSQL("UPDATE " + t + " SET uuid=" + UUID_SQL + ", updated_at=" + NOW_SQL +
                    " WHERE uuid IS NULL");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_" + t + "_uuid ON " + t + "(uuid)");

            if ("admin".equals(t)) {
                db.execSQL("DROP TRIGGER IF EXISTS trg_admin_insert");
                db.execSQL("DROP TRIGGER IF EXISTS trg_admin_update");
                createAdminSyncTriggers(db);
                continue;
            }

            // INSERT: code cũ của app không truyền uuid, nên trigger tự gán uuid rồi mới ghi outbox
            db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_" + t + "_insert AFTER INSERT ON " + t +
                    " WHEN " + SYNC_ON + " BEGIN " +
                    "UPDATE " + t + " SET uuid=COALESCE(uuid," + UUID_SQL + "), updated_at=" + NOW_SQL +
                    " WHERE rowid=NEW.rowid; " +
                    "INSERT INTO " + TABLE_SYNC_OUTBOX + "(uuid,table_name,operation,updated_at) " +
                    "SELECT uuid,'" + t + "','INSERT',updated_at FROM " + t + " WHERE rowid=NEW.rowid; END");

            // UPDATE: cập nhật updated_at của dòng và ghi outbox (điều kiện chống lặp vô hạn)
            db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_" + t + "_update AFTER UPDATE ON " + t +
                    " WHEN " + SYNC_ON + " AND NEW.updated_at IS OLD.updated_at AND NEW.uuid IS OLD.uuid BEGIN " +
                    "UPDATE " + t + " SET updated_at=MAX(" + NOW_SQL + ",OLD.updated_at+1) WHERE rowid=NEW.rowid; " +
                    "INSERT INTO " + TABLE_SYNC_OUTBOX + "(uuid,table_name,operation,updated_at) " +
                    "SELECT uuid,'" + t + "','UPDATE',updated_at FROM " + t + " WHERE rowid=NEW.rowid; END");

            // DELETE: ghi lại OLD.uuid để server biết dòng nào đã xóa
            db.execSQL("CREATE TRIGGER IF NOT EXISTS trg_" + t + "_delete AFTER DELETE ON " + t +
                    " WHEN " + SYNC_ON + " BEGIN " +
                    "INSERT INTO " + TABLE_SYNC_OUTBOX + "(uuid,table_name,operation,updated_at) " +
                    "VALUES(OLD.uuid,'" + t + "','DELETE',MAX(" + NOW_SQL + ",OLD.updated_at+1)); END");
        }
    }

    /**
     * Bọc quanh mọi thao tác ghi dữ liệu kéo TỪ SERVER về.
     * Cờ chặn được bật bên trong transaction nên nếu app crash giữa chừng thì tự rollback.
     */

    public void applyRemote(Runnable work) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            SQLiteDatabase db = getWritableDatabase();

            db.beginTransaction();
            try {
                db.execSQL(
                        "UPDATE sync_state " +
                                "SET is_suppressed = 1 WHERE id = 1"
                );

                work.run();

                db.execSQL(
                        "UPDATE sync_state " +
                                "SET is_suppressed = 0 WHERE id = 1"
                );

                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }


    /**
     * Đưa toàn bộ dữ liệu hiện có vào outbox (trạng thái PENDING).
     * Gọi khi chuyển Standalone -> Server lần đầu, hoặc sau khi restore backup.
     */
    public void enqueueAllForSync() {
        DemoData.remove(this); // dữ liệu mẫu không được lên máy chủ
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            SQLiteDatabase db = getWritableDatabase();
            for (String t : SYNC_TABLES) {
                db.execSQL("INSERT INTO " + TABLE_SYNC_OUTBOX + "(uuid,table_name,operation,updated_at) " +
                        "SELECT uuid,'" + t + "','INSERT',COALESCE(updated_at," + NOW_SQL + ") FROM " + t +
                        " WHERE uuid IS NOT NULL AND uuid NOT IN (SELECT uuid FROM " + TABLE_SYNC_OUTBOX +
                        " WHERE table_name='" + t + "' AND status='PENDING')");
            }
        }
    }

    /** Đọc last_seq (đã lấy dữ liệu từ server đến đâu). */
    public long getLastSeq() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT meta_value FROM " + TABLE_SYNC_META + " WHERE meta_key='last_seq'", null);
        try {
            return c.moveToFirst() ? Long.parseLong(c.getString(0)) : 0L;
        } finally {
            c.close();
        }
    }

    /** Ghi last_seq sau khi kéo dữ liệu thành công. */
    public void setLastSeq(long seq) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            getWritableDatabase().execSQL("INSERT OR REPLACE INTO " + TABLE_SYNC_META +
                    "(meta_key,meta_value) VALUES('last_seq', ?)", new Object[]{String.valueOf(seq)});
        }
    }

    /**
     * Gọi sau khi restore backup: đặt lại con trỏ kéo về 0 và đưa toàn bộ dữ liệu
     * vào outbox để đẩy lại lên server (gửi lặp vẫn an toàn vì server nhận theo uuid).
     */
    public void resetSyncAfterRestore() {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            setLastSeq(0);
            getWritableDatabase().delete("sync_deferred", null, null);
            enqueueAllForSync();
        }
    }

    /** Called inside each sync pull transaction after course and enrollment upserts. */
    public void restoreAttendanceArchive(SQLiteDatabase db) {
        AttendanceArchive.restore(context, db);
    }

    public void clearServerCache() {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            ImageCache.clear();
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                db.execSQL("UPDATE sync_state SET is_suppressed=1 WHERE id=1");
                AttendanceArchive.save(context, db);
                for (String table : new String[]{
                        TABLE_EMAIL_RECIPIENTS, TABLE_CHECKIN_HISTORY, TABLE_ENROLLMENTS,
                        TABLE_STUDENTS, TABLE_SUBJECTS, TABLE_ADMIN}) {
                    db.delete(table, null, null);
                }
                db.delete("face_embeddings", null, null);
                db.delete(TABLE_SYNC_OUTBOX, null, null);
                db.delete("sync_deferred", null, null);
                db.delete("sync_student_versions", null, null);
                db.delete("sync_student_bases", null, null);
                db.delete("sync_student_protected", null, null);
                db.execSQL("INSERT OR REPLACE INTO sync_meta(meta_key,meta_value) " +
                        "VALUES('last_seq','0')");
                db.execSQL("UPDATE sync_state SET is_suppressed=0 WHERE id=1");
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
                ImageCache.clear();
            }
        }
    }

    private void migrateAdminPasswordNullable(SQLiteDatabase db) {

        // 1. Kiểm tra password đã cho phép NULL chưa
        if (!hasColumn(db, "admin", "password")) {
            throw new IllegalStateException("Missing admin.password");
        }

        try (Cursor cursor = db.rawQuery("PRAGMA table_info(admin)", null)) {
            while (cursor.moveToNext()) {
                String column = cursor.getString(
                        cursor.getColumnIndexOrThrow("name")
                );

                if ("password".equalsIgnoreCase(column)) {
                    int notNull = cursor.getInt(
                            cursor.getColumnIndexOrThrow("notnull")
                    );

                    if (notNull == 0) {
                        return;
                    }
                    break;
                }
            }
        }

        // 2. Không được bật foreign_keys trong transaction này.
        // onConfigure() phải tắt FK trước khi SQLiteOpenHelper
        // bắt đầu transaction nâng cấp.

        // 3. Xóa các trigger admin cũ
        db.execSQL("DROP TRIGGER IF EXISTS trg_admin_insert");
        db.execSQL("DROP TRIGGER IF EXISTS trg_admin_update");
        db.execSQL("DROP TRIGGER IF EXISTS trg_admin_delete");

        // 4. Tạo bảng admin_v22 với password nullable
        db.execSQL(
                "CREATE TABLE admin_v22 (" +
                        "admin_id TEXT PRIMARY KEY, " +
                        "email TEXT UNIQUE NOT NULL, " +
                        "password TEXT, " +
                        "full_name TEXT NOT NULL, " +
                        "date_of_birth TEXT, " +
                        "phone TEXT, " +
                        "gender TEXT, " +
                        "photo_path TEXT, " +
                        "description TEXT, " +
                        "role TEXT NOT NULL DEFAULT 'ADMIN', " +
                        "admin_code TEXT, " +
                        "reset_token TEXT, " +
                        "expire_at INTEGER, " +
                        "is_first_login INTEGER DEFAULT 1, " +
                        "has_iris INTEGER DEFAULT 0, " +
                        "uuid TEXT, " +
                        "updated_at INTEGER NOT NULL DEFAULT 0" +
                        ")"
        );

        // 5. Sao chép toàn bộ dữ liệu admin cũ
        db.execSQL(
                "INSERT INTO admin_v22 (" +
                        "admin_id,email,password,full_name,date_of_birth," +
                        "phone,gender,photo_path,description,role,admin_code," +
                        "reset_token,expire_at,is_first_login,has_iris,uuid,updated_at" +
                        ") SELECT " +
                        "admin_id,email,password,full_name,date_of_birth," +
                        "phone,gender,photo_path,description,role,admin_code," +
                        "reset_token,expire_at,is_first_login,has_iris,uuid,updated_at " +
                        "FROM admin"
        );

        // 6. Xóa bảng cũ, đổi tên bảng mới
        db.execSQL("DROP TABLE admin");
        db.execSQL("ALTER TABLE admin_v22 RENAME TO admin");

        // 7. Tạo lại unique index
        db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS idx_admin_uuid ON admin(uuid)"
        );

        // 8. Tạo lại trigger đồng bộ admin
        createAdminSyncTriggers(db);

        // 9. Kiểm tra khóa ngoại
        verifyForeignKeys(db);
    }




    private void createAdminSyncTriggers(SQLiteDatabase db) {

        String t = "admin";

        db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS trg_admin_insert " +
                        "AFTER INSERT ON admin " +
                        "WHEN " + SYNC_ON + " BEGIN " +
                        "UPDATE admin SET uuid=COALESCE(uuid," + UUID_SQL + "), " +
                        "updated_at=" + NOW_SQL + " WHERE rowid=NEW.rowid; " +
                        "INSERT INTO sync_outbox(uuid,table_name,operation,updated_at,password_changed) " +
                        "SELECT uuid,'admin','INSERT'," + NOW_SQL + ",1" +
                        " FROM admin WHERE rowid=NEW.rowid; END"
        );

        db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS trg_admin_update " +
                        "AFTER UPDATE ON admin " +
                        "WHEN " + SYNC_ON +
                        " AND NEW.updated_at IS OLD.updated_at " +
                        "AND NEW.uuid IS OLD.uuid " +
                        "BEGIN " +
                        "UPDATE admin SET updated_at = " + NOW_SQL +
                        " WHERE rowid = NEW.rowid; " +
                        "INSERT INTO sync_outbox " +
                        "(uuid, table_name, operation, updated_at, password_changed) " +
                        "VALUES (NEW.uuid, 'admin', 'UPDATE', " + NOW_SQL +
                        ", CASE WHEN NEW.password IS NOT OLD.password THEN 1 ELSE 0 END); " +
                        "END"
        );

        db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS trg_admin_delete " +
                        "AFTER DELETE ON admin " +
                        "WHEN " + SYNC_ON + " BEGIN " +
                        "INSERT INTO sync_outbox(uuid,table_name,operation,updated_at) " +
                        "VALUES(OLD.uuid,'admin','DELETE'," + NOW_SQL + "); END"
        );
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);

        // Legacy upgrades rebuild parent tables. Foreign keys must be disabled
        // before the helper starts its transaction to avoid ON DELETE actions
        // when replacing those tables. onOpen enables them after validation.
        db.setForeignKeyConstraintsEnabled(
                db.getVersion() >= com.iritech.irissample.database.StudentSchema.VERSION);
    }


    private void verifyForeignKeys(SQLiteDatabase db) {
        try (Cursor cursor = db.rawQuery(
                "PRAGMA foreign_key_check", null)) {

            if (cursor.moveToFirst()) {
                String table = cursor.getString(0);
                long rowId = cursor.getLong(1);

                throw new IllegalStateException(
                        "Foreign key violation: table="
                                + table + ", rowid=" + rowId
                );
            }
        }
    }

    private String hashPassword(String password) {
        return PasswordHash.create(password);
    }
    public boolean isSuperAdminExists() {
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT COUNT(*) FROM " + TABLE_ADMIN +
                " WHERE " + COL_ADMIN_ROLE + " = 'SUPER_ADMIN'";
        Cursor cursor = db.rawQuery(query, null);
        boolean exists = false;
        if (cursor.moveToFirst()) {
            exists = cursor.getInt(0) > 0;
        }
        cursor.close();
        return exists;
    }

    public boolean isEmailExists(String email) {
        SQLiteDatabase db = this.getReadableDatabase();
        String queryAdmin = "SELECT COUNT(*) FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_EMAIL + " = ? COLLATE NOCASE";
        Cursor cursorAdmin = db.rawQuery(queryAdmin, new String[]{email});
        boolean existsInAdmin = false;
        if (cursorAdmin.moveToFirst()) {
            existsInAdmin = cursorAdmin.getInt(0) > 0;
        }
        cursorAdmin.close();

        if (existsInAdmin) return true;

        String queryStudent = "SELECT COUNT(*) FROM " + TABLE_STUDENTS + " WHERE " + COL_EMAIL + " = ? COLLATE NOCASE";
        Cursor cursorStudent = db.rawQuery(queryStudent, new String[]{email});
        boolean existsInStudent = false;
        if (cursorStudent.moveToFirst()) {
            existsInStudent = cursorStudent.getInt(0) > 0;
        }
        cursorStudent.close();
        return existsInStudent;
    }

    /** Email đúng như đã lưu, dù người dùng gõ khác chữ hoa/thường; không có tài khoản thì trả lại nguyên văn. */
    String storedAdminEmail(String email) {
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT " + COL_ADMIN_EMAIL + " FROM " + TABLE_ADMIN
                + " WHERE " + COL_ADMIN_EMAIL + " = ? COLLATE NOCASE ORDER BY " + COL_ADMIN_EMAIL + " = ? DESC LIMIT 1",
                new String[]{email, email})) {
            return cursor.moveToFirst() ? cursor.getString(0) : email;
        }
    }

    public Cursor authenticateUser(String email, String password) {
        if (!verifyAdminPassword(email, password)) return null;
        return getReadableDatabase().rawQuery(
                "SELECT * FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_EMAIL + " = ?",
                new String[]{email});
    }

    public boolean verifyAdminPassword(String email, String password) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (email == null || password == null) return false;
            String stored;
            try (Cursor cursor = getReadableDatabase().rawQuery(
                    "SELECT " + COL_ADMIN_PASSWORD + " FROM " + TABLE_ADMIN +
                            " WHERE " + COL_ADMIN_EMAIL + " = ?", new String[]{email})) {
                if (!cursor.moveToFirst()) return false;
                stored = cursor.getString(0);
            }
            if (!PasswordHash.isHash(stored) || !PasswordHash.verify(password, stored)) return false;
            if (!stored.startsWith("pbkdf2_sha256$")) {
                ContentValues values = new ContentValues();
                values.put(COL_ADMIN_PASSWORD, hashPassword(password));
                getWritableDatabase().update(TABLE_ADMIN, values,
                        COL_ADMIN_EMAIL + " = ?", new String[]{email});
            }
            return true;
        }
    }
    public boolean insertSuperAdmin(String email, String password,
                                    String fullName, String dob, String phone,
                                    String gender, String photoPath, String description) {
        if (email == null
                || !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
            return false; // không lưu tài khoản với email sai định dạng
        }
        if (phone != null && !phone.isEmpty() && !phone.matches("^0\\d{9}$")) return false;
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        String hashedPassword = hashPassword(password);
        if (hashedPassword == null) return false;

        String adminId = "SADM_" + System.currentTimeMillis() + "_" + java.util.UUID.randomUUID().toString().substring(0, 8);
        values.put(COL_ADMIN_ID, adminId);
        values.put(COL_ADMIN_EMAIL, email);
        values.put(COL_ADMIN_PASSWORD, hashedPassword);
        values.put(COL_ADMIN_FULL_NAME, fullName);
        values.put(COL_ADMIN_DOB, dob);
        values.put(COL_ADMIN_PHONE, phone);
        values.put(COL_ADMIN_GENDER, gender);
        values.put(COL_ADMIN_PHOTO, photoPath);
        values.put(COL_ADMIN_DESC, description);
        values.put(COL_ADMIN_ROLE, "SUPER_ADMIN");

        return insertAuthorizedAdmin(values, true);
    }

    public boolean insertAdmin(String email, String password,
                               String fullName, String dob, String phone,
                               String gender, String photoPath, String description,
                               String adminCode) {
        if (email == null
                || !android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
            return false; // không lưu tài khoản với email sai định dạng
        }
        if (phone != null && !phone.isEmpty() && !phone.matches("^0\\d{9}$")) return false;
        if (adminCode != null && !adminCode.isEmpty()
                && isAdminCodeExists(adminCode)) return false;
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        String hashedPassword = hashPassword(password);
        if (hashedPassword == null) return false;

        String adminId = "ADM_" + System.currentTimeMillis() + "_" + java.util.UUID.randomUUID().toString().substring(0, 8);
        values.put(COL_ADMIN_ID, adminId);
        values.put(COL_ADMIN_EMAIL, email);
        values.put(COL_ADMIN_PASSWORD, hashedPassword);
        values.put(COL_ADMIN_FULL_NAME, fullName);
        values.put(COL_ADMIN_DOB, dob);
        values.put(COL_ADMIN_PHONE, phone);
        values.put(COL_ADMIN_GENDER, gender);
        values.put(COL_ADMIN_PHOTO, photoPath);
        values.put(COL_ADMIN_DESC, description);
        values.put(COL_ADMIN_ROLE, "ADMIN");
        values.put(COL_ADMIN_CODE, adminCode);

        return insertAuthorizedAdmin(values, false);
    }

    private boolean insertAuthorizedAdmin(ContentValues values, boolean bootstrap) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                boolean empty;
                try (Cursor accounts = db.rawQuery("SELECT COUNT(*) FROM admin", null)) {
                    empty = accounts.moveToFirst() && accounts.getInt(0) == 0;
                }
                if (!AccessPolicy.can(this, AccessPolicy.Action.ADMIN_MANAGE, null)
                        && !(bootstrap && empty && !new com.iritech.irissample.sync.data.AndroidSyncPrefs(context).isServerMode()))
                    throw new SecurityException("Chỉ quản trị viên được tạo tài khoản giảng viên");
                long result = db.insert(TABLE_ADMIN, null, values);
                // The unsigned first local bootstrap has no authenticated actor to attribute.
                if (result != -1 && !(bootstrap && empty))
                    TransactionalOperationAudit.record(context, db, TransactionalOperationAudit.Action.ADMIN_CREATE,
                            values.getAsString(COL_ADMIN_ID), null);
                db.setTransactionSuccessful();
                return result != -1;
            } finally { db.endTransaction(); }
        }
    }

    public boolean isAdminCodeExists(String adminCode) {
        if (adminCode == null || adminCode.isEmpty()) return false;
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT 1 FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_CODE + " = ? LIMIT 1",
                new String[]{adminCode})) {
            return cursor.moveToFirst();
        }
    }

    public boolean deleteAdmin(String adminId) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.ADMIN_MANAGE, null))
                throw new SecurityException("Chỉ quản trị viên được quản lý tài khoản giảng viên");
            SQLiteDatabase db = this.getWritableDatabase();
            db.beginTransaction();
            try {
                try (Cursor target = db.rawQuery("SELECT role FROM admin WHERE admin_id=?", new String[]{adminId})) {
                    if (!target.moveToFirst()) return false;
                    if ("SUPER_ADMIN".equals(target.getString(0))) {
                        try (Cursor remaining = db.rawQuery("SELECT COUNT(*) FROM admin WHERE role='SUPER_ADMIN'", null)) {
                            if (!remaining.moveToFirst() || remaining.getInt(0) <= 1) return false;
                        }
                    }
                }
                // Preserve the authenticated actor even when deleting its own account.
                TransactionalOperationAudit.record(context, db, TransactionalOperationAudit.Action.ADMIN_DELETE,
                        adminId, null);
                ContentValues subjectValues = new ContentValues();
                subjectValues.putNull(COL_SUBJECT_INSTRUCTOR_ID);
                subjectValues.put(COL_SUBJECT_STATUS, STATUS_UNASSIGNED);
                db.update(TABLE_SUBJECTS, subjectValues, COL_SUBJECT_INSTRUCTOR_ID + " = ?", new String[]{adminId});

                int rowsDeleted = db.delete(TABLE_ADMIN, COL_ADMIN_ID + " = ?", new String[]{adminId});
                if (rowsDeleted != 1) throw new IllegalStateException("Account deletion did not affect one row");
                db.delete("face_embeddings", "entity_id = ? AND user_type = 'admins'", new String[]{adminId});
                db.setTransactionSuccessful();
                return rowsDeleted > 0;
            } finally {
                db.endTransaction();
            }
        }
    }

    public Cursor getAllAdmins() {
        if (!AccessPolicy.can(this, AccessPolicy.Action.ADMIN_MANAGE, null)) throw new SecurityException();
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT " + COL_ADMIN_ID + "," + COL_ADMIN_EMAIL + "," + COL_ADMIN_FULL_NAME
                + "," + COL_ADMIN_PHONE + "," + COL_ADMIN_CODE + "," + COL_ADMIN_PHOTO
                + " FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_ROLE + " = 'ADMIN'"
                + " ORDER BY " + COL_ADMIN_FULL_NAME + " COLLATE NOCASE," + COL_ADMIN_ID;
        return db.rawQuery(query, null);
    }

    public Cursor getAllInstructors() {
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT * FROM " + TABLE_ADMIN +
                " ORDER BY CASE WHEN " + COL_ADMIN_ROLE + " = 'SUPER_ADMIN' THEN 1 ELSE 0 END, " +
                COL_ADMIN_FULL_NAME + " COLLATE NOCASE ASC";
        return db.rawQuery(query, null);
    }

    private static final String SUBJECT_STUDENT_COUNT =
            "(SELECT COUNT(DISTINCT e.student_id) FROM enrollments e " +
            "JOIN students st ON st.student_id=e.student_id " +
            "WHERE e.subject_id=s.subject_id AND e.enrollment_status='Enrolled' AND st.deleted_at IS NULL) AS student_count";

    public Cursor getAllSubjectsWithInstructor() {
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT s.*, a." + COL_ADMIN_FULL_NAME + " AS instructor_name, " + SUBJECT_STUDENT_COUNT + " " +
                "FROM " + TABLE_SUBJECTS + " s " +
                "LEFT JOIN " + TABLE_ADMIN + " a ON s." + COL_SUBJECT_INSTRUCTOR_ID + " = a." + COL_ADMIN_ID + " " +
                "ORDER BY s." + COL_SUBJECT_STATUS + " DESC, s." + COL_SUBJECT_NAME + " ASC";
        return db.rawQuery(query, null);
    }

    public Cursor getSubjectsByInstructor(String adminId) {
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT s.*, a." + COL_ADMIN_FULL_NAME + " AS instructor_name, " + SUBJECT_STUDENT_COUNT + " " +
                "FROM " + TABLE_SUBJECTS + " s " +
                "LEFT JOIN " + TABLE_ADMIN + " a ON s." + COL_SUBJECT_INSTRUCTOR_ID + " = a." + COL_ADMIN_ID + " " +
                "WHERE s." + COL_SUBJECT_INSTRUCTOR_ID + " = ? " +
                "ORDER BY s." + COL_SUBJECT_NAME + " ASC";
        return db.rawQuery(query, new String[]{adminId});
    }

    public Cursor getAdminByEmail(String email) {
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT * FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_EMAIL + " = ?";
        return db.rawQuery(query, new String[]{email});
    }

    public boolean updateAdmin(String email, String password,
                               String fullName, String dob, String phone,
                               String gender, String photoPath, String description) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.ADMIN_MANAGE, null)
                    && !(java.util.Objects.equals(email, AccessPolicy.email())
                    && AccessPolicy.can(this, AccessPolicy.Action.PROFILE, null)))
                throw new SecurityException("Không có quyền cập nhật tài khoản này");
            SQLiteDatabase db = this.getWritableDatabase();
            if (phone != null && !phone.isEmpty() && !phone.matches("^0\\d{9}$")) return false;
            ContentValues values = new ContentValues();

            if (password != null && !password.isEmpty()) {
                String hashedPassword = hashPassword(password);
                if (hashedPassword == null) return false;
                values.put(COL_ADMIN_PASSWORD, hashedPassword);
            }
            values.put(COL_ADMIN_FULL_NAME, fullName);
            values.put(COL_ADMIN_DOB, dob);
            values.put(COL_ADMIN_PHONE, phone);
            values.put(COL_ADMIN_GENDER, gender);
            if (photoPath != null) {
                values.put(COL_ADMIN_PHOTO, photoPath);
            }
            values.put(COL_ADMIN_DESC, description);

            db.beginTransaction();
            try {
                String adminId;
                try (Cursor target = db.rawQuery("SELECT admin_id FROM admin WHERE email=?", new String[]{email})) {
                    if (!target.moveToFirst()) return false;
                    adminId = target.getString(0);
                }
                int rowsAffected = db.update(TABLE_ADMIN, values, COL_ADMIN_ID + " = ?", new String[]{adminId});
                if (rowsAffected != 1) return false;
                TransactionalOperationAudit.record(context, db, TransactionalOperationAudit.Action.ADMIN_UPDATE,
                        adminId, null);
                db.setTransactionSuccessful();
                return true;
            } finally { db.endTransaction(); }
        }
    }

    public boolean isFirstLogin(String email) {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT " + COL_ADMIN_IS_FIRST_LOGIN + " FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_EMAIL + " = ?", new String[]{email});
        boolean isFirst = true;
        if (cursor != null && cursor.moveToFirst()) {
            int columnIndex = cursor.getColumnIndex(COL_ADMIN_IS_FIRST_LOGIN);
            if (columnIndex != -1) {
                isFirst = cursor.getInt(columnIndex) == 1;
            }
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
        return isFirst;
    }

    public boolean markFirstLoginComplete(String email) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            SQLiteDatabase db = this.getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put(COL_ADMIN_IS_FIRST_LOGIN, 0);
            int rowsAffected = db.update(TABLE_ADMIN, values, COL_ADMIN_EMAIL + " = ?", new String[]{email});
            return rowsAffected > 0;
        }
    }

    public String getAdminIdByEmail(String email) {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT " + COL_ADMIN_ID + " FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_EMAIL + " = ?", new String[]{email});
        String adminId = null;
        if (cursor != null && cursor.moveToFirst()) {
            int columnIndex = cursor.getColumnIndex(COL_ADMIN_ID);
            if (columnIndex != -1) {
                adminId = cursor.getString(columnIndex);
            }
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
        return adminId;
    }

    public String getEmailByAdminId(String adminId) {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT " + COL_ADMIN_EMAIL + " FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_ID + " = ?", new String[]{adminId});
        String email = null;
        if (cursor != null && cursor.moveToFirst()) {
            int columnIndex = cursor.getColumnIndex(COL_ADMIN_EMAIL);
            if (columnIndex != -1) {
                email = cursor.getString(columnIndex);
            }
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
        return email;
    }

    public boolean updateAdminIrisEnrollment(String email) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_ADMIN_HAS_IRIS, 1);
        int rowsAffected = db.update(TABLE_ADMIN, values, COL_ADMIN_EMAIL + " = ?", new String[]{email});
        return rowsAffected > 0;
    }

    public boolean updateAdminIrisEnrollmentStatus(String email, boolean enrolled) {
        SQLiteDatabase db = this.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_ADMIN_HAS_IRIS, enrolled ? 1 : 0);
        int rowsAffected = db.update(TABLE_ADMIN, values, COL_ADMIN_EMAIL + " = ?", new String[]{email});
        return rowsAffected > 0;
    }

    public boolean hasAdminEnrolledIris(String email) {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT " + COL_ADMIN_HAS_IRIS + " FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_EMAIL + " = ?", new String[]{email});
        boolean hasIris = false;
        if (cursor != null && cursor.moveToFirst()) {
            int columnIndex = cursor.getColumnIndex(COL_ADMIN_HAS_IRIS);
            if (columnIndex != -1) {
                hasIris = cursor.getInt(columnIndex) == 1;
            }
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
        return hasIris;
    }

    public boolean hasAnyAdminWithIris() {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_HAS_IRIS + " = 1", null);
        boolean hasAny = false;
        if (cursor != null && cursor.moveToFirst()) {
            hasAny = cursor.getInt(0) > 0;
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
        return hasAny;
    }

    public String getAdminRole(String email) {
        com.iritech.irissample.sync.data.AndroidSyncPrefs syncPrefs =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(context);
        if (syncPrefs.isServerMode() && syncPrefs.isScopeInvalid()) return null;
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT " + COL_ADMIN_ROLE + " FROM " + TABLE_ADMIN + " WHERE " + COL_ADMIN_EMAIL + " = ?", new String[]{email});
        String role = null;
        if (cursor != null && cursor.moveToFirst()) {
            int idx = cursor.getColumnIndex(COL_ADMIN_ROLE);
            if (idx != -1) role = cursor.getString(idx);
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
        return role;
    }

    /**
     * Lấy role của Admin theo admin_id (dùng để lọc khi check trùng khuôn mặt theo role)
     */
    public String getRoleByAdminId(String adminId) {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery(
                "SELECT " + COL_ADMIN_ROLE + " FROM " + TABLE_ADMIN +
                        " WHERE " + COL_ADMIN_ID + " = ?",
                new String[]{adminId}
        );
        String role = null;
        if (cursor != null && cursor.moveToFirst()) {
            int idx = cursor.getColumnIndex(COL_ADMIN_ROLE);
            if (idx != -1) role = cursor.getString(idx);
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
        return role;
    }

    public long createSubject(String subjectId, String subjectName, String timeSlot,
                              String createdById, String instructorId) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.SUBJECT_CREATE, null))
                throw new SecurityException("Không có quyền tạo môn học");
            if (!"SUPER_ADMIN".equals(getAdminRole(AccessPolicy.email()))) {
                String actorId = getAdminIdByEmail(AccessPolicy.email());
                if (!java.util.Objects.equals(actorId, createdById) || !java.util.Objects.equals(actorId, instructorId))
                    throw new SecurityException("Giảng viên chỉ được tạo môn học do mình phụ trách");
            }
            if (subjectExists(subjectId)) return -1;
            SQLiteDatabase db = this.getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put(COL_SUBJECT_ID, subjectId);
            values.put(COL_SUBJECT_NAME, subjectName);
            values.put(COL_TIME_SLOT, timeSlot);
            values.put(COL_SUBJECT_CREATED_BY, createdById);
            if (instructorId != null) {
                values.put(COL_SUBJECT_INSTRUCTOR_ID, instructorId);
                values.put(COL_SUBJECT_STATUS, STATUS_ASSIGNED);
            } else {
                values.putNull(COL_SUBJECT_INSTRUCTOR_ID);
                values.put(COL_SUBJECT_STATUS, STATUS_UNASSIGNED);
            }
            values.put(COL_SUBJECT_CREATED_AT, new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.getDefault()).format(new java.util.Date()));

            java.text.SimpleDateFormat semesterSdf = new java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault());
            java.util.Calendar cal = java.util.Calendar.getInstance();
            String semesterStart = semesterSdf.format(cal.getTime());
            cal.add(java.util.Calendar.DAY_OF_YEAR, 90);
            String semesterEnd = semesterSdf.format(cal.getTime());

            values.put(COL_SUBJECT_SEMESTER_START, semesterStart);
            values.put(COL_SUBJECT_SEMESTER_END, semesterEnd);

            db.beginTransaction();
            try {
                ScheduleConflictGuard.subject(db, subjectId, timeSlot, semesterStart, semesterEnd, instructorId);
                long row = db.insert(TABLE_SUBJECTS, null, values);
                if (row != -1) TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.SUBJECT_CREATE, subjectId, subjectId);
                db.setTransactionSuccessful();
                return row;
            } finally { db.endTransaction(); }
        }
    }

    public String[] getSubjectSemesterRange(String subjectId) {
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery("SELECT " + COL_SUBJECT_SEMESTER_START + ", " + COL_SUBJECT_SEMESTER_END + " FROM " + TABLE_SUBJECTS + " WHERE " + COL_SUBJECT_ID + " = ?", new String[]{subjectId});
        String[] result = null;
        if (cursor != null && cursor.moveToFirst()) {
            result = new String[]{cursor.getString(0), cursor.getString(1)};
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
        return result;
    }

    /** Ngày kì dạng dd/MM/yyyy; kiểm tra trùng lịch như khi sửa môn học. */
    boolean updateSubjectSemester(String subjectId, String start, String end) {
        requireSemester(start, end);
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.SUBJECT_EDIT, subjectId))
                throw new SecurityException("Bạn không có quyền sửa môn học này");
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                try (Cursor old = db.rawQuery("SELECT time_slot,instructor_id FROM subjects WHERE subject_id=?",
                        new String[]{subjectId})) {
                    if (!old.moveToFirst()) return false;
                    ScheduleConflictGuard.subject(db, subjectId, old.getString(0), start, end, old.getString(1));
                }
                ContentValues values = new ContentValues();
                values.put(COL_SUBJECT_SEMESTER_START, start);
                values.put(COL_SUBJECT_SEMESTER_END, end);
                boolean saved = db.update(TABLE_SUBJECTS, values, COL_SUBJECT_ID + " = ?", new String[]{subjectId}) > 0;
                if (saved) TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.SUBJECT_UPDATE, subjectId, subjectId);
                db.setTransactionSuccessful();
                return saved;
            } finally { db.endTransaction(); }
        }
    }

    private static void requireSemester(String start, String end) {
        String from = dateKey(start), to = dateKey(end);
        if (from == null || to == null || !from.matches("\\d{8}") || !to.matches("\\d{8}"))
            throw new IllegalArgumentException("Chọn đủ ngày bắt đầu và kết thúc");
        if (from.compareTo(to) > 0)
            throw new IllegalArgumentException("Ngày kết thúc phải sau ngày bắt đầu");
    }

    int countActiveEnrollments(String subjectId) {
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM enrollments e JOIN students s "
                + "ON s.student_id=e.student_id WHERE e.subject_id=? AND e.enrollment_status='Enrolled' AND s.deleted_at IS NULL", new String[]{subjectId})) {
            return rows.moveToFirst() ? rows.getInt(0) : 0;
        }
    }

    /** CNTT-101 → CNTT-101-K2 → CNTT-101-K3; rỗng khi mã gốc quá dài để thêm đuôi. */
    String suggestTermCode(String subjectId) {
        java.util.regex.Matcher term = java.util.regex.Pattern.compile("(.+)-K(\\d{1,2})").matcher(subjectId);
        boolean numbered = term.matches();
        String base = numbered ? term.group(1) : subjectId;
        for (int n = numbered ? Integer.parseInt(term.group(2)) + 1 : 2; n < 100; n++) {
            String code = base + "-K" + n;
            if (!SubjectValidator.isValidSubjectId(code)) return "";
            if (!subjectExists(code)) return code;
        }
        return "";
    }

    /** Mã chỉ khác chữ hoa/thường vẫn là một môn. */
    boolean subjectExists(String subjectId) {
        try (Cursor row = getReadableDatabase().rawQuery("SELECT 1 FROM subjects WHERE subject_id=? COLLATE NOCASE",
                new String[]{subjectId})) {
            return row.moveToFirst();
        }
    }

    /**
     * Tạo lớp mới cho kì sau từ một môn đã có. Lịch sử điểm danh ở lại lớp cũ.
     * Làm trọn trong một giao dịch: trùng lịch một sinh viên thì không tạo gì cả.
     */
    void openNewTerm(String sourceId, String newId, String start, String end, boolean copyStudents) {
        if (!SubjectValidator.isValidSubjectId(newId))
            throw new IllegalArgumentException("Mã lớp dài 2–20 ký tự, chỉ gồm chữ không dấu, số, - và _");
        requireSemester(start, end);
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.SUBJECT_CREATE, null)
                    || !AccessPolicy.can(this, AccessPolicy.Action.SUBJECT_EDIT, sourceId))
                throw new SecurityException("Bạn không có quyền mở lớp từ môn học này");
            if (subjectExists(newId)) throw new IllegalArgumentException("Mã lớp đã tồn tại");
            String[] old = getSubjectSemesterRange(sourceId);
            if (old == null) throw new IllegalArgumentException("Môn học không còn tồn tại");
            String oldEnd = dateKey(old[1]);
            if (oldEnd == null || !oldEnd.matches("\\d{8}"))
                throw new IllegalArgumentException("Lớp cũ chưa có ngày kết thúc kì. Hãy nhập trong mục Ngày học kì trước");
            if (dateKey(start).compareTo(oldEnd) <= 0)
                throw new IllegalArgumentException("Kì mới phải bắt đầu sau ngày " + old[1].trim() + ", lúc lớp cũ kết thúc");
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                String slot, instructor;
                ContentValues values = new ContentValues();
                try (Cursor source = db.rawQuery("SELECT subject_name,time_slot,instructor_id FROM subjects WHERE subject_id=?",
                        new String[]{sourceId})) {
                    if (!source.moveToFirst()) throw new IllegalArgumentException("Môn học không còn tồn tại");
                    slot = source.getString(1);
                    instructor = source.getString(2);
                    values.put(COL_SUBJECT_NAME, source.getString(0));
                }
                values.put(COL_SUBJECT_ID, newId);
                values.put(COL_TIME_SLOT, slot);
                values.put(COL_SUBJECT_CREATED_BY, getAdminIdByEmail(AccessPolicy.email()));
                values.put(COL_SUBJECT_INSTRUCTOR_ID, instructor);
                values.put(COL_SUBJECT_STATUS, instructor == null ? STATUS_UNASSIGNED : STATUS_ASSIGNED);
                values.put(COL_SUBJECT_CREATED_AT, new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",
                        java.util.Locale.getDefault()).format(new java.util.Date()));
                values.put(COL_SUBJECT_SEMESTER_START, start);
                values.put(COL_SUBJECT_SEMESTER_END, end);
                db.insertOrThrow(TABLE_SUBJECTS, null, values);
                TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.SUBJECT_CREATE, newId, newId);
                if (copyStudents) {
                    try (Cursor rows = db.rawQuery("SELECT e.student_id "
                            + "FROM enrollments e JOIN students s ON s.student_id=e.student_id "
                            + "WHERE e.subject_id=? AND e.enrollment_status='Enrolled' AND s.deleted_at IS NULL", new String[]{sourceId})) {
                        while (rows.moveToNext()) {
                            ContentValues enrollment = new ContentValues();
                            enrollment.put(COL_STUDENT_ID, rows.getString(0));
                            enrollment.put(COL_SUBJECT_ID, newId);
                            enrollment.put(COL_ENROLLMENT_STATUS, "Enrolled");
                            db.insertOrThrow(TABLE_ENROLLMENTS, null, enrollment);
                            TransactionalOperationAudit.record(context, db,
                                    TransactionalOperationAudit.Action.STUDENT_ENROLL, rows.getString(0), newId);
                        }
                    }
                }
                ScheduleConflictGuard.subject(db, newId, slot, start, end, instructor);
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
    }

    public boolean assignInstructor(String subjectId, String instructorId) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.ADMIN_MANAGE, null))
                throw new SecurityException("Chỉ quản trị viên được phân công giảng viên");
            SQLiteDatabase db = this.getWritableDatabase();
            ContentValues values = new ContentValues();
            if (instructorId != null) {
                values.put(COL_SUBJECT_INSTRUCTOR_ID, instructorId);
                values.put(COL_SUBJECT_STATUS, STATUS_ASSIGNED);
            } else {
                values.putNull(COL_SUBJECT_INSTRUCTOR_ID);
                values.put(COL_SUBJECT_STATUS, STATUS_UNASSIGNED);
            }
            db.beginTransaction();
            try {
                ScheduleConflictGuard.assignment(db, subjectId, instructorId);
                int rows = db.update(TABLE_SUBJECTS, values, COL_SUBJECT_ID + " = ?", new String[]{subjectId});
                if (rows > 0) TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.SUBJECT_ASSIGN, subjectId, subjectId);
                db.setTransactionSuccessful();
                return rows > 0;
            } finally { db.endTransaction(); }
        }
    }

    public boolean isSubjectOwnedByAdmin(String subjectId, String adminId) {
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery("SELECT 1 FROM " + TABLE_SUBJECTS + " WHERE " + COL_SUBJECT_ID + " = ? AND " + COL_SUBJECT_INSTRUCTOR_ID + " = ?", new String[]{subjectId, adminId})) {
            return cursor.moveToFirst();
        }
    }

    public Cursor getSubjectById(String subjectId) {
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT s.*, a." + COL_ADMIN_FULL_NAME + " AS instructor_name " +
                "FROM " + TABLE_SUBJECTS + " s " +
                "LEFT JOIN " + TABLE_ADMIN + " a ON s." + COL_SUBJECT_INSTRUCTOR_ID + " = a." + COL_ADMIN_ID + " " +
                "WHERE s." + COL_SUBJECT_ID + " = ?";
        return db.rawQuery(query, new String[]{subjectId});
    }

    public boolean updateSubjectBySuperAdmin(String subjectId, String subjectName,
                                             String timeSlot, String instructorId) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.ADMIN_MANAGE, null))
                throw new SecurityException("Chỉ quản trị viên được phân công giảng viên");
            SQLiteDatabase db = this.getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put(COL_SUBJECT_NAME, subjectName);
            values.put(COL_TIME_SLOT, timeSlot);
            if (instructorId != null) {
                values.put(COL_SUBJECT_INSTRUCTOR_ID, instructorId);
                values.put(COL_SUBJECT_STATUS, STATUS_ASSIGNED);
            } else {
                values.putNull(COL_SUBJECT_INSTRUCTOR_ID);
                values.put(COL_SUBJECT_STATUS, STATUS_UNASSIGNED);
            }
            db.beginTransaction();
            try {
                ScheduleConflictGuard.update(db, subjectId, timeSlot, instructorId);
                int rows = db.update(TABLE_SUBJECTS, values, COL_SUBJECT_ID + " = ?", new String[]{subjectId});
                if (rows > 0) TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.SUBJECT_UPDATE, subjectId, subjectId);
                db.setTransactionSuccessful();
                return rows > 0;
            } finally { db.endTransaction(); }
        }
    }

    /** Deletes the subject and its legacy children atomically with committed history. */
    public boolean deleteSubject(String subjectId) {
        synchronized (DatabaseWriteLock.class) {
            if (subjectId == null || !AccessPolicy.can(this, AccessPolicy.Action.SUBJECT_EDIT, subjectId))
                return false;
            if (DemoData.SUBJECT_ID.equals(subjectId) && DemoData.exists(this)) {
                DemoData.remove(this); // gồm cả sinh viên mẫu
                return true;
            }
            SQLiteDatabase db = getWritableDatabase();
            db.beginTransaction();
            try {
                try (Cursor subject = getSubjectById(subjectId)) {
                    if (subject == null || !subject.moveToFirst()) return false;
                }
                String[] args = {subjectId};
                // Ghi chú chỉ có trên máy: để lại thì môn mới trùng mã sẽ thừa hưởng nhầm.
                for (String local : new String[]{"local_attendance_excused", "local_attendance_ignored_days",
                        "local_attendance_plan", "local_spot_checks"})
                    db.delete(local, COL_SUBJECT_ID + " = ?", args);
                db.delete(TABLE_ENROLLMENTS, COL_SUBJECT_ID + " = ?", args);
                db.delete(TABLE_CHECKIN_HISTORY, COL_SUBJECT_ID + " = ?", args);
                if (db.delete(TABLE_SUBJECTS, COL_SUBJECT_ID + " = ?", args) != 1)
                    throw new IllegalStateException("Subject deletion did not complete");
                TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.SUBJECT_DELETE, subjectId, subjectId);
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            AutoReport.disable(context, subjectId);
            return true;
        }
    }

    public boolean updateSubjectByAdmin(String subjectId, String adminId,
                                        String subjectName, String timeSlot) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.SUBJECT_EDIT, subjectId)
                    || !java.util.Objects.equals(adminId, getAdminIdByEmail(AccessPolicy.email()))
                    || !isSubjectOwnedByAdmin(subjectId, adminId)) {
                return false;
            }
            SQLiteDatabase db = this.getWritableDatabase();
            ContentValues values = new ContentValues();
            values.put(COL_SUBJECT_NAME, subjectName);
            values.put(COL_TIME_SLOT, timeSlot);
            db.beginTransaction();
            try {
                ScheduleConflictGuard.update(db, subjectId, timeSlot, adminId);
                int rows = db.update(TABLE_SUBJECTS, values, COL_SUBJECT_ID + " = ? AND " + COL_SUBJECT_INSTRUCTOR_ID + " = ?", new String[]{subjectId, adminId});
                if (rows > 0) TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.SUBJECT_UPDATE, subjectId, subjectId);
                db.setTransactionSuccessful();
                return rows > 0;
            } finally { db.endTransaction(); }
        }
    }

    /**
     * Tra cứu thông minh admin_id nội bộ theo Mã số giảng viên (admin_code), Email hoặc Admin ID.
     * Trả về admin_id chuẩn (dạng ADM_...) nếu tìm thấy, ngược lại trả về null.
     */
    public String findAdminId(String identifier) {
        if (identifier == null || identifier.trim().isEmpty()) return null;
        String id = identifier.trim();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor = db.rawQuery(
                "SELECT " + COL_ADMIN_ID + " FROM " + TABLE_ADMIN +
                        " WHERE " + COL_ADMIN_ID + " = ?" +
                        " OR " + COL_ADMIN_CODE + " = ?" +
                        " OR " + COL_ADMIN_EMAIL + " = ? LIMIT 1",
                new String[]{id, id, id});
        String foundAdminId = null;
        if (cursor != null && cursor.moveToFirst()) {
            foundAdminId = cursor.getString(0);
            cursor.close();
        } else if (cursor != null) {
            cursor.close();
        }
        return foundAdminId;
    }

    public boolean isAdminIdExists(String adminId) {
        return findAdminId(adminId) != null;
    }

    @androidx.annotation.WorkerThread
    public String verifyCheckinPassword(String studentId, String password) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
                throw new IllegalStateException("Password verification requires a worker thread");
            SQLiteDatabase db = getWritableDatabase();
            for (int attempt = 0; attempt < 3; attempt++) {
                String stored, name;
                try (Cursor cursor = db.rawQuery("SELECT full_name, checkin_password FROM students WHERE student_id=? AND deleted_at IS NULL", new String[]{studentId})) {
                    if (!cursor.moveToFirst()) return null;
                    name = cursor.getString(0);
                    stored = cursor.getString(1);
                }
                boolean legacyHash = PasswordHash.isHash(stored);
                if (!(legacyHash ? PasswordHash.verify(password, stored)
                        : CheckinCredential.verify(password, stored))) return null;
                if (CheckinCredential.encoded(stored)) return name;
                ContentValues values = new ContentValues();
                values.put(COL_CHECKIN_PASSWORD, CheckinCredential.hash(password));
                if (db.update(TABLE_STUDENTS, values, "student_id=? AND checkin_password=?", new String[]{studentId, stored}) == 1) return name;
            }
            return null;
        }
    }
    /** Older versions stored the typed check-in password; hash those rows without waiting for a check-in. */
    @androidx.annotation.WorkerThread
    public int hashPlaintextCheckinPasswords() {
        SQLiteDatabase db = getWritableDatabase();
        java.util.List<String[]> rows = new java.util.ArrayList<>();
        try (Cursor cursor = db.rawQuery("SELECT student_id, checkin_password FROM students "
                + "WHERE checkin_password != '' AND checkin_password NOT LIKE '$%'", null)) {
            while (cursor.moveToNext()) rows.add(new String[]{cursor.getString(0), cursor.getString(1)});
        }
        int hashed = 0;
        for (String[] row : rows) {
            if (PasswordHash.isHash(row[1])) continue;
            ContentValues values = new ContentValues();
            values.put(COL_CHECKIN_PASSWORD, CheckinCredential.hash(row[1]));
            hashed += db.update(TABLE_STUDENTS, values, "student_id=? AND checkin_password=?", row);
        }
        return hashed;
    }

    public Cursor getAllStudents() {
        SQLiteDatabase db = this.getReadableDatabase();
        return db.rawQuery("SELECT * FROM " + TABLE_STUDENTS + " WHERE deleted_at IS NULL ORDER BY " + COL_FULL_NAME, null);
    }

    public boolean hasFaceEmbedding(String id, String type) {
        if (com.iritech.irissample.face.FaceModelConfig.isR50Active(context)
                && ("students".equals(type) || "admins".equals(type))) {
            SQLiteDatabase faceDb = getReadableDatabase();
            try (Cursor table = faceDb.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='face_embeddings_r50'", null)) {
                if (table.moveToFirst()) {
                    try (Cursor r = faceDb.rawQuery("SELECT 1 FROM face_embeddings_r50 WHERE entity_id=? AND user_type=? AND length(embedding_blob)=2048", new String[]{id,type})) {
                        if (r.moveToFirst()) return true;
                    }
                }
            }
        }
        String sql;
        if ("students".equals(type)) {
            sql = "SELECT 1 FROM students WHERE student_id = ? AND embedding IS NOT NULL AND deleted_at IS NULL";
        } else if ("admins".equals(type)) {
            sql = "SELECT 1 FROM face_embeddings WHERE entity_id = ? AND user_type = 'admins' AND embedding_blob IS NOT NULL";
        } else throw new IllegalArgumentException("Unknown face user type");
        try (Cursor cursor = getReadableDatabase().rawQuery(sql, new String[]{id})) {
            return cursor.moveToFirst();
        }
    }

    /** Super Admin disables a profile; enrollment, photos and history remain available to reports. */
    public boolean deleteStudent(String studentId) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.STUDENT_DELETE_GLOBAL, null))
                throw new SecurityException("Chỉ quản trị viên được vô hiệu hóa hồ sơ sinh viên");
            SQLiteDatabase db = this.getWritableDatabase();
            db.beginTransaction();
            try {
                ContentValues values = new ContentValues();
                values.put("deleted_at", System.currentTimeMillis());
                int rows = db.update(TABLE_STUDENTS, values, COL_STUDENT_ID + " = ? AND deleted_at IS NULL", new String[]{studentId});
                if (rows > 0) TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.STUDENT_DISABLE, studentId, null);
                db.setTransactionSuccessful();
                return rows > 0;
            } finally {
                db.endTransaction();
            }
        }
    }

    /**
     * Hủy ghi danh sinh viên khỏi MỘT môn học cụ thể.
     * Chỉ xóa bản ghi trong enrollments; giữ lịch sử điểm danh đã ghi nhận.
     * KHÔNG động tới các môn học khác và KHÔNG xóa
     * bản ghi sinh viên khỏi bảng students.
     *
     * Đây là hàm nên dùng khi bấm nút "Xóa" sinh viên từ danh sách của
     * một môn học cụ thể (subject_id != null).
     */
    public boolean unenrollStudentFromSubject(String studentId, String subjectId) {
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            if (!AccessPolicy.can(this, AccessPolicy.Action.STUDENT_UNENROLL, subjectId))
                throw new SecurityException("Không có quyền gỡ sinh viên khỏi môn học này");
            SQLiteDatabase db = this.getWritableDatabase();
            db.beginTransaction();
            try {
                // Xóa ghi danh của sinh viên CHỈ trong môn học này
                int rows = db.delete(TABLE_ENROLLMENTS,
                        COL_STUDENT_ID + " = ? AND " + COL_SUBJECT_ID + " = ?",
                        new String[]{studentId, subjectId});

                if (rows > 0) TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.STUDENT_UNENROLL, studentId, subjectId);
                db.setTransactionSuccessful();
                return rows > 0;
            } finally {
                db.endTransaction();
            }
        }
    }

    /**
     * App từng ghi "Not Enrolled" cho mọi lượt ghi danh, trong khi server chỉ nhận điểm danh của
     * lượt "Enrolled". Sửa dòng cũ; trigger đưa thay đổi vào outbox để server được sửa theo.
     */
    @androidx.annotation.WorkerThread
    public int repairEnrollmentStatus() {
        ContentValues values = new ContentValues();
        values.put(COL_ENROLLMENT_STATUS, "Enrolled");
        return getWritableDatabase().update(TABLE_ENROLLMENTS, values,
                COL_ENROLLMENT_STATUS + " = ?", new String[]{"Not Enrolled"});
    }

    public Cursor getAbsentStudents(String subjectId, String startDate, String endDate) {
        SQLiteDatabase db = this.getReadableDatabase();
        StringBuilder sql = new StringBuilder(
                "SELECT s." + COL_STUDENT_ID + ", s." + COL_FULL_NAME +
                        " FROM " + TABLE_ENROLLMENTS + " e" +
                        " JOIN " + TABLE_STUDENTS + " s ON e." + COL_STUDENT_ID + " = s." + COL_STUDENT_ID +
                        " WHERE s.deleted_at IS NULL AND e.enrollment_status='Enrolled' AND e." + COL_SUBJECT_ID + " = ?" +
                        " AND s." + COL_STUDENT_ID + " NOT IN (" +
                        "   SELECT h." + COL_STUDENT_ID + " FROM " + TABLE_CHECKIN_HISTORY + " h" +
                        "   WHERE h." + COL_SUBJECT_ID + " = ?"
        );

        java.util.List<String> args = new java.util.ArrayList<>();
        args.add(subjectId);
        args.add(subjectId);

        if (startDate != null && endDate != null) {
            sql.append(" AND ").append(sqlDateKey("h." + COL_CHECKIN_DATE)).append(" BETWEEN ? AND ?");
            args.add(dateKey(startDate));
            args.add(dateKey(endDate));
        }

        sql.append(" )").append(" ORDER BY s.").append(COL_FULL_NAME).append(" ASC");
        return db.rawQuery(sql.toString(), args.toArray(new String[0]));
    }

    public Cursor getStudentCheckinHistory(String subjectId, String studentId) {
        SQLiteDatabase db = this.getReadableDatabase();
        String query = "SELECT " + COL_CHECKIN_DATE + ", " + COL_CHECKIN_TIME +
                " FROM " + TABLE_CHECKIN_HISTORY + " h" +
                " WHERE " + firstCheckinsForSubject("h") + " AND h." + COL_STUDENT_ID + " = ?" +
                " ORDER BY " + sqlDateKey(COL_CHECKIN_DATE) + " DESC";
        return db.rawQuery(query, new String[]{subjectId, studentId});
    }

    /** Filter report rows to the first recorded check-in per student and calendar day. */
    static String firstCheckinsForSubject(String alias) {
        return alias + "." + COL_CHECKIN_ID + " IN (SELECT MIN(" + COL_CHECKIN_ID + ") FROM "
                + TABLE_CHECKIN_HISTORY + " WHERE " + COL_SUBJECT_ID + " = ? GROUP BY "
                + COL_STUDENT_ID + ", " + sqlDateKey(COL_CHECKIN_DATE) + ")";
    }

    public static String dateKey(String date) {
        if (date == null) return null;
        if (date.matches("\\d{2}/\\d{2}/\\d{4}")) {
            return date.substring(6) + date.substring(3, 5) + date.substring(0, 2);
        }
        return date.replace("-", "");
    }

    public static String sqlDateKey(String column) {
        return "(CASE WHEN substr(" + column + ",3,1)='/' THEN " +
                "substr(" + column + ",7,4)||substr(" + column + ",4,2)||substr(" + column + ",1,2) " +
                "ELSE replace(" + column + ",'-','') END)";
    }

    public int getTotalSessionCount(String subjectId) {
        SQLiteDatabase db = this.getReadableDatabase();
        try (Cursor cursor = db.rawQuery("SELECT COUNT(DISTINCT " + COL_CHECKIN_DATE + ") FROM " + TABLE_CHECKIN_HISTORY + " WHERE " + COL_SUBJECT_ID + " = ?", new String[]{subjectId})) {
            return (cursor != null && cursor.moveToFirst()) ? cursor.getInt(0) : 0;
        }
    }
}
