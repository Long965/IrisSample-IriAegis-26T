package com.iritech.irissample;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small platform-independent PDF container for lossless rendered pages. No fonts or file paths embedded. */
final class PdfRasterDocument {
    static final int MAX_BYTES=20*1024*1024;
    static final class Page {
        final int width,height;final byte[] rgbDeflated;
        Page(int width,int height,byte[] compressed){
            if(width<1||height<1||width>3000||height>4500||compressed==null||compressed.length<1)throw new IllegalArgumentException();
            this.width=width;this.height=height;rgbDeflated=compressed;
        }
    }
    static byte[] write(List<Page> pages)throws IOException{
        if(pages==null||pages.isEmpty()||pages.size()>150)throw new IllegalArgumentException();
        ByteArrayOutputStream out=new ByteArrayOutputStream();List<Integer> offsets=new ArrayList<>();offsets.add(0);
        ascii(out,"%PDF-1.4\n%IriAegis\n");object(out,offsets,1,"<< /Type /Catalog /Pages 2 0 R >>");
        StringBuilder kids=new StringBuilder();for(int i=0;i<pages.size();i++)kids.append(3+i*3).append(" 0 R ");
        object(out,offsets,2,"<< /Type /Pages /Count "+pages.size()+" /Kids ["+kids+"] >>");
        for(int i=0;i<pages.size();i++){
            Page page=pages.get(i);int n=3+i*3;
            object(out,offsets,n,"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /XObject << /Im "+(n+2)+" 0 R >> >> /Contents "+(n+1)+" 0 R >>");
            byte[] commands="q\n595 0 0 842 0 0 cm\n/Im Do\nQ\n".getBytes(StandardCharsets.US_ASCII);
            stream(out,offsets,n+1,"",commands);
            stream(out,offsets,n+2,"/Type /XObject /Subtype /Image /Width "+page.width+" /Height "+page.height+" /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /FlateDecode ",page.rgbDeflated);
            if(out.size()>MAX_BYTES)throw new IOException("PDF too large");
        }
        int xref=out.size();ascii(out,"xref\n0 "+offsets.size()+"\n0000000000 65535 f \n");
        for(int i=1;i<offsets.size();i++)ascii(out,String.format(Locale.ROOT,"%010d 00000 n \n",offsets.get(i)));
        ascii(out,"trailer\n<< /Size "+offsets.size()+" /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n");
        return out.toByteArray();
    }
    private static void object(ByteArrayOutputStream out,List<Integer> offsets,int id,String value)throws IOException{
        offsets.add(out.size());ascii(out,id+" 0 obj\n"+value+"\nendobj\n");
    }
    private static void stream(ByteArrayOutputStream out,List<Integer> offsets,int id,String extra,byte[] bytes)throws IOException{
        offsets.add(out.size());ascii(out,id+" 0 obj\n<< "+extra+"/Length "+bytes.length+" >>\nstream\n");out.write(bytes);ascii(out,"\nendstream\nendobj\n");
    }
    private static void ascii(ByteArrayOutputStream out,String value)throws IOException{out.write(value.getBytes(StandardCharsets.US_ASCII));}
}
