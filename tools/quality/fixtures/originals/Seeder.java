/* SPDX-License-Identifier: GPL-3.0-only */
package org.spotless.qa.origseed;

import android.app.Activity;
import android.os.Bundle;
import android.content.ContentValues;
import android.content.ContentUris;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.widget.TextView;
import java.io.*;
import java.security.MessageDigest;
import java.util.Arrays;

public final class Seeder extends Activity {
    static final String[] NAMES={"QA16.flac","QA24.flac","QAALAC.m4a","QAAAC.m4a","QAWave.wav","QABroken.flac"};
    static final String[] MIMES={"audio/flac","audio/flac","audio/mp4","audio/mp4","audio/wav","audio/flac"};
    private void status(String text) throws IOException {
        File tmp=new File(getFilesDir(),"seed-status.tmp"), dest=new File(getFilesDir(),"seed-status");
        try(FileOutputStream out=new FileOutputStream(tmp)){out.write((text+"\n").getBytes("UTF-8"));}
        if(!tmp.renameTo(dest))throw new IOException("status");
    }
    private static byte[] copy(InputStream in,OutputStream out) throws Exception {
        if(in==null)throw new IOException("no input");
        MessageDigest bytes=MessageDigest.getInstance("SHA-256");
        try(InputStream source=in){
            byte[] b=new byte[32768]; int n;
            while((n=source.read(b))!=-1){ if(out!=null)out.write(b,0,n);bytes.update(b,0,n); }
        }
        return bytes.digest();
    }
    private void prepare() throws Exception {
        String pkg=getPackageName();
        if(!"org.spotless.qa.origseed".equals(pkg))throw new IOException("wrong application");
        status("preparing_generated_files");
        long first=-1;
        Uri collection=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        for(int i=0;i<NAMES.length;i++){
            String name=NAMES[i],mime=MIMES[i];
            // The QA documents root exposes only these fixed originals, stored privately in ITS UID.
            File privateCopy=new File(getFilesDir(),name);byte[] expected;
            try(OutputStream o=new FileOutputStream(privateCopy)){expected=copy(getAssets().open(name),o);}
            ContentValues cv=new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME,name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE,mime);
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH,android.os.Environment.DIRECTORY_DOWNLOADS+"/");
            cv.put(MediaStore.MediaColumns.IS_PENDING,1);
            Uri u=getContentResolver().insert(collection,cv);
            if(u==null)throw new IOException("insert");
            try(OutputStream o=getContentResolver().openOutputStream(u)){
                if(o==null||!Arrays.equals(expected,copy(new FileInputStream(privateCopy),o)))throw new IOException("write");
            }
            cv.clear();cv.put(MediaStore.MediaColumns.IS_PENDING,0);
            if(getContentResolver().update(u,cv,null,null)!=1)throw new IOException("commit");
            boolean owned=false;String verdict="no row";
            for(int j=0;j<10 && !owned;j++){
                try(Cursor c=getContentResolver().query(u,new String[]{MediaStore.MediaColumns.SIZE,
                    MediaStore.MediaColumns.IS_PENDING,MediaStore.MediaColumns.OWNER_PACKAGE_NAME},null,null,null)){
                    if(c!=null && c.moveToFirst()){
                        boolean size=c.getLong(0)==privateCopy.length(),ready=c.getInt(1)==0,owner=pkg.equals(c.getString(2));
                        owned=size && ready && owner;verdict="size="+size+" committed="+ready+" ownPackage="+owner;
                    }
                }
                if(!owned)android.os.SystemClock.sleep(200);
            }
            if(!owned)throw new IOException("row-readback "+verdict);
            if(!Arrays.equals(expected,copy(getContentResolver().openInputStream(u),null)))throw new IOException("readback bytes");
            if(i==0)first=ContentUris.parseId(u);
            status("verified_generated_rows="+(i+1));
        }
        if(first<=0)throw new IOException("first ID");
        // Notify Files, but only real picker interaction will grant Spotless access.
        getContentResolver().notifyChange(android.provider.DocumentsContract.buildRootsUri("org.spotless.qa.origseed.documents"),null);
        status("published=6 firstId="+first+" fixtureUid="+android.os.Process.myUid());
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        TextView v=new TextView(this);v.setText("Preparing generated QA originals");setContentView(v);
        new Thread(new Runnable(){public void run(){
            try{prepare();}catch(Throwable e){
                try{status("seed_failure="+e.getClass().getSimpleName()+" "+(e.getMessage()==null?"":e.getMessage()));}catch(IOException ignored){}
            }finally{runOnUiThread(new Runnable(){public void run(){finish();}});}
        }}).start();
    }
}
