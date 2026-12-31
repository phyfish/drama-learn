package com.fongmi.android.tv.study;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LandStudyLayoutPolicyTest {

    @Test public void videoAndPanelWidthsMatchWebRatioAndSumExactly() {
        assertEquals(707, StudyLayoutPolicy.landStudyVideoWidthPx(1000));
        assertEquals(293, StudyLayoutPolicy.landStudyPanelWidthPx(1000));
        for (int total : new int[]{320, 640, 1080, 1920, 2340, 2560, 321}) {
            int v = StudyLayoutPolicy.landStudyVideoWidthPx(total);
            int p = StudyLayoutPolicy.landStudyPanelWidthPx(total);
            assertEquals(total, v + p);
            assertTrue(v > p);
            assertTrue(Math.abs(v / (double) total - 0.707) < 0.01);
        }
        assertEquals(0, StudyLayoutPolicy.landStudyVideoWidthPx(0));
        assertEquals(0, StudyLayoutPolicy.landStudyPanelWidthPx(0));
        assertEquals(0, StudyLayoutPolicy.landStudyVideoWidthPx(-5));
    }

    @Test public void availabilityRequiresLandscapeFullscreenAndNormalPlayback() {
        assertTrue(StudyLayoutPolicy.shouldUseLandStudySplit(true, true, false, false, false, false));
        assertFalse(StudyLayoutPolicy.shouldUseLandStudySplit(false, true, false, false, false, false));
        assertFalse(StudyLayoutPolicy.shouldUseLandStudySplit(true, false, false, false, false, false));
        assertFalse(StudyLayoutPolicy.shouldUseLandStudySplit(true, true, true, false, false, false));
        assertFalse(StudyLayoutPolicy.shouldUseLandStudySplit(true, true, false, true, false, false));
        assertFalse(StudyLayoutPolicy.shouldUseLandStudySplit(true, true, false, false, true, false));
        assertFalse(StudyLayoutPolicy.shouldUseLandStudySplit(true, true, false, false, false, true));
    }
}
