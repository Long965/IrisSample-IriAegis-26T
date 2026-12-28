package com.iritech.irissample;

import android.content.*;
import androidx.work.Data;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.model.SyncResult;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=29)
public class ScheduleSyncRobolectricTest {
    Context c;DatabaseHelper db;AndroidSyncPrefs prefs;
    @Before public void setup(){
        c=RuntimeEnvironment.getApplication();AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();c.deleteDatabase("attendance.db");
        for(String p:new String[]{"attendance_sync_preferences","smart_schedule","sync_center_history","login_session"})c.getSharedPreferences(p,0).edit().clear().commit();
        prefs=new AndroidSyncPrefs(c);prefs.setServerMode(false);prefs.setScopeInvalid(false);prefs.setAccountTransitionPending(false);
        db=DatabaseHelper.getInstance(c);
        db.getWritableDatabase().execSQL("INSERT INTO admin(admin_id,email,password,full_name,role,admin_code) VALUES('T','teacher@example.invalid','fixture','Teacher','ADMIN','T'),('O','other@example.invalid','fixture','Other','ADMIN','O'),('S','super@example.invalid','fixture','Super','SUPER_ADMIN','S')");
        db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name,time_slot,instructor_id,semester_start_date,semester_end_date) VALUES('A','Own','Thứ 2 - 7:00 đến 9:00','T','01/12/2026','31/12/2026'),('B','Other','Thứ 2 - 7:00 đến 9:00','O','01/12/2026','31/12/2026')");
        AccessPolicy.signIn("teacher@example.invalid");
    }
    @After public void cleanup(){AccessPolicy.signOut();FaceDatabase.closeInstance();DatabaseHelper.resetInstance();c.deleteDatabase("attendance.db");}
    SmartScheduleRepository schedule(){return new SmartScheduleRepository(c,ExistingStudentEnrollmentRepository.identity(c));}
    SyncCenterRepository center(){return new SyncCenterRepository(c,ExistingStudentEnrollmentRepository.identity(c));}
    void online(){prefs.setServerMode(true);prefs.setServerUrl("https://example.invalid/");prefs.setServerAccountId("T");prefs.setScopeSignature("teacher:T");prefs.setAuthToken("synthetic-test-token");}
    void outbox(String uuid,String status){db.getWritableDatabase().execSQL("INSERT INTO sync_outbox(uuid,table_name,operation,updated_at,status,last_error) VALUES(?,'students','UPDATE',1,?,'PRIVATE ERROR NEVER DISPLAY')",new Object[]{uuid,status});}
    Data reminder(String kind){String scope=SmartScheduleReminders.scope(c);c.getSharedPreferences("smart_schedule",0).edit().putBoolean(scope,true).commit();return new Data.Builder().putString("scope",scope).putString("subject","A").putString("kind",kind).putLong("start",SmartSchedulePlannerTest.time("2026-12-07 07:00")).putLong("end",SmartSchedulePlannerTest.time("2026-12-07 09:00")).build();}
    @Test public void scheduleOnlyIncludesOwnAssignmentsEvenForSuperAdmin(){assertEquals("A",schedule().load(SmartSchedulePlannerTest.time("2026-12-07 07:30"),1).get(0).course.id);AccessPolicy.signIn("super@example.invalid");assertTrue(schedule().load(SmartSchedulePlannerTest.time("2026-12-07 07:30"),1).isEmpty());}
    @Test public void scheduleRevocationAndLogoutInvalidateCapturedIdentity(){SmartScheduleRepository r=schedule();AccessPolicy.signOut();assertFalse(r.authorized());AccessPolicy.signIn("teacher@example.invalid");assertFalse(r.authorized());}
    @Test public void assignmentChangeRemovesCard(){db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id='O' WHERE subject_id='A'");assertTrue(schedule().load(SmartSchedulePlannerTest.time("2026-12-07 07:30"),1).isEmpty());}
    @Test public void navigationUsesExistingLocalAndOnlineProtectedScreens(){assertEquals(StudentListActivity.class.getName(),SmartScheduleRepository.destination(c,"A").getComponent().getClassName());online();assertEquals(StudentListActivity.class.getName(),SmartScheduleRepository.destination(c,"A").getComponent().getClassName());}
    @Test(expected=SecurityException.class) public void cannotNavigateToOtherTeachersAttendance(){SmartScheduleRepository.destination(c,"B");}
    @Test public void reminderWindowRejectsEarlyLateAndExpiredPreClass(){Data d=reminder("before");assertTrue(SmartScheduleWorker.eligible(c,d,SmartSchedulePlannerTest.time("2026-12-07 06:50")));assertFalse(SmartScheduleWorker.eligible(c,d,SmartSchedulePlannerTest.time("2026-12-07 06:49")));assertFalse(SmartScheduleWorker.eligible(c,d,SmartSchedulePlannerTest.time("2026-12-07 07:00")));}
    @Test public void customLeadTimeMovesPreClassReminderAndDropsOldPlans(){Data d=reminder("before");c.getSharedPreferences("smart_schedule",0).edit().putInt("lead_minutes",30).commit();assertEquals(30,SmartScheduleReminders.lead(c));assertFalse(SmartScheduleWorker.eligible(c,d,SmartSchedulePlannerTest.time("2026-12-07 06:50")));Data l=new Data.Builder().putAll(d).putInt("lead",30).build();assertTrue(SmartScheduleWorker.eligible(c,l,SmartSchedulePlannerTest.time("2026-12-07 06:30")));assertFalse(SmartScheduleWorker.eligible(c,l,SmartSchedulePlannerTest.time("2026-12-07 06:29")));c.getSharedPreferences("smart_schedule",0).edit().putInt("lead_minutes",7).commit();assertEquals(10,SmartScheduleReminders.lead(c));assertThrows(IllegalArgumentException.class,()->SmartScheduleReminders.setLead(c,7));}
    @Test public void endReminderAndTimetableChangesAreRechecked(){Data d=reminder("end");assertTrue(SmartScheduleWorker.eligible(c,d,SmartSchedulePlannerTest.time("2026-12-07 09:05")));assertFalse(SmartScheduleWorker.eligible(c,d,SmartSchedulePlannerTest.time("2026-12-07 09:11")));db.getWritableDatabase().execSQL("UPDATE subjects SET time_slot='Thứ 2 - 8:00 đến 10:00' WHERE subject_id='A'");assertFalse(SmartScheduleWorker.eligible(c,d,SmartSchedulePlannerTest.time("2026-12-07 09:05")));}
    @Test public void remindersFailAfterDisableOrServerScopeSwitch(){Data d=reminder("before");c.getSharedPreferences("smart_schedule",0).edit().clear().commit();assertFalse(SmartScheduleWorker.eligible(c,d,SmartSchedulePlannerTest.time("2026-12-07 06:50")));online();assertFalse(SmartScheduleWorker.eligible(c,d,SmartSchedulePlannerTest.time("2026-12-07 06:50")));}
    @Test public void reminderIsNotPostedAfterLogoutDuringReportSending(){
        android.app.NotificationManager manager=(android.app.NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
        SmartScheduleReminders.channel(c);
        android.app.Notification notification=new androidx.core.app.NotificationCompat.Builder(c,SmartScheduleReminders.CHANNEL)
                .setSmallIcon(R.drawable.ic_modern_course).setContentTitle("Synthetic course").build();
        String scope=SmartScheduleReminders.scope(c);
        SmartScheduleWorker.post(c,scope,manager,7,notification);
        assertEquals(1,Shadows.shadowOf(manager).size());
        ServerSessionCoordinator.logout(c);
        SmartScheduleWorker.post(c,scope,manager,7,notification);
        assertEquals(0,Shadows.shadowOf(manager).size());
    }
    @Test public void reminderPreferenceSurvivesNewSessionButNotOtherUsers() {
        online();
        SmartScheduleReminders.remember(c, true);
        String previous = SmartScheduleReminders.scope(c);
        prefs.clearAuthSession();
        assertNull(SmartScheduleReminders.scope(c));
        online();
        assertFalse(SmartScheduleReminders.enabled(c, previous));
        assertTrue(SmartScheduleReminders.enabled(c, SmartScheduleReminders.scope(c)));
        prefs.setServerAccountId("O");
        AccessPolicy.signIn("other@example.invalid");
        assertFalse(SmartScheduleReminders.enabled(c, SmartScheduleReminders.scope(c)));
    }
    @Test public void backgroundBindingSurvivesProcessIdentityButNotLogoutOrNewLogin(){AccessPolicy.saveSession(c);String before=SmartScheduleReminders.scope(c);AccessPolicy.signOut();assertEquals(before,SmartScheduleReminders.scope(c));c.getSharedPreferences("login_session",0).edit().clear().commit();assertNull(SmartScheduleReminders.scope(c));AccessPolicy.signIn("teacher@example.invalid");assertNotEquals(before,SmartScheduleReminders.scope(c));}
    @Test public void countsAreRealAndReadDoesNotResetFailedOrMutateQueue(){online();db.getWritableDatabase().execSQL("DELETE FROM sync_outbox");outbox("u1","PENDING");outbox("u2","FAILED");db.getWritableDatabase().execSQL("INSERT INTO sync_deferred(seq,change_json) VALUES(1,'{}')");SyncCenterRepository.Snapshot s=center().load();assertEquals(1,s.pending);assertEquals(1,s.failed);assertEquals(1,s.deferred);assertEquals(2,SyncCenterRepository.count(db.getReadableDatabase(),"SELECT count(*) FROM sync_outbox"));assertEquals(1,center().load().failed);}
    @Test public void localModeDoesNotAdvertiseServerPendingRows(){db.getWritableDatabase().execSQL("DELETE FROM sync_outbox");outbox("u1","PENDING");SyncCenterRepository.Snapshot s=center().load();assertFalse(s.online);assertEquals(0,s.pending);assertEquals(1,SyncCenterRepository.count(db.getReadableDatabase(),"SELECT count(*) FROM sync_outbox"));}
    @Test public void endedClassRemainsReachableForReviewReminder(){long now=SmartSchedulePlannerTest.time("2026-12-07 09:05");assertEquals("A",schedule().panel(now,true).get(0).course.id);assertEquals(SmartSchedulePlannerTest.time("2026-12-07 09:00"),schedule().panel(now,true).get(0).end);for(SmartSchedulePlanner.Occurrence row:schedule().panel(now,false))assertTrue(row.start>now);assertEquals(SmartSchedulePlannerTest.time("2026-12-14 07:00"),schedule().panel(now,false).get(0).start);}
    @Test public void dashboardIncludesNextDayClassWithinNextHour(){db.getWritableDatabase().execSQL("UPDATE subjects SET time_slot='Thứ 3 - 0:10 đến 1:10' WHERE subject_id='A'");assertEquals(SmartSchedulePlannerTest.time("2026-12-08 00:10"),schedule().panel(SmartSchedulePlannerTest.time("2026-12-07 23:30"),false).get(0).start);}
    @Test public void blockedReminderChannelIsReported(){android.app.NotificationManager manager=(android.app.NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);manager.createNotificationChannel(new android.app.NotificationChannel(SmartScheduleReminders.CHANNEL,"Test",android.app.NotificationManager.IMPORTANCE_NONE));assertFalse(SmartScheduleReminders.notificationsAllowed(c));}
    void student(String id,String uuid,String course){db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name,uuid) VALUES(?,?,?)",new Object[]{id,"Synthetic "+id,uuid});db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES(?,?)",new Object[]{id,course});}
    void deferred(long seq,String uuid){db.getWritableDatabase().execSQL("INSERT INTO sync_deferred(seq,change_json) VALUES(?,?)",new Object[]{seq,"{\"uuid\":\""+uuid+"\",\"table_name\":\"students\",\"payload\":{\"ignored\":\"private-placeholder\"}}"});}
    @Test public void historyIsBoundedRedactedAndIsolatedByAccount() throws Exception {online();for(int i=0;i<35;i++)SyncCenterHistory.finish(c,SyncCenterHistory.begin(c),SyncResult.error(SyncResult.ErrorType.AUTH_ERROR,"PRIVATE ERROR NEVER DISPLAY"));JSONArray h=center().load().history;assertEquals(30,h.length());assertFalse(h.toString().contains("PRIVATE"));assertFalse(h.toString().contains("synthetic-test-token"));prefs.setServerAccountId("O");assertEquals(0,center().load().history.length());}
    @Test public void resultFromPriorIdentityCannotEnterNewAccountHistory(){online();SyncCenterHistory.Ticket ticket=SyncCenterHistory.begin(c);prefs.setServerAccountId("O");SyncCenterHistory.finish(c,ticket,SyncResult.success(3,4,0));assertEquals(0,center().load().history.length());}
    @Test public void staleCenterIdentityIsDeniedOnScopeChange(){online();SyncCenterRepository r=center();prefs.setScopeSignature("other");assertFalse(r.authorized());try{r.load();fail();}catch(SecurityException expected){}}
    @Test public void entryScreensDenyMissingIdentity(){try(org.robolectric.android.controller.ActivityController<SyncCenterActivity> a=Robolectric.buildActivity(SyncCenterActivity.class).create()){assertTrue(a.get().isFinishing());}try(org.robolectric.android.controller.ActivityController<SmartScheduleActivity> a=Robolectric.buildActivity(SmartScheduleActivity.class).create()){assertTrue(a.get().isFinishing());}}
}
