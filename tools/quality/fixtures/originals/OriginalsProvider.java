/* SPDX-License-Identifier: GPL-3.0-only */
package org.spotless.qa.origseed;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import java.io.File;
import java.io.FileNotFoundException;

public final class OriginalsProvider extends DocumentsProvider {
    private static final String ROOT="synthetic-root";
    private static final String TITLE="Seeded audio originals";
    private static final String[] DOC={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE,Document.COLUMN_LAST_MODIFIED,Document.COLUMN_FLAGS};
    private static final String[] ROOTS={Root.COLUMN_ROOT_ID,Root.COLUMN_DOCUMENT_ID,Root.COLUMN_FLAGS,Root.COLUMN_TITLE,Root.COLUMN_ICON,Root.COLUMN_MIME_TYPES};
    @Override public boolean onCreate(){return true;}
    private static int index(String id){
        for(int i=0;i<Seeder.NAMES.length;i++)if(Seeder.NAMES[i].equals(id))return i;
        return -1;
    }
    private static void row(MatrixCursor c, Object... kv){
        Object[] vals=new Object[c.getColumnCount()];
        for(int i=0;i<kv.length;i+=2){int n=c.getColumnIndex((String)kv[i]);if(n>=0)vals[n]=kv[i+1];}
        c.addRow(vals);
    }
    @Override public Cursor queryRoots(String[] projection){
        MatrixCursor c=new MatrixCursor(projection==null?ROOTS:projection);
        row(c,Root.COLUMN_ROOT_ID,ROOT,Root.COLUMN_DOCUMENT_ID,ROOT,Root.COLUMN_FLAGS,Root.FLAG_LOCAL_ONLY|Root.FLAG_SUPPORTS_IS_CHILD,
            Root.COLUMN_TITLE,TITLE,Root.COLUMN_ICON,android.R.drawable.ic_media_play,Root.COLUMN_MIME_TYPES,"audio/*");
        return c;
    }
    private void document(MatrixCursor c,String id) throws FileNotFoundException{
        int i=index(id);boolean dir=ROOT.equals(id);
        if(!dir && i<0)throw new FileNotFoundException();
        File f=dir?null:new File(getContext().getFilesDir(),id);
        if(f!=null && !f.isFile())throw new FileNotFoundException();
        row(c,Document.COLUMN_DOCUMENT_ID,id,Document.COLUMN_DISPLAY_NAME,dir?TITLE:id,
            Document.COLUMN_MIME_TYPE,dir?Document.MIME_TYPE_DIR:Seeder.MIMES[i],Document.COLUMN_FLAGS,0,
            Document.COLUMN_SIZE,dir?null:Long.valueOf(f.length()),Document.COLUMN_LAST_MODIFIED,1700000000000L);
    }
    @Override public Cursor queryDocument(String id,String[] projection) throws FileNotFoundException{
        MatrixCursor c=new MatrixCursor(projection==null?DOC:projection);document(c,id);return c;
    }
    @Override public Cursor queryChildDocuments(String id,String[] projection,String sortOrder)throws FileNotFoundException{
        if(!ROOT.equals(id))throw new FileNotFoundException();
        MatrixCursor c=new MatrixCursor(projection==null?DOC:projection);
        for(String n:Seeder.NAMES)if(new File(getContext().getFilesDir(),n).isFile())document(c,n);
        return c;
    }
    @Override public boolean isChildDocument(String parent,String id){return ROOT.equals(parent)&&index(id)>=0;}
    @Override public ParcelFileDescriptor openDocument(String id,String mode,CancellationSignal signal)throws FileNotFoundException{
        if(!"r".equals(mode)||index(id)<0)throw new FileNotFoundException();
        if(signal!=null)signal.throwIfCanceled();
        return ParcelFileDescriptor.open(new File(getContext().getFilesDir(),id),ParcelFileDescriptor.MODE_READ_ONLY);
    }
}
