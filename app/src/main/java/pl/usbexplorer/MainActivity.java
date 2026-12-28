package pl.usbexplorer;
import static pl.usbexplorer.ExplorerUI.*;
import android.view.Gravity;
import android.text.format.Formatter;
import android.app.*;import android.os.*;import android.content.*;import android.database.Cursor;import android.net.Uri;import android.provider.DocumentsContract;import android.widget.*;import java.util.*;
public class MainActivity extends Activity {
 Uri tree, pending; LinearLayout root; ArrayDeque<String> stack=new ArrayDeque<>(), names=new ArrayDeque<>();
 public void onCreate(Bundle b){super.onCreate(b);
    root=screen(this);
    home();
    if (b==null) openConnected(getIntent());
 }
 void openConnected(Intent intent) {
    android.hardware.usb.UsbManager m=getSystemService(android.hardware.usb.UsbManager.class);
    if (m==null) return;
    android.hardware.usb.UsbDevice attached=intent.getParcelableExtra(android.hardware.usb.UsbManager.EXTRA_DEVICE);
    for (android.hardware.usb.UsbDevice device:m.getDeviceList().values()) {
        if (UsbLink.storage(device)) {
            Intent open=new Intent(this,UsbActivity.class);
            if (attached!=null) open.putExtra("device",attached.getDeviceName());
            startActivity(open);
            return;
        }
    }
 }
 @Override protected void onNewIntent(Intent intent) {
    super.onNewIntent(intent);
    setIntent(intent);
    if (android.hardware.usb.UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction()))
        openConnected(intent);
 }
 void about(){new AlertDialog.Builder(this).setTitle("O programie").setMessage("USB File Explorer 0.2.2\nAutor: Astiula/Kondar\nCopyright © 2026 Astiula/Kondar\n\nBezpośredni dostęp USB tylko do odczytu.\nNTFS, exFAT, FAT12/16/32, ext2/3/4, ISO 9660.\nEksperymentalnie HFS, HFS+, APFS i UDF.").setPositiveButton("OK",null).setNeutralButton("Licencje",(d,w)->licenses()).show();}
 void licenses(){try(java.io.InputStream in=getAssets().open("licenses.txt")){java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);new AlertDialog.Builder(this).setTitle("Licencje bibliotek").setMessage(out.toString("UTF-8")).setPositiveButton("OK",null).show();}catch(Exception e){toast(e.toString());}}
 void usbDiagnostics(){android.hardware.usb.UsbManager m=(android.hardware.usb.UsbManager)getSystemService(USB_SERVICE);if(m==null){toast("Brak USB Host");return;}StringBuilder b=new StringBuilder();for(android.hardware.usb.UsbDevice d:m.getDeviceList().values()){b.append(d.getDeviceName()).append("\nVID: ").append(Integer.toHexString(d.getVendorId())).append(" PID: ").append(Integer.toHexString(d.getProductId())).append("\n");for(int i=0;i<d.getInterfaceCount();i++){android.hardware.usb.UsbInterface u=d.getInterface(i);if(u.getInterfaceClass()==8)b.append("USB Mass Storage — wykryto interfejs dysku\n");}b.append("Zgoda USB: ").append(m.hasPermission(d)?"tak":"nie").append("\n\n");}new AlertDialog.Builder(this).setTitle("Diagnostyka USB").setMessage(b.length()==0?"Android nie wykrywa urządzeń USB. Sprawdź OTG, przewód i zasilanie.":b.toString()).setPositiveButton("OK",null).setNeutralButton("Udziel dostępu USB",(d,w)->startActivity(new Intent(this,UsbActivity.class))).show();}
 private void home() {
    stack.clear();
    names.clear();
    root.removeAllViews();
    ScrollView scroll=new ScrollView(this);
    root.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
    LinearLayout page=new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(page);
    TextView title=label(this,"USB File Explorer",30,TEXT,true);
    title.setPadding(0,dp(this,20),0,0);
    page.addView(title);
    caption(page,"Wybierz źródło");
    action(page,R.drawable.ic_drive,"Otwórz dysk USB","Odczyt bezpośredni, także NTFS",
            ()->startActivity(new Intent(this,UsbActivity.class)));
    action(page,R.drawable.ic_folder,"Pamięć urządzenia","Foldery telefonu i nośniki Androida",
            ()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),1));
    caption(page,"Narzędzia");
    action(page,R.drawable.ic_pulse,"Diagnostyka USB","Urządzenia i uprawnienia",this::usbDiagnostics);
    action(page,R.drawable.ic_info,"O programie","Informacje i licencje",this::about);
    TextView credit=label(this,"Astiula/Kondar  ·  0.2.2",15,DETAIL,false);
    credit.setPadding(0,dp(this,16),0,dp(this,16));
    credit.setGravity(Gravity.CENTER);
    page.addView(credit);
 }

 @Override public void onBackPressed() {
    if (stack.size()>1) {
        stack.pop();
        names.pop();
        show();
    } else if (!stack.isEmpty()) home();
    else super.onBackPressed();
 }

 private void show() {
    root.removeAllViews();
    ScrollView scroll=new ScrollView(this);
    LinearLayout list=new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(list);
    root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
    list.addView(label(this,names.peek(),24,TEXT,true));
    caption(list,"Pliki i foldery");
    LinearLayout navigation=new LinearLayout(this);
    Button back=button(this,"Wstecz"), change=button(this,"Zmień nośnik");
    back.setOnClickListener(v->onBackPressed());
    change.setOnClickListener(v->home());
    navigation.addView(back,new LinearLayout.LayoutParams(0,-2,1));
    LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);
    params.leftMargin=dp(this,10);
    navigation.addView(change,params);
    navigation.setPadding(0,dp(this,8),0,0);
    root.addView(navigation);
    Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,stack.peek());
    String[] cols={"document_id","_display_name","mime_type","_size"};
    try (Cursor c=getContentResolver().query(children,cols,null,null,null)) {
        if (c==null) throw new java.io.IOException("Brak dostępu do folderu");
        if (c.getCount()==0) list.addView(label(this,"Pusty folder",17,DETAIL,false));
        while (c.moveToNext()) {
            String id=c.getString(0), name=c.isNull(1)?id:c.getString(1), mime=c.getString(2);
            boolean folder=DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
            Uri uri=DocumentsContract.buildDocumentUriUsingTree(tree,id);
            String detail=folder?"Folder":c.isNull(3)?"Plik":Formatter.formatFileSize(this,c.getLong(3));
            action(list,folder?R.drawable.ic_folder:R.drawable.ic_file,name,detail,()->{
                if (folder) {
                    stack.push(id);
                    names.push(name);
                    show();
                } else fileActions(uri,name,mime);
            });
        }
    } catch (Exception e) {
        list.addView(label(this,"Błąd odczytu. "+e.getMessage(),17,WARNING,false));
    }
 }

 private void fileActions(Uri uri,String name,String mime) {
    new AlertDialog.Builder(this).setTitle(name)
        .setItems(new String[]{"Otwórz","Kopiuj do…"},(d,w)->{
            if (w==0) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                } catch (Exception e) { toast(e.toString()); }
            } else {
                pending=uri;
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .setType(mime==null?"application/octet-stream":mime)
                        .putExtra(Intent.EXTRA_TITLE,name),2);
            }
        }).show();
 }
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 protected void onActivityResult(int r,int c,Intent d){super.onActivityResult(r,c,d);if(c!=RESULT_OK||d==null)return;if(r==1){tree=d.getData();stack.clear();names.clear();stack.push(DocumentsContract.getTreeDocumentId(tree));names.push("Wybrany folder");show();}else if(r==2&&pending!=null){Uri src=pending,dst=d.getData();new Thread(()->{try(java.io.InputStream in=getContentResolver().openInputStream(src);java.io.OutputStream out=getContentResolver().openOutputStream(dst)){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);runOnUiThread(()->toast("Skopiowano"));}catch(Exception e){runOnUiThread(()->toast(e.toString()));}}).start();}}
}
