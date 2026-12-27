package com.iritech.irissample.database.face;

public final class R50Schema {
    private R50Schema() {}
    public interface Sql { void run(String sql); }
    public static void ensure(Sql db) {
        db.run("CREATE TABLE IF NOT EXISTS face_embeddings_r50 ("
                + "entity_id TEXT NOT NULL, "
                + "user_type TEXT NOT NULL, "
                + "full_name TEXT, "
                + "embedding_blob BLOB NOT NULL, "
                + "updated_at INTEGER NOT NULL, "
                + "PRIMARY KEY (entity_id, user_type))");
        db.run("CREATE TRIGGER IF NOT EXISTS reset_r50_students_DELETE AFTER DELETE ON students BEGIN DELETE FROM face_embeddings_r50 WHERE user_type='students' AND entity_id=OLD.student_id; END");
        db.run("CREATE TRIGGER IF NOT EXISTS reset_r50_students_INSERT AFTER INSERT ON students BEGIN DELETE FROM face_embeddings_r50 WHERE user_type='students' AND entity_id=NEW.student_id; END");
        db.run("CREATE TRIGGER IF NOT EXISTS reset_r50_students_UPDATE AFTER UPDATE ON students WHEN NEW.photo_path IS NOT OLD.photo_path OR NEW.deleted_at IS NOT NULL OR NEW.uuid IS NOT OLD.uuid BEGIN DELETE FROM face_embeddings_r50 WHERE user_type='students' AND entity_id=OLD.student_id; END");
        db.run("CREATE TRIGGER IF NOT EXISTS reset_r50_admin_DELETE AFTER DELETE ON admin BEGIN DELETE FROM face_embeddings_r50 WHERE user_type='admins' AND entity_id=OLD.admin_id; END");
        db.run("CREATE TRIGGER IF NOT EXISTS reset_r50_admin_INSERT AFTER INSERT ON admin BEGIN DELETE FROM face_embeddings_r50 WHERE user_type='admins' AND entity_id=NEW.admin_id; END");
        db.run("CREATE TRIGGER IF NOT EXISTS reset_r50_admin_UPDATE AFTER UPDATE ON admin WHEN NEW.photo_path IS NOT OLD.photo_path BEGIN DELETE FROM face_embeddings_r50 WHERE user_type='admins' AND entity_id=OLD.admin_id; END");
    }
}
