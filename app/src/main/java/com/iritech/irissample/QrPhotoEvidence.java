package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;

/** Accept only this app's staged Student capture, never a caller-selected path. */
final class QrPhotoEvidence {
    static final int MAX_BYTES=2*1024*1024;
    private QrPhotoEvidence() { }
    private static File directory(Context context)throws IOException{
        File dir=new File(context.getCacheDir(),"student-qr-capture");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Capture cache unavailable");return dir;
    }
    static String stage(Context context,Bitmap bitmap)throws IOException{
        File file=File.createTempFile("temp_avatar_",".jpg",directory(context));
        try(OutputStream out=new FileOutputStream(file)){
            if(!bitmap.compress(Bitmap.CompressFormat.JPEG,90,out))throw new IOException("Capture unavailable");
        }catch(IOException|RuntimeException error){file.delete();throw error;}
        return file.getAbsolutePath();
    }
    private static File owned(Context context,String path)throws IOException{
        if(path==null)throw new IOException("Missing capture");File file=new File(path).getCanonicalFile();
        File parent=directory(context).getCanonicalFile();
        if(!parent.equals(file.getParentFile())||!file.getName().matches("temp_avatar_[A-Za-z0-9_-]+\\.jpg"))
            throw new IOException("Invalid capture path");
        return file;
    }
    static byte[] read(Context context,String path)throws IOException{
        File file=owned(context,path);long length=file.length();if(length<4||length>MAX_BYTES)throw new IOException("Invalid capture size");
        byte[] bytes=new byte[(int)length];try(InputStream in=new FileInputStream(file)){
            int offset=0,n;while(offset<bytes.length&&(n=in.read(bytes,offset,bytes.length-offset))>0)offset+=n;
            if(offset!=bytes.length||in.read()!=-1)throw new IOException("Capture changed");
        }
        if((bytes[0]&255)!=255||(bytes[1]&255)!=216)throw new IOException("Invalid JPEG");
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        if(options.outWidth<32||options.outHeight<32||options.outWidth>2000||options.outHeight>2000)throw new IOException("Invalid capture dimensions");
        return bytes;
    }
    static void delete(Context context,String path){try{owned(context,path).delete();}catch(IOException ignored){}}
}
