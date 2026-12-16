package com.iritech.irissample.database;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Update;
import com.iritech.irissample.database.face.FaceEmbeddingEntity;
import java.util.List;

@Dao
public interface StudentDao {
    // Never REPLACE a student: deleting/reinserting a parent can break enrollment/history.
    @Insert void insert(StudentEntity student);
    @Update int update(StudentEntity student);
    @Query("SELECT * FROM students WHERE student_id = :id LIMIT 1")
    StudentEntity getById(String id);
    @Query("SELECT * FROM students WHERE deleted_at IS NULL ORDER BY student_id") List<StudentEntity> getAll();
    @Query("UPDATE students SET embedding = :embedding WHERE student_id = :id AND deleted_at IS NULL")
    int updateEmbedding(String id, byte[] embedding);
    @Query("UPDATE students SET embedding_512 = :embedding512 WHERE student_id = :id AND deleted_at IS NULL")
    int updateEmbedding512(String id, byte[] embedding512);
    @Query("UPDATE students SET embedding_512 = :embedding512, embedding_512_source_sha = :sourceSha WHERE student_id = :id")
    int updateEmbedding512WithSource(String id, byte[] embedding512, String sourceSha);
    @Query("SELECT student_id AS entity_id, 'students' AS user_type, full_name, photo_path, "
            + "embedding AS embedding_blob, 0 AS updated_at FROM students WHERE embedding IS NOT NULL AND deleted_at IS NULL "
            + "ORDER BY student_id")
    List<FaceEmbeddingEntity> getFaceEmbeddings();
    @Query("SELECT * FROM students WHERE embedding_512 IS NOT NULL AND deleted_at IS NULL ORDER BY student_id")
    List<StudentEntity> getStudentsWith512Embedding();
}
