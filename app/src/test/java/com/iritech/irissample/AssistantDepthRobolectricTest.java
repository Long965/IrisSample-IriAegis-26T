package com.iritech.irissample;

import android.content.*;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=29,application=android.app.Application.class)
public class AssistantDepthRobolectricTest {
    private Context context;private DatabaseHelper db;
    @Before public void setup(){
        context=RuntimeEnvironment.getApplication();AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();context.getSharedPreferences("attendance_advisory_grades",0).edit().clear().commit();
        db=DatabaseHelper.getInstance(context);AuthorizedTestSession.start(context);
        String teacher=db.getAdminIdByEmail(AccessPolicy.email());db.createSubject("A","Android",null,teacher,null);db.createSubject("B","Android",null,teacher,null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S1','Synthetic')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S1','A')");
    }
    @After public void cleanup(){AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();context.deleteDatabase("attendance.db");}
    @Test public void weightsDoNotLeakAcrossCourseOrServerAccount(){
        AttendanceGradeSettings.save(context,"A",new AttendanceGradePolicy(1,.2,.1,0));
        assertEquals(.2,AttendanceGradeSettings.load(context,"A").late,0);
        assertEquals(.75,AttendanceGradeSettings.load(context,"B").late,0);
        AndroidSyncPrefs prefs=new AndroidSyncPrefs(context);prefs.setServerAccountId("another-synthetic-account");
        assertEquals(.75,AttendanceGradeSettings.load(context,"A").late,0);
    }
    @Test public void duplicateCourseNamesAreKeptAsSeparateChoices(){
        SmartSearchRepository repository=new SmartSearchRepository(context,ExistingStudentEnrollmentRepository.identity(context),db.getAdminRole(AccessPolicy.email()));
        java.util.List<SmartSearchEngine.Entry> courses=new java.util.ArrayList<>();
        for(var entry:repository.load())if(entry.kind==SmartSearchEngine.Kind.COURSE)courses.add(entry);
        assertEquals(2,SmartSearchEngine.search(courses,"Android").size());
        assertTrue(repository.enrolled("A","S1"));assertFalse(repository.enrolled("B","S1"));
    }
}
