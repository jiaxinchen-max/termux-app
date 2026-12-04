package com.termux.app;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Test-APK-only receiver; runs under the test package's independent UID. */
public final class IdeOpenWithProbeActivity extends Activity {
    public static final String ACTION="com.termux.test.IDE_OPEN_WITH_PROBE";
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);Intent report=new Intent(ACTION).setPackage("com.termux");Uri uri=getIntent().getData();
        try {
            report.putExtra("uid",android.os.Process.myUid()).putExtra("uri",uri.toString());
            try(Cursor cursor=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
                if(!cursor.moveToFirst())throw new IOException("No metadata");report.putExtra("name",cursor.getString(0)).putExtra("bytes",cursor.getLong(1));
            }
            try(InputStream input=getContentResolver().openInputStream(uri);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[1024];int n;while((n=input.read(buffer))!=-1){bytes.write(buffer,0,n);if(bytes.size()>4096)throw new IOException("Probe input too large");}
                report.putExtra("text",new String(bytes.toByteArray(),StandardCharsets.UTF_8));
            }
            boolean writeDenied=false;try(ParcelFileDescriptor ignored=getContentResolver().openFileDescriptor(uri,"w")){}catch(SecurityException expected){writeDenied=true;}
            Uri other=uri.buildUpon().path(uri.getPath().substring(0,uri.getPath().lastIndexOf('/')+1)+"Other.txt").build();
            boolean siblingDenied=false;try(InputStream ignored=getContentResolver().openInputStream(other)){}catch(SecurityException expected){siblingDenied=true;}
            report.putExtra("write_denied",writeDenied).putExtra("sibling_read_denied",siblingDenied);
        } catch(Exception error){report.putExtra("error",error.toString());}
        finally{sendBroadcast(report);finish();}
    }
}
