package pl.usbexplorer;

import android.app.*;
import android.content.*;
import android.hardware.usb.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static pl.usbexplorer.Disk.*;

public class UsbActivity extends Activity {
    private static final String PERMISSION="pl.usbexplorer.USB_PERMISSION";
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final ArrayList<Runnable> actions=new ArrayList<>();
    private final Deque<Entry> path=new ArrayDeque<>();
    private final Map<String,Tree> volumes=new LinkedHashMap<>();
    private final List<String> problems=new ArrayList<>();
    private UsbManager manager;
    private UsbDevice selected;
    private UsbLink link;
    private Tree volume;
    private Entry pending;
    private Uri activeFile;
    private TextView title, status;
    private Button back;
    private ArrayAdapter<Row> rows;
    private ListView list;
    private static final class Row {
        final String text, note;
        final int icon;
        Entry file;
        Row(int icon,String text,String note) {
            this.icon=icon;
            this.text=text;
            this.note=note;
        }
    }
    private boolean waiting, busy, closed;
    private Runnable up;
    private Future<?> running;

    private final BroadcastReceiver receiver=new BroadcastReceiver() {
        public void onReceive(Context context, Intent i) {
            if (selected==null || closed) return;
            UsbDevice current=manager.getDeviceList().get(selected.getDeviceName());
            if (current==null || current.getDeviceId()!=selected.getDeviceId()) {
                disconnect();
            } else if (PERMISSION.equals(i.getAction()) && waiting &&
                    i.getIntExtra("id",-1)==selected.getDeviceId()) {
                waiting=false;
                if (manager.hasPermission(current)) mount(false);
                else devices("Brak zgody USB. Dotknij dysku, aby ponowić próbę.",false);
            }
        }
    };

    private int dp(int n) { return Math.round(n*getResources().getDisplayMetrics().density); }

