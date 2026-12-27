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
    private TextView title, status;
    private Button back;
    private ArrayAdapter<String> rows;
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
        LinearLayout layout=new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xfff6f9ff);
        layout.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(dp(16),i.getSystemWindowInsetTop()+dp(12),dp(16),i.getSystemWindowInsetBottom()+dp(8));
            return i;
        });
        title=new TextView(this);
        title.setTextSize(23);
        title.setTextColor(0xff102944);
        title.setMaxLines(2);
        layout.addView(title);
        status=new TextView(this);
        status.setTextSize(16);
        status.setTextColor(0xff23476b);
        status.setPadding(0,dp(8),0,dp(8));
        status.setMaxLines(4);
        layout.addView(status);
        ListView list=new ListView(this);
        rows=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1) {
            public View getView(int p, View view, ViewGroup parent) {
                TextView t=(TextView)super.getView(p,view,parent);
                t.setTextColor(0xff102944);
                t.setTextSize(17);
                t.setMinHeight(dp(56));
                return t;
            }
        };
        list.setAdapter(rows);
        list.setOnItemClickListener((v,item,p,id)->{
            if (!busy && !waiting && p<actions.size()) actions.get(p).run();
        });
        layout.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        back=new Button(this);
        back.setText("Wstecz");
        back.setOnClickListener(v->onBackPressed());
        layout.addView(back);
        setContentView(layout);
        layout.requestApplyInsets();
        IntentFilter filter=new IntentFilter(PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if (Build.VERSION.SDK_INT>=33) registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver,filter);
        devices("",state==null);
    }

    private void screen(String label,String message,Runnable parent) {
        title.setText(label);
        status.setText(message);
        rows.clear();
        actions.clear();
        up=parent;
    }

    private void row(String label,Runnable action) {
        actions.add(action);
        rows.add(label);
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
        row("Odśwież listę",()->devices("",true));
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
        back.setEnabled(false);
        running=worker.submit(()->{
            try {
                Runnable success=job.run();
                runOnUiThread(()->done(success));
            } catch (Exception e) {
                runOnUiThread(()->done(()->{
                    status.setText("Błąd odczytu lub kopiowania. "+e.getMessage());
                    if (e instanceof UsbLink.Busy) row("Dostęp do niezamontowanego dysku",this::confirm);
                }));
            }
        });
    }

    private void done(Runnable action) {
        if (closed || isFinishing()) return;
        busy=false;
        back.setEnabled(true);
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
            Disk disk=new Scsi(link).connect();
            volumes.clear();
            problems.clear();
            int number=0;
            for (Disk part:disk.partitions()) {
                String label="Partycja "+(++number);
                try {
                    Tree fs=part.open();
                    volumes.put(label+" • "+fs.type,fs);
                } catch (IOException | ArithmeticException e) {
                    problems.add(label+" • "+e.getMessage());
                }
            }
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

    private void enter(Tree fs) {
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
                        files.size()+" elementów • Dotknij pliku, aby skopiować",()->{
                    if (path.size()==1) partitions();
                    else {
                        Iterator<Entry> it=path.iterator();
                        it.next();
                        folder(it.next(),true);
                    }
                });
                rows.setNotifyOnChange(false);
                for (Entry file:files) {
                    if (file.directory) row("▸  "+file.name,()->folder(file,false));
                    else row(file.name,()->export(file));
                }
                rows.notifyDataSetChanged();
            };
        });
    }

    private void export(Entry file) {
        pending=file;
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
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
