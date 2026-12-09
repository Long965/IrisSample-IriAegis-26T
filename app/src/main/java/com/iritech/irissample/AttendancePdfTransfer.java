package com.iritech.irissample;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;

final class AttendancePdfTransfer {
    static void write(Context context,AttendancePdfRepository repository,AttendancePdfSnapshot snapshot,byte[] pdf,
                      CsvDocumentTransfer.Output destination,CsvDocumentTransfer.Guard lifecycle)throws IOException{
        CsvDocumentTransfer.Guard guard=()->lifecycle.active()&&repository.authorized();
        try(LocalOperationAudit audit=new LocalOperationAudit(context)){
            LocalOperationAudit.Operation operation=null;boolean success=false;
            try{
                synchronized(DatabaseWriteLock.class){CsvDocumentTransfer.require(guard);operation=audit.beginPdfExport(repository,snapshot.id,false);}
                CsvDocumentTransfer.require(guard);
                try(OutputStream out=destination.open()){
                    if(out==null)throw new IOException("PDF destination unavailable");
                    for(int start=0;start<pdf.length;start+=8192){CsvDocumentTransfer.require(guard);out.write(pdf,start,Math.min(8192,pdf.length-start));}
                    CsvDocumentTransfer.require(guard);out.flush();
                }
                CsvDocumentTransfer.require(guard);
                new AttendancePdfRegistry(context,repository).register(snapshot,AttendancePdfSnapshot.sha256(pdf));success=true;
            }finally{if(operation!=null)audit.finish(operation,success);}
        }
    }
    static void checksum(Context context,AttendancePdfRepository repository,String reportId,String digest,
                         CsvDocumentTransfer.Output destination,CsvDocumentTransfer.Guard lifecycle)throws IOException{
        if(!digest.matches("[0-9a-f]{64}"))throw new IllegalArgumentException();
        byte[] bytes=(digest+"  attendance_"+java.util.UUID.fromString(reportId)+".pdf\n").getBytes(StandardCharsets.US_ASCII);
        CsvDocumentTransfer.write(context,destination,()->lifecycle.active()&&repository.authorized(),
                audit->audit.beginPdfExport(repository,reportId,true),out->out.write(bytes));
    }
}
