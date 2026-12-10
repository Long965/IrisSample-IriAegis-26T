package com.iritech.irissample;

import android.graphics.Bitmap;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import java.io.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Actual lossless renderer/PDF bytes with explicitly synthetic data. No device or student records. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,application=android.app.Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class AttendancePdfRenderTest {
    @Test public void rendersAdvisoryGradeReportUsingExplicitSyntheticStatuses()throws Exception{
        java.util.List<AttendancePdfSnapshot.Row> rows=java.util.Arrays.asList(
                new AttendancePdfSnapshot.Row("DEMO-GRADE-A","Sinh viên giả lập — dữ liệu kiểm tra",10,5,2,1,1,1),
                new AttendancePdfSnapshot.Row("DEMO-GRADE-B","Sinh viên giả lập chưa có kết quả",4,0,0,0,0,4));
        var data=new AttendancePdfSnapshot("22222222-2222-3333-4444-555555555555","DEMO-GRADE","Môn giả lập — không phải hồ sơ thật","ĐƠN VỊ GIẢ LẬP","Điểm chỉ tham khảo",null,null,"FIXTURE",
                AttendancePdfSnapshot.Source.SERVER_SESSIONS,1796083200000L,20,rows);
        assertEquals(70d/9d,rows.get(0).grade(data.gradePolicy),.00001);
        assertNull(rows.get(1).grade(data.gradePolicy));
        byte[] pdf=new AttendancePdfRenderer(RuntimeEnvironment.getApplication(),data,()->true).render();
        java.io.File folder=new java.io.File(System.getProperty("user.dir"),"../output/pdf");assertTrue(folder.isDirectory()||folder.mkdirs());
        try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(folder,"grade-report-SYNTHETIC.pdf"))){out.write(pdf);}
    }
    @Test public void rendersVietnameseMultipageReportAndDecodableQr()throws Exception{
        List<AttendancePdfSnapshot.Row> rows=new ArrayList<>();for(int i=0;i<45;i++)rows.add(new AttendancePdfSnapshot.Row(String.format(Locale.ROOT,"DEMO-%03d",i),
                "Sinh viên giả lập số "+i+(i==3?" — Tên rất dài để kiểm tra tự xuống dòng và không chồng các cột trong báo cáo":""),5,i%2==0?4:5,0,0,i%2==0?1:0));
        var data=new AttendancePdfSnapshot("11111111-2222-3333-4444-555555555555","DEMO-PDF","Môn minh họa - không phải dữ liệu sinh viên",
                "ĐƠN VỊ GIẢ LẬP · BẢN KIỂM TRA BỐ CỤC","Học kỳ mẫu","2026-12-01","2026-12-31","FIXTURE-ACTOR",
                AttendancePdfSnapshot.Source.LOCAL_DAILY,1796083200000L,20,rows);
        byte[] pdf=new AttendancePdfRenderer(RuntimeEnvironment.getApplication(),data,()->true).render();
        assertTrue(new String(pdf,0,8,java.nio.charset.StandardCharsets.US_ASCII).startsWith("%PDF-1.4"));assertTrue(pdf.length>10000);
        File folder=new File(System.getProperty("pdf.preview.dir","build/pdf-preview"));assertTrue(folder.isDirectory()||folder.mkdirs());
        try(FileOutputStream out=new FileOutputStream(new File(folder,"local-report-SYNTHETIC.pdf"))){out.write(pdf);}
        try(FileOutputStream out=new FileOutputStream(new File(folder,"local-report-SYNTHETIC.pdf.sha256"))){out.write((AttendancePdfSnapshot.sha256(pdf)+"  local-report-SYNTHETIC.pdf\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));}
        Bitmap qr=AttendancePdfRenderer.qr(data.qrPayload(),280);int[] pixels=new int[qr.getWidth()*qr.getHeight()];qr.getPixels(pixels,0,qr.getWidth(),0,0,qr.getWidth(),qr.getHeight());
        String decoded=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(qr.getWidth(),qr.getHeight(),pixels)))).getText();qr.recycle();
        assertEquals(data.qrPayload(),decoded);
    }
}
