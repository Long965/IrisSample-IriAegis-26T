package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import android.database.Cursor;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.database.face.Mbf512Candidate;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.ArrayList;
import java.util.List;

final class GroupFaceRepository {
    private final Context context;
    private final String subject;
    private final ExistingStudentEnrollmentRepository identity;

    GroupFaceRepository(Context context, String subject, Bundle captured) {
        this.context = context.getApplicationContext(); this.subject = subject;
        identity = new ExistingStudentEnrollmentRepository(this.context, subject, captured);
    }

    boolean authorized() {
        return subject != null && !subject.isEmpty() && identity.sameIdentity()
                && !new AndroidSyncPrefs(context).isServerMode()
                && AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.ATTENDANCE, subject);
    }

    boolean enrolled(String id) {
        if (!authorized() || id == null) return false;
        try (Cursor row = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                "SELECT 1 FROM students st JOIN enrollments e ON e.student_id=st.student_id "
                        + "WHERE st.deleted_at IS NULL AND st.student_id=? AND e.subject_id=?", new String[]{id, subject})) {
            return row.moveToFirst();
        }
    }

    boolean recordVerified(String id) {
        return recordVerified(id,"GROUP_FACE");
    }
    boolean recordVerified(String id,String kind) {
        synchronized (DatabaseWriteLock.class) {
            if (!enrolled(id)) return false;
            var db=DatabaseHelper.getInstance(context).getWritableDatabase();db.beginTransaction();
            try {
                if(!AttendanceRecorder.record(context,id,subject))return false;
                LocalAttendanceBridge.capture(context,db,id,subject,kind);
                db.setTransactionSuccessful();return true;
            }finally{db.endTransaction();}
        }
    }

    List<Mbf512Candidate> candidates() {
        List<String[]> roster = new ArrayList<>();
        synchronized (DatabaseWriteLock.class) {
            if (!authorized()) throw new SecurityException();
            try (Cursor rows = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                    "SELECT st.student_id,st.full_name FROM students st JOIN enrollments e "
                            + "ON e.student_id=st.student_id WHERE st.deleted_at IS NULL AND e.subject_id=? "
                            + "ORDER BY st.student_id", new String[]{subject})) {
                while (rows.moveToNext()) roster.add(new String[]{rows.getString(0), rows.getString(1)});
            }
        }
        List<Mbf512Candidate> result = new ArrayList<>();
        FaceRepository faces = FaceRepository.getInstance(context);
        for (String[] row : roster) {
            float[] vector = faces.getEmbedding512(row[0]);
            if (Mbf512SimilarityCalculator.isValidEmbedding(vector)) result.add(new Mbf512Candidate(row[0], row[1], vector));
        }
        if (!authorized()) throw new SecurityException();
        return result;
    }
}
