package pl.usbexplorer;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** Runs only inside the test APK. The production app has no test entry point. */
public final class OpenFileTest extends Instrumentation {
    private final AtomicReference<Intent> outgoing=new AtomicReference<>();

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    private static void verify(boolean condition,String name) {
        if (!condition) throw new AssertionError(name);
    }

    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            exercise();
            result.putString("usb","PASS NTFS preview, seek, read-only access and separate copy action");
            finish(Activity.RESULT_OK,result);
        } catch (Throwable failure) {
            result.putString("usb",android.util.Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED,result);
        }
    }

    private void exercise() throws Exception {
        byte[] image;
        try (InputStream input=getContext().getAssets().open("ntfs.img");
             ByteArrayOutputStream data=new ByteArrayOutputStream()) {
            byte[] buf=new byte[8192];
            int n;
            while ((n=input.read(buf))>0) data.write(buf,0,n);
            image=data.toByteArray();
        }
        Disk disk=new Disk((p,n)->Arrays.copyOfRange(image,(int)p,(int)p+n),image.length,512);
        Disk.Tree fs=disk.partitions().get(0).open();
        UsbActivity usb=(UsbActivity)startActivitySync(new Intent(getTargetContext(),UsbActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        addMonitor(new ActivityMonitor() {
            @Override public ActivityResult onStartActivity(Intent i) {
                if (Intent.ACTION_CREATE_DOCUMENT.equals(i.getAction()) || Intent.ACTION_VIEW.equals(i.getAction())) {
                    outgoing.set(i);
                    return new ActivityResult(Activity.RESULT_CANCELED,null);
                }
                return null;
            }
        });
        ActivityMonitor preview=addMonitor(PreviewActivity.class.getName(),null,false);
        runOnMainSync(()->usb.enter(fs));
        tap(await(usb,"Żółć.txt"));
        Activity opened=waitForMonitorWithTimeout(preview,5000);
        verify(opened!=null && outgoing.get()==null,"Tapping name did not launch preview");
        await(opened,"Astiula/Kondar");
        runOnMainSync(opened::finish);
        waitForIdleSync();
        SystemClock.sleep(500);
        tap(await(usb,"large.bin"));
        Intent view=outgoing.getAndSet(null);
        verify(view!=null && Intent.ACTION_VIEW.equals(view.getAction()),"Missing ACTION_VIEW");
        Uri uri=view.getData();
        verify((view.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION)!=0,"Missing read grant");
        verify((view.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==0,"Unexpected write grant");
        ContentResolver resolver=getTargetContext().getContentResolver();
        try (ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,"r");
             FileInputStream stream=new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
            verify(fd.getStatSize()==131328,"Wrong stream size");
            for (int p:new int[]{98304,65530,0}) {
                stream.getChannel().position(p);
                byte[] buf=new byte[64];
                new DataInputStream(stream).readFully(buf);
                for (int i=0;i<buf.length;i++)
                    verify(buf[i]==(byte)(p+i+(p+i)/509),"Incorrect bytes at "+(p+i));
            }
        }
        try (ParcelFileDescriptor ignored=resolver.openFileDescriptor(uri,"rw")) {
            throw new AssertionError("Unexpected write access");
        } catch (FileNotFoundException | SecurityException expected) {}
        tap(await(usb,"Kopiuj plik Żółć.txt"));
        Intent copy=outgoing.getAndSet(null);
        verify(copy!=null && Intent.ACTION_CREATE_DOCUMENT.equals(copy.getAction()),"Copy action");
        verify("Żółć.txt".equals(copy.getStringExtra(Intent.EXTRA_TITLE)),"Copy file name");
        runOnMainSync(usb::finish);
    }

    private View find(View view,String label) {
        if (!view.isShown() || view.getWidth()==0) return null;
        if (label.equals(view.getContentDescription()) ||
                (view instanceof TextView && label.equals(((TextView)view).getText().toString().trim()))) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                View found=find(group.getChildAt(i),label);
                if (found!=null) return found;
            }
        }
        return null;
    }

    private View await(Activity activity,String label) {
        AtomicReference<View> ref=new AtomicReference<>();
        for (int i=0;i<100;i++) {
            runOnMainSync(()->ref.set(find(activity.getWindow().getDecorView(),label)));
            if (ref.get()!=null) return ref.get();
            SystemClock.sleep(100);
        }
        throw new AssertionError("Missing "+label);
    }

    private void tap(View view) {
        int[] xy=new int[2];
        runOnMainSync(()->{
            view.getLocationOnScreen(xy);
            xy[0]+=view.getWidth()/2;
            xy[1]+=view.getHeight()/2;
        });
        long start=SystemClock.uptimeMillis();
        for (int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            MotionEvent event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,xy[0],xy[1],0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            sendPointerSync(event);
            event.recycle();
            SystemClock.sleep(80);
        }
        waitForIdleSync();
        SystemClock.sleep(450);
    }
}
