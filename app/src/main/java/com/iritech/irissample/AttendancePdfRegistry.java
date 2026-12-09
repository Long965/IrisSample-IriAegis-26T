package com.iritech.irissample;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;
import org.json.*;

/** Device-local original-file fingerprints. Not a school signature or a server authority. */
final class AttendancePdfRegistry {
    private final Context context;
    private final AttendancePdfRepository repository;
    AttendancePdfRegistry(Context context,AttendancePdfRepository repository){this.context=context.getApplicationContext();this.repository=repository;}
    private File file(String id)throws IOException{
        String normalized=UUID.fromString(id).toString();File folder=new File(context.getNoBackupFilesDir(),"report-fingerprints/"+repository.registryScope());
        if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException("Registry unavailable");return new File(folder,normalized+".json");
    }
    void register(AttendancePdfSnapshot snapshot,String fileDigest)throws IOException{
        if(!fileDigest.matches("[0-9a-f]{64}")||!repository.subject.equals(snapshot.subject))throw new IllegalArgumentException();
        synchronized(DatabaseWriteLock.class){repository.require();AtomicFile target=new AtomicFile(file(snapshot.id));
            if(target.getBaseFile().exists())throw new IOException("Report already registered");FileOutputStream out=null;
            try{JSONObject row=new JSONObject();row.put("version",1);row.put("id",snapshot.id);row.put("subject",snapshot.subject);
                row.put("data_sha256",snapshot.dataDigest());row.put("file_sha256",fileDigest);row.put("created",snapshot.created);
                out=target.startWrite();out.write(row.toString().getBytes(StandardCharsets.UTF_8));repository.require();target.finishWrite(out);out=null;
            }catch(JSONException error){throw new IOException("Invalid registry data",error);}
            finally{if(out!=null)target.failWrite(out);}
        }
    }
    enum Verdict { MATCH, DIFFERENT, UNKNOWN }
    Verdict verify(String id,InputStream input,CsvDocumentTransfer.Guard guard)throws IOException{
        String actual=digest(input,guard);repository.require();
        synchronized(DatabaseWriteLock.class){repository.require();File path=file(id);if(!path.exists())return Verdict.UNKNOWN;
            try(InputStream in=new AtomicFile(path).openRead()){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[1024];int n;
                while((n=in.read(buffer))!=-1){if(bytes.size()+n>4096)throw new IOException("Invalid registry");bytes.write(buffer,0,n);}
                JSONObject row=new JSONObject(bytes.toString("UTF-8"));if(row.getInt("version")!=1||!id.equals(row.getString("id"))||!repository.subject.equals(row.getString("subject")))throw new IOException("Invalid registry");
                return actual.equals(row.getString("file_sha256"))?Verdict.MATCH:Verdict.DIFFERENT;
            }catch(JSONException error){throw new IOException("Invalid registry",error);}
        }
    }
    static String digest(InputStream input,CsvDocumentTransfer.Guard guard)throws IOException{
        if(input==null)throw new IOException("Missing PDF");
        try{MessageDigest hash=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[8192];int n;long length=0;
            while((n=input.read(buffer))!=-1){if(!guard.active()||Thread.currentThread().isInterrupted())throw new SecurityException();
                if((length+=n)>PdfRasterDocument.MAX_BYTES)throw new IOException("PDF too large");hash.update(buffer,0,n);}
            if(!guard.active())throw new SecurityException();return AttendancePdfSnapshot.hex(hash.digest());
        }catch(java.security.NoSuchAlgorithmException error){throw new IllegalStateException(error);}
    }
}
