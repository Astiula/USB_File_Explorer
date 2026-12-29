package pl.usbexplorer;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.*;
import android.os.storage.StorageManager;
import android.provider.OpenableColumns;
import android.system.ErrnoException;
import android.system.OsConstants;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** A short-lived, read-only handle to the selected file on the current USB session. */
public final class UsbFileProvider extends ContentProvider {
    private static final Map<Uri,Handle> files=new ConcurrentHashMap<>();
    private static final class Handle {
        final String name, type;
        final Disk.OpenFile input;
        final ExecutorService worker;
        Handle(String name,Disk.OpenFile input,ExecutorService worker) {
            this.name=name;
            this.type=mime(name);
            this.input=input;
            this.worker=worker;
        }
    }

    private Handler callbacks;

    public boolean onCreate() {
        HandlerThread thread=new HandlerThread("USB file requests");
        thread.start();
        callbacks=new Handler(thread.getLooper());
        return true;
    }

    static String mime(String name) {
        int dot=name.lastIndexOf('.');
        String ext=dot<0?"":name.substring(dot+1).toLowerCase(Locale.ROOT);
        String type=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (type!=null) return type;
        switch (ext) {
            case "log": case "md": case "ini": case "srt": case "nfo": return "text/plain";
            case "mkv": return "video/x-matroska";
            case "flac": return "audio/flac";
            default: return "application/octet-stream";
        }
    }

    static Uri publish(Context context,String name,Disk.OpenFile input,ExecutorService worker) {
        String safe=name.replace('/','_').replace((char)0,'_');
        Uri uri=new Uri.Builder().scheme("content").authority(context.getPackageName()+".usbfiles")
                .appendPath(UUID.randomUUID().toString()).appendPath(safe).build();
        files.put(uri,new Handle(safe,input,worker));
        return uri;
    }

    static void revoke(Context context,Uri uri) {
        if (uri==null) return;
        files.remove(uri);
        context.revokeUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    public String getType(Uri uri) {
        Handle h=files.get(uri);
        return h==null?null:h.type;
    }

    public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order) {
        Handle h=files.get(uri);
        if (projection==null) projection=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor result=new MatrixCursor(projection,1);
        if (h!=null) {
            MatrixCursor.RowBuilder row=result.newRow();
            for (String column:projection) {
                if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(h.name);
                else if (OpenableColumns.SIZE.equals(column)) row.add(h.input.size);
                else if ("mime_type".equals(column)) row.add(h.type);
                else row.add(null);
            }
        }
        return result;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        Handle h=files.get(uri);
        if (h==null || !"r".equals(mode)) throw new FileNotFoundException("Brak dostępu do pliku USB");
        try {
            StorageManager storage=getContext().getSystemService(StorageManager.class);
            return storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY,
                new ProxyFileDescriptorCallback() {
                    @Override public long onGetSize() { return h.input.size; }

                    @Override public int onRead(long offset,int size,byte[] buffer) throws ErrnoException {
                        if (files.get(uri)!=h) throw new ErrnoException("USB",OsConstants.ENODEV);
                        try {
                            // Serialize with directory and copy requests on the same SCSI connection.
                            byte[] data=h.worker.submit(()->{
                                if (files.get(uri)!=h) throw new IOException("Zamknięty dysk USB");
                                return h.input.read(offset,size);
                            }).get();
                            System.arraycopy(data,0,buffer,0,data.length);
                            return data.length;
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new ErrnoException("USB",OsConstants.EINTR);
                        } catch (ExecutionException | RuntimeException e) {
                            throw new ErrnoException("USB",OsConstants.EIO);
                        }
                    }
                    @Override public void onRelease() {
                        // A viewer may open the same URI several times for metadata and playback.
                    }
                },callbacks);
        } catch (IOException e) {
            FileNotFoundException error=new FileNotFoundException("Nie można otworzyć pliku USB");
            error.initCause(e);
            throw error;
        }
    }

    public Uri insert(Uri uri,ContentValues values) { throw new UnsupportedOperationException(); }
    public int delete(Uri uri,String where,String[] args) { throw new UnsupportedOperationException(); }
    public int update(Uri uri,ContentValues v,String where,String[] args) { throw new UnsupportedOperationException(); }
}
