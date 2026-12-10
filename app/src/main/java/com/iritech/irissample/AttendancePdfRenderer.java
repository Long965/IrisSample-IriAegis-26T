package com.iritech.irissample;

import android.content.Context;
import android.graphics.*;
import android.text.*;
import com.github.mikephil.charting.charts.BarChart;
import com.github.mikephil.charting.data.*;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import java.io.*;
import java.util.*;
import java.util.zip.DeflaterOutputStream;

/** Actual app layout, also rendered by the headless native-graphics visual test. A4, 144 dpi. */
final class AttendancePdfRenderer {
    private final Context context;
    private final AttendancePdfSnapshot data;
    private final CsvDocumentTransfer.Guard guard;
    private final List<PdfRasterDocument.Page> pages=new ArrayList<>();
    private final TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill=new Paint();
    private Bitmap page;
    private Canvas canvas;
    private float y;
    private int pageNumber;
    private static final int INK=Color.rgb(20,40,65),TEAL=Color.rgb(0,112,120),MUTED=Color.rgb(75,89,106);
    AttendancePdfRenderer(Context context,AttendancePdfSnapshot snapshot,CsvDocumentTransfer.Guard guard){this.context=context;data=snapshot;this.guard=guard;}
    private void check(){if(!guard.active()||Thread.currentThread().isInterrupted())throw new SecurityException("Report identity changed");}
    byte[] render()throws IOException{
        try{
            next();heading(data.school.isEmpty()?"BÁO CÁO CHUYÊN CẦN":data.school,18);
            if(!data.school.isEmpty())heading("BÁO CÁO CHUYÊN CẦN",17);
            paragraph(data.subject+(data.subjectName.isEmpty()?"":" · "+data.subjectName),12,INK,523);
            paragraph((data.period.isEmpty()?"Khoảng báo cáo":data.period)+": "+(data.from==null?"Đầu dữ liệu":data.from)+" — "+(data.to==null?"Cuối dữ liệu":data.to),10,MUTED,523);
            String time=new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm 'UTC'",Locale.ROOT){{setTimeZone(TimeZone.getTimeZone("UTC"));}}.format(new Date(data.created));
            paragraph("Người lập: "+data.actor+" · "+time,9,MUTED,523);y+=7;
            paragraph(data.source==AttendancePdfSnapshot.Source.LOCAL_DAILY
                    ?"LOCAL · Đếm ngày có ít nhất một bản ghi trong môn; dùng danh sách hiện tại. Thiếu bản ghi không đồng nghĩa vắng; không xác nhận danh sách lớp ở thời điểm quá khứ."
                    :"ONLINE · Các buổi đã mở và danh sách chốt lần mở đầu. Có mặt gồm đúng giờ và đi muộn. Chỉ ABSENT được tính vắng; có phép và chưa ghi nhận được tách riêng.",10,MUTED,523);
            long[] totals=data.totals();long denominator=0;for(long value:totals)denominator+=value;
            y+=6;heading("TỔNG QUAN",12);
            paragraph(data.rows.size()+" sinh viên · "+denominator+" lượt đối chiếu · Có ghi nhận: "+totals[0]
                    +" · "+(denominator==0?"Chưa có tỷ lệ":String.format(Locale.ROOT,"%.2f%%",100d*totals[0]/denominator)),11,INK,523);
            if(denominator>0){ensure(151);Bitmap chart=chart(totals);try{canvas.drawBitmap(chart,null,new RectF(36,y,559,y+145),null);}finally{chart.recycle();}y+=151;}
            y+=4;paragraph("Ngưỡng rà soát: "+String.format(Locale.ROOT,"%.1f%%",data.threshold)+" · Chỉ tham khảo, không phải quy định cấm thi.",10,MUTED,523);
            ensure(128);String qr=data.qrPayload();Bitmap code=qr(qr,280);try{canvas.drawBitmap(code,null,new RectF(36,y,154,y+118),null);}finally{code.recycle();}
            float qrTop=y;canvas.save();canvas.translate(172,y);
            textAt("MÃ KIỂM TRA DỮ LIỆU",0,0,11,TEAL,380);
            textAt("Mã báo cáo: "+data.id,0,20,8,INK,380);
            textAt("SHA-256 dữ liệu: "+data.dataDigest(),0,48,8,MUTED,380);
            textAt("QR không chứa hash của toàn bộ PDF. Đối chiếu file bằng SHA-256 được app lưu sau khi xuất hoặc file .sha256 độc lập. Đây không phải chữ ký số của trường.",0,78,8,MUTED,380);
            canvas.restore();y=qrTop+128;
            heading("DANH SÁCH CẦN RÀ SOÁT",12);
            boolean any=false;for(var row:data.rows)if(data.warning(row)){any=true;
                String text=row.id+(row.name.isEmpty()?"":" · "+row.name)+" — "+(data.source==AttendancePdfSnapshot.Source.LOCAL_DAILY?"thiếu bản ghi ":"vắng ")
                        +(data.source==AttendancePdfSnapshot.Source.LOCAL_DAILY?row.unrecorded:row.absent)+"/"+row.eligible;
                if(y+height(text,10,523)+7>780){next();heading("DANH SÁCH CẦN RÀ SOÁT - TIẾP",12);}
                paragraph(text,10,INK,523);
            }
            if(!any)paragraph("Chưa có trường hợp đạt ngưỡng rà soát trong dữ liệu báo cáo.",10,MUTED,523);
            heading("ĐIỂM CHUYÊN CẦN THAM KHẢO",12);
            paragraph(data.gradePolicy.description(),10,INK,523);
            paragraph("Điểm /10 = 10 × tổng trọng số / số buổi có kết quả. Chưa ghi nhận không nằm trong mẫu số. Điểm chưa hoàn chỉnh nếu còn buổi chưa ghi; không phải điểm chính thức. Local không đủ phân loại đúng giờ/muộn nên không tự quy đổi điểm.",10,MUTED,523);
            next();heading("BẢNG TỔNG HỢP SINH VIÊN",14);tableHeader();
            if(data.rows.isEmpty())paragraph("Chưa có sinh viên trong phạm vi báo cáo.",11,MUTED,523);
            int index=0;for(var row:data.rows){check();
                String label=row.id+(row.name.isEmpty()?"":"\n"+row.name)
                        +(row.onTime<0?"":"\nĐúng giờ "+row.onTime+" · Muộn "+row.late);
                float h=Math.max(32,height(label,9,164)+12);
                if(y+h>780){next();heading("BẢNG TỔNG HỢP · TIẾP",14);tableHeader();}
                fill.setColor(index++%2==0?Color.rgb(241,246,250):Color.WHITE);canvas.drawRect(36,y,559,y+h,fill);
                textAt(label,42,y+6,9,INK,164);
                Double score=row.grade(data.gradePolicy);
                String[] values={String.valueOf(row.eligible),String.valueOf(row.present),String.valueOf(row.absent),String.valueOf(row.excused),String.valueOf(row.unrecorded),row.percent()==null?"—":String.format(Locale.ROOT,"%.1f%%",row.percent()),score==null?"Chưa đủ dữ liệu":String.format(Locale.ROOT,"%.2f",score)};
                float[] xs={217,250,283,316,360,407,469};int[] widths={28,28,28,38,42,55,83};
                for(int i=0;i<values.length;i++)textAt(values[i],xs[i],y+8,9,INK,widths[i]);y+=h;
            }
            finish();return PdfRasterDocument.write(pages);
        }finally{if(page!=null){page.recycle();page=null;}}
    }
    private void tableHeader(){
        fill.setColor(INK);canvas.drawRect(36,y,559,y+37,fill);
        textAt("Mã / Họ tên",42,y+8,9,Color.WHITE,164);
        String[] labels={"Lượt","Có mặt","Vắng","Có phép","Chưa ghi","Tỷ lệ","Điểm /10"};float[] xs={217,250,283,316,360,407,469};int[] w={28,28,28,38,42,55,83};
        for(int i=0;i<labels.length;i++)textAt(labels[i],xs[i],y+8,8,Color.WHITE,w[i]);y+=37;
    }
    private void next()throws IOException{if(page!=null)finish();check();pageNumber++;if(pageNumber>150)throw new IOException("Too many pages");
        page=Bitmap.createBitmap(1190,1684,Bitmap.Config.ARGB_8888);canvas=new Canvas(page);canvas.drawColor(Color.WHITE);canvas.scale(2,2);y=36;
        fill.setColor(TEAL);canvas.drawRect(36,24,559,28,fill);
    }
    private void finish()throws IOException{
        check();textAt("IriAegis · "+data.id+" · Trang "+pageNumber,36,800,8,MUTED,523);
        ByteArrayOutputStream compressed=new ByteArrayOutputStream();
        try(DeflaterOutputStream zip=new DeflaterOutputStream(compressed)){
            int[] pixels=new int[page.getWidth()];byte[] rgb=new byte[page.getWidth()*3];
            for(int line=0;line<page.getHeight();line++){check();page.getPixels(pixels,0,pixels.length,0,line,pixels.length,1);
                for(int x=0;x<pixels.length;x++){rgb[x*3]=(byte)(pixels[x]>>16);rgb[x*3+1]=(byte)(pixels[x]>>8);rgb[x*3+2]=(byte)pixels[x];}zip.write(rgb);}
        }
        pages.add(new PdfRasterDocument.Page(page.getWidth(),page.getHeight(),compressed.toByteArray()));page.recycle();page=null;
    }
    private void ensure(float h)throws IOException{if(y+h>780)next();}
    private void heading(String text,float size)throws IOException{ensure(height(text,size,523)+12);paragraph(text,size,INK,523);y+=5;}
    private void paragraph(String text,float size,int color,int width)throws IOException{float h=height(text,size,width);ensure(h+5);textAt(text,36,y,size,color,width);y+=h+5;}
    private StaticLayout layout(String text,float size,int color,int width){paint.setTextSize(size);paint.setColor(color);paint.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
        return StaticLayout.Builder.obtain(text,0,text.length(),paint,width).setIncludePad(false).setLineSpacing(1,1.05f).build();}
    private float height(String text,float size,int width){return layout(text,size,INK,width).getHeight();}
    private void textAt(String text,float x,float top,float size,int color,int width){StaticLayout line=layout(text,size,color,width);canvas.save();canvas.translate(x,top);line.draw(canvas);canvas.restore();}
    private Bitmap chart(long[] totals){
        if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper()){
            java.util.concurrent.FutureTask<Bitmap> task=new java.util.concurrent.FutureTask<>(()->{check();return chart(totals);});
            new android.os.Handler(android.os.Looper.getMainLooper()).post(task);
            try{return task.get(10,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception error){task.cancel(false);throw new IllegalStateException("Chart unavailable",error);}
        }
        BarChart chart=new BarChart(context);chart.setBackgroundColor(Color.WHITE);List<BarEntry> entries=new ArrayList<>();for(int i=0;i<totals.length;i++)entries.add(new BarEntry(i,(float)totals[i]));
        BarDataSet set=new BarDataSet(entries,"Số lượt");set.setColor(TEAL);set.setValueTextSize(12);chart.setData(new BarData(set));chart.getDescription().setEnabled(false);
        chart.getAxisLeft().setAxisMinimum(0);chart.getAxisLeft().setGranularity(1);chart.getAxisRight().setEnabled(false);
        chart.getXAxis().setGranularity(1);chart.getXAxis().setPosition(com.github.mikephil.charting.components.XAxis.XAxisPosition.BOTTOM);
        String[] labels={"Có mặt","Vắng","Có phép","Chưa ghi"};chart.getXAxis().setValueFormatter(new com.github.mikephil.charting.formatter.IndexAxisValueFormatter(labels));
        chart.getLegend().setEnabled(false);chart.setTouchEnabled(false);chart.measure(android.view.View.MeasureSpec.makeMeasureSpec(1046,android.view.View.MeasureSpec.EXACTLY),android.view.View.MeasureSpec.makeMeasureSpec(290,android.view.View.MeasureSpec.EXACTLY));chart.layout(0,0,1046,290);
        Bitmap bitmap=Bitmap.createBitmap(1046,290,Bitmap.Config.ARGB_8888);chart.draw(new Canvas(bitmap));return bitmap;
    }
    static Bitmap qr(String payload,int size){
        try{BitMatrix matrix=new MultiFormatWriter().encode(payload,BarcodeFormat.QR_CODE,size,size);Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
            int[] row=new int[size];for(int y=0;y<size;y++){for(int x=0;x<size;x++)row[x]=matrix.get(x,y)?Color.BLACK:Color.WHITE;bitmap.setPixels(row,0,size,0,y,size,1);}return bitmap;
        }catch(WriterException error){throw new IllegalArgumentException("QR generation failed",error);}
    }
}