    protected void onCreate(Bundle state) {
        super.onCreate(state);
        manager=getSystemService(UsbManager.class);
        LinearLayout layout=ExplorerUI.screen(this);
        LinearLayout header=new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        title=ExplorerUI.label(this,"",26,ExplorerUI.TEXT,true);
        title.setPadding(0,dp(14),0,0);
        header.addView(title);
        status=ExplorerUI.label(this,"",17,ExplorerUI.DETAIL,false);
        status.setPadding(0,dp(10),0,dp(14));
        header.addView(status);
        list=new ListView(this);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        list.setDivider(new android.graphics.drawable.ColorDrawable(ExplorerUI.CANVAS));
        list.setDividerHeight(dp(9));
        list.addHeaderView(header,null,false);
        rows=new ArrayAdapter<Row>(this,android.R.layout.simple_list_item_1) {
            @Override public View getView(int p,View recycled,ViewGroup parent) {
                ExplorerUI.Card card=recycled instanceof ExplorerUI.Card ?
                        (ExplorerUI.Card) recycled:new ExplorerUI.Card(UsbActivity.this);
                Row item=getItem(p);
                card.bind(item.icon,item.text,item.note,
                        item.icon==R.drawable.ic_file?R.drawable.ic_save:R.drawable.ic_next);
                card.copyAction(item.text,item.file==null?null:()->{
                    if (!busy && !waiting && !closed) export(item.file);
                });
                return card;
            }
        };
        list.setAdapter(rows);
        list.setOnItemClickListener((v,item,p,id)->{
            int index=p-list.getHeaderViewsCount();
            if (!busy && !waiting && index>=0 && index<actions.size()) actions.get(index).run();
        });
        layout.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        back=ExplorerUI.button(this,"Wstecz");
        back.setOnClickListener(v->onBackPressed());
        LinearLayout.LayoutParams bottom=new LinearLayout.LayoutParams(-1,-2);
        bottom.topMargin=dp(10);
        layout.addView(back,bottom);
        IntentFilter filter=new IntentFilter(PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT>=33) registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver,filter);
        devices("",state==null);
    }

    private void screen(String label,String message,Runnable parent) {
        title.setText(label);
        list.setSelection(0);
        status.setText(message);
        rows.clear();
        actions.clear();
        up=parent;
    }

    private void row(String label,Runnable action) {
        row(R.drawable.ic_drive,label,null,action);
    }

    private void row(int icon,String label,String note,Runnable action) {
        actions.add(action);
        rows.add(new Row(icon,label,note));
    }

    private void devices(String message,boolean auto) {
        selected=null;
        release();
        screen("Dyski USB",message,this::finish);
        List<UsbDevice> valid=new ArrayList<>();
        if (manager!=null) for (UsbDevice d:manager.getDeviceList().values()) {
            if (!UsbLink.storage(d)) continue;
            valid.add(d);
            row(String.format(Locale.ROOT,"%s • %04X:%04X",d.getProductName()==null?"USB":d.getProductName(),
                    d.getVendorId(),d.getProductId()),()->select(d));
        }
        if (valid.isEmpty()) status.setText("Nie wykryto dysku. Sprawdź OTG, przewód i zasilanie.");
        row(R.drawable.ic_refresh,"Odśwież listę",null,()->devices("",true));
        if (auto) for (UsbDevice d:valid) {
            if (valid.size()==1 || d.getDeviceName().equals(getIntent().getStringExtra("device"))) {
                select(d);
                break;
            }
        }
    }

    private void select(UsbDevice d) {
        selected=d;
        if (manager.hasPermission(d)) { mount(false); return; }
        Intent intent=new Intent(PERMISSION).setPackage(getPackageName()).putExtra("id",d.getDeviceId());
        PendingIntent callback=PendingIntent.getBroadcast(this,d.getDeviceId(),intent,
                PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        waiting=true;
        status.setText("Oczekiwanie na zgodę Androida…");
        try { manager.requestPermission(d,callback); }
        catch (RuntimeException e) {
            waiting=false;
            devices("Nie udało się uzyskać dostępu USB. "+e.getMessage(),false);
        }
    }

    private interface Job { Runnable run() throws Exception; }

    private void runJob(String text,Job job) {
        busy=true;
        status.setText(text);
        back.setText("Przerwij…");
        running=worker.submit(()->{
            try {
                Runnable success=job.run();
                runOnUiThread(()->done(success));
            } catch (Exception e) {
                runOnUiThread(()->done(()->{
                    list.setSelection(0);
                    status.setText("Błąd odczytu lub kopiowania. "+e.getMessage());
                    if (e instanceof UsbLink.Busy) row("Dostęp do niezamontowanego dysku",this::confirm);
                }));
            }
        });
    }

    private void done(Runnable action) {
        if (closed || isFinishing()) return;
        busy=false;
        back.setText("Wstecz");
        action.run();
    }

    private void confirm() {
        new AlertDialog.Builder(this).setTitle("Czy dysk jest odmontowany?")
            .setMessage("Przejęcie interfejsu może przerwać operacje Androida. Kontynuuj wyłącznie po odmontowaniu dysku i zakończeniu zapisu.")
            .setNegativeButton("Anuluj",null)
            .setPositiveButton("Dysk odmontowany",(d,i)->mount(true)).show();
    }

    private void mount(boolean takeOver) {
        screen("Dysk USB","",()->devices("",false));
        row("Ponów połączenie",()->mount(false));
        UsbDevice device=selected;
        runJob("Odczyt partycji…",()->{
            closeLink();
            link=new UsbLink(manager,device,takeOver);
            volumes.clear();
            problems.clear();
            int last=link.maxLun();
            for (int lun=0;lun<=last;lun++) {
                String prefix=last==0?"":"LUN "+lun+" • ";
                try {
                    Disk disk=new Scsi(link,lun).connect();
                    int number=0;
                    for (Disk part:disk.partitions()) {
                        String label=prefix+"Partycja "+(++number);
                        try {
                            Tree fs=part.open();
                            volumes.put(label+" • "+fs.type,fs);
                        } catch (IOException | ArithmeticException e) {
                            problems.add(label+" • "+e.getMessage());
                        }
                    }
                } catch (InterruptedIOException cancelled) {
                    throw cancelled;
                } catch (Scsi.NoMedia empty) {
                    if (last==0) throw empty;
                } catch (IOException e) {
                    if (last==0) throw e;
                    problems.add(prefix+e.getMessage());
                }
            }
            if (volumes.isEmpty() && problems.isEmpty()) throw new Scsi.NoMedia();
            return ()->{
                partitions();
                if (volumes.size()==1) enter(volumes.values().iterator().next());
            };
        });
    }

    private void partitions() {
        path.clear();
        screen("Partycje USB",volumes.isEmpty()?"Brak obsługiwanej partycji":"Wybierz partycję",()->devices("",false));
        for (Map.Entry<String,Tree> pair:volumes.entrySet()) row(pair.getKey(),()->enter(pair.getValue()));
        for (String reason:problems) row(reason,()->status.setText(reason));
    }

    void enter(Tree fs) {
        volume=fs;
        folder(fs.root,false);
    }

    private void folder(Entry dir,boolean returning) {
        runJob("Wczytywanie katalogu…",()->{
            List<Entry> files=volume.list(dir);
            files.sort(Comparator.comparing((Entry e)->!e.directory)
                    .thenComparing(e->e.name,String.CASE_INSENSITIVE_ORDER));
            return ()->{
                if (returning) path.pop();
                else path.push(dir);
                screen(volume.type+"  "+dir.name,files.isEmpty()?"Pusty katalog":
                        files.size()+" elementów • Dotknij nazwy, aby otworzyć. Strzałka w dół kopiuje.",()->{
                    if (path.size()==1) partitions();
                    else {
                        Iterator<Entry> it=path.iterator();
                        it.next();
                        folder(it.next(),true);
                    }
                });
                rows.setNotifyOnChange(false);
                for (Entry file:files) {
                    if (file.directory) row(R.drawable.ic_folder,file.name,"Folder",()->folder(file,false));
                    else {
                        String size=file.size<0?"Plik":android.text.format.Formatter.formatFileSize(this,file.size);
                        Row item=new Row(R.drawable.ic_file,file.name,size);
                        item.file=file;
                        actions.add(()->open(file));
                        rows.add(item);
                    }
                }
                rows.notifyDataSetChanged();
            };
        });
    }

    private void forgetFile() {
        UsbFileProvider.revoke(this,activeFile);
        activeFile=null;
    }

    private void open(Entry file) {
        forgetFile();
        runJob("Otwieranie z USB…",()->{
            OpenFile input=volume.open(file);
            return ()->{
                String type=UsbFileProvider.mime(file.name);
                activeFile=UsbFileProvider.publish(this,file.name,input,worker);
                Intent intent=PreviewActivity.supports(type)
                        ? new Intent(this,PreviewActivity.class).setDataAndType(activeFile,type)
                        : PreviewActivity.external(activeFile,type);
                try {
                    startActivity(intent);
                    status.setText("Dotknij nazwy, aby otworzyć. Strzałka w dół kopiuje.");
                } catch (ActivityNotFoundException | SecurityException e) {
                    forgetFile();
                    list.setSelection(0);
                    status.setText("Brak aplikacji do otwarcia pliku "+file.name);
                }
            };
        });
    }

    private void export(Entry file) {
        pending=file;
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(UsbFileProvider.mime(file.name))
                    .putExtra(Intent.EXTRA_TITLE,file.name.replace('/','_')),1);
        } catch (ActivityNotFoundException e) { status.setText("Brak systemowego wyboru miejsca zapisu"); }
    }

    protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        Entry file=pending;
        pending=null;
        if (closed || request!=1 || result!=RESULT_OK || file==null || data==null || data.getData()==null) return;
        Uri uri=data.getData();
        runJob("Kopiowanie…",()->{
            try (OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                if (out==null) throw new IOException("Nie można otworzyć pliku docelowego");
                volume.copy(file,out);
            } catch (Exception e) {
                throw new IOException("Plik docelowy może być niepełny. "+e.getMessage(),e);
            }
            return ()->status.setText("Skopiowano "+file.name);
        });
    }

    public void onBackPressed() {
        if (busy) {
            new AlertDialog.Builder(this).setMessage("Przerwać operację i zamknąć dysk? Kopia może być niepełna.")
                    .setPositiveButton("Przerwij",(d,i)->finish()).setNegativeButton("Kontynuuj",null).show();
        } else if (waiting || up==null) finish();
        else up.run();
    }

    private void closeLink() {
        if (link!=null) { link.close(); link=null; }
    }

    private void release() {
        forgetFile();
        if (!worker.isShutdown()) worker.execute(this::closeLink);
    }

    private void disconnect() {
        Toast.makeText(this,busy?"Odłączono USB. Sprawdź kompletność kopii.":"Odłączono USB",Toast.LENGTH_LONG).show();
        finish();
    }

    protected void onDestroy() {
        closed=true;
        if (running!=null) running.cancel(true);
        unregisterReceiver(receiver);
        release();
        worker.shutdown();
        super.onDestroy();
    }
}
