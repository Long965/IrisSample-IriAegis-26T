package com.iritech.irissample;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/** APP-GUI-NEW-001: every layout is portrait only, so no app screen may follow the sensor. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PortraitOrientationRobolectricTest {
    @Test public void everyAppScreenIsLockedToPortrait() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ActivityInfo[] activities = context.getPackageManager()
                .getPackageInfo(context.getPackageName(), PackageManager.GET_ACTIVITIES).activities;
        int checked = 0;
        List<String> rotating = new ArrayList<>();
        for (ActivityInfo activity : activities) {
            if (!activity.name.startsWith("com.iritech.irissample.")) continue;
            checked++;
            if (activity.screenOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT) {
                rotating.add(activity.name.substring(activity.name.lastIndexOf('.') + 1));
            }
        }
        assertTrue("No app activity found", checked > 10);
        assertEquals("Screens that still rotate", new ArrayList<String>(), rotating);
    }
}
