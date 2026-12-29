package com.iritech.irissample.flash;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class FlashEvaluatorTest {
    private static FlashEvaluator.Result evaluate(List<FlashPalette.Color> colors, List<FlashFrame> frames) {
        return FlashEvaluator.evaluate(colors,FlashFixtures.frame(1,1,null),frames);
    }
    private static List<FlashFrame> samples(List<FlashPalette.Color> colors) {
        List<FlashFrame> frames=new ArrayList<>();
        for(int i=0;i<colors.size();i++) frames.add(FlashFixtures.frame(i+2,i+2,colors.get(i)));
        return frames;
    }
    @Test public void syntheticThreeAndFourColorReflectionPass() {
        assertTrue(evaluate(FlashFixtures.THREE,samples(FlashFixtures.THREE)).passed);
        assertTrue(evaluate(FlashFixtures.FOUR,samples(FlashFixtures.FOUR)).passed);
    }
    @Test public void missingBaselineOrSamplesFail() {
        assertFalse(FlashEvaluator.evaluate(FlashFixtures.THREE,null,samples(FlashFixtures.THREE)).passed);
        assertFalse(evaluate(FlashFixtures.THREE,null).passed);
        assertFalse(evaluate(FlashFixtures.THREE,Collections.emptyList()).passed);
    }
    @Test public void wrongColorOrderAndUnrelatedReflectionFail() {
        List<FlashFrame> frames=Arrays.asList(FlashFixtures.frame(2,2,FlashFixtures.THREE.get(2)),
                FlashFixtures.frame(3,3,FlashFixtures.THREE.get(0)),FlashFixtures.frame(4,4,FlashFixtures.THREE.get(1)));
        assertFalse(evaluate(FlashFixtures.THREE,frames).passed);
    }
    @Test public void repeatedImageOldTimestampAndDimensionsFail() {
        List<FlashFrame> frames=samples(FlashFixtures.THREE);
        frames.set(1,FlashFixtures.frame(3,3,FlashFixtures.THREE.get(0)));
        assertFalse(evaluate(FlashFixtures.THREE,frames).passed);
        frames=samples(FlashFixtures.THREE); frames.set(0,FlashFixtures.frame(1,1,FlashFixtures.THREE.get(0)));
        assertFalse(evaluate(FlashFixtures.THREE,frames).passed);
        frames=samples(FlashFixtures.THREE); frames.set(0,FlashFixtures.frame(2,2,FlashFixtures.THREE.get(0),FlashFixtures.BOX,7,80,64,0,0));
        assertFalse(evaluate(FlashFixtures.THREE,frames).passed);
    }
    @Test public void faceMovementIdentityAndHeadPoseFail() {
        for(int variant=0;variant<3;variant++) {
            List<FlashFrame> frames=samples(FlashFixtures.THREE);
            frames.set(0,FlashFixtures.frame(2,2,FlashFixtures.THREE.get(0),
                    variant==0?new FlashFrame.Box(.05,.05,.5,.5):FlashFixtures.BOX,
                    variant==1?8:7,64,64,0,variant==2?13:0));
            assertFalse(evaluate(FlashFixtures.THREE,frames).passed);
        }
    }
    private static double[][] shifted(List<FlashPalette.Color> colors,double amplitude) {
        double[][] values=new double[colors.size()][3];
        for(int i=0;i<colors.size();i++) {
            double[] direction=FlashEvaluator.centeredUnitRgb(colors.get(i));
            for(int j=0;j<3;j++) values[i][j]=100+amplitude*direction[j];
        }
        return values;
    }
    private static FlashEvaluator.Result optical(double[][] faces,double[][] background) {
        return FlashEvaluator.evaluateRgb(FlashFixtures.THREE,new double[]{100,100,100},new double[]{100,100,100},faces,background);
    }
    @Test public void sourceMathProjectionAndThresholdsPreserved() {
        double[][] neutral=shifted(FlashFixtures.THREE,0);
        FlashEvaluator.Result result=optical(shifted(FlashFixtures.THREE,2),neutral);
        assertTrue(result.passed); assertEquals(2,result.shift,1e-10);
        assertFalse(optical(shifted(FlashFixtures.THREE,.349),neutral).passed);
        assertTrue(optical(shifted(FlashFixtures.THREE,.351),neutral).passed);
        assertFalse(optical(shifted(FlashFixtures.THREE,1),shifted(FlashFixtures.THREE,8)).passed);
    }
    @Test public void twoOfThreeAndThreeOfFourRequired() {
        double[][] faces=shifted(FlashFixtures.THREE,2),bg=shifted(FlashFixtures.THREE,0);
        faces[0]=new double[]{100,100,100}; assertTrue(optical(faces,bg).passed);
        faces[1]=new double[]{100,100,100}; assertFalse(optical(faces,bg).passed);
        double[][] four=shifted(FlashFixtures.FOUR,2),fourBg=shifted(FlashFixtures.FOUR,0);
        four[0]=new double[]{100,100,100};
        assertTrue(FlashEvaluator.evaluateRgb(FlashFixtures.FOUR,new double[]{100,100,100},new double[]{100,100,100},four,fourBg).passed);
        four[1]=new double[]{100,100,100};
        assertFalse(FlashEvaluator.evaluateRgb(FlashFixtures.FOUR,new double[]{100,100,100},new double[]{100,100,100},four,fourBg).passed);
    }
    @Test public void glareNaNInfinityAndOutOfRangeFail() {
        double[][] bg=shifted(FlashFixtures.THREE,0);
        assertFalse(optical(new double[][]{{250,250,250},{250,250,250},{250,250,250}},bg).passed);
        for(double value:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,-1,256}) {
            double[][] face=shifted(FlashFixtures.THREE,2); face[0][0]=value;
            assertFalse(optical(face,bg).passed);
        }
        assertFalse(FlashEvaluator.evaluateRgb(FlashFixtures.THREE,null,new double[]{0,0,0},bg,bg).passed);
    }
}
