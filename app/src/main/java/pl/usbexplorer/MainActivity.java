package pl.usbexplorer;
import android.app.*;import android.os.*;import android.content.*;import android.database.Cursor;import android.net.Uri;import android.provider.DocumentsContract;import android.widget.*;import java.util.*;
public class MainActivity extends Activity {
 Uri tree, pending; LinearLayout root; ArrayDeque<String> stack=new ArrayDeque<>();
 public void onCreate(Bundle b){super.onCreate(b);root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(0xfff5f7fa);root.setPadding(dp(16),dp(12),dp(16),dp(12));setContentView(root);root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(16),i.getSystemWindowInsetTop()+dp(12),dp(16),i.getSystemWindowInsetBottom()+dp(12));return i;});root.requestApplyInsets();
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
 int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 void heading(String title,String subtitle){TextView h=new TextView(this);h.setText(title);h.setTextSize(26);h.setTextColor(0xff14243b);h.setTypeface(null,1);root.addView(h);TextView t=new TextView(this);t.setText(subtitle);t.setTextSize(16);t.setTextColor(0xff34465c);t.setPadding(0,dp(8),0,dp(16));root.addView(t);}
 void style(Button b){b.setAllCaps(false);b.setTextSize(17);b.setTextColor(0xff14243b);b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffdce7f5));b.setMinHeight(dp(54));}
 void button(String s,Runnable r){Button b=new Button(this);b.setText(s);style(b);b.setOnClickListener(v->r.run());root.addView(b);}
 void about(){new AlertDialog.Builder(this).setTitle("O programie").setMessage("USB File Explorer 0.2.0\nAutor: Astiula/Kondar\nCopyright © 2026 Astiula/Kondar\n\nBezpośredni dostęp USB tylko do odczytu.\nNTFS, exFAT, FAT12/16/32, ext2/3/4, ISO 9660.\nEksperymentalnie HFS, HFS+, APFS i UDF.").setPositiveButton("OK",null).setNeutralButton("Licencje",(d,w)->licenses()).show();}
 void licenses(){try(java.io.InputStream in=getAssets().open("licenses.txt")){java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);new AlertDialog.Builder(this).setTitle("Licencje bibliotek").setMessage(out.toString("UTF-8")).setPositiveButton("OK",null).show();}catch(Exception e){toast(e.toString());}}
 void usbDiagnostics(){android.hardware.usb.UsbManager m=(android.hardware.usb.UsbManager)getSystemService(USB_SERVICE);if(m==null){toast("Brak USB Host");return;}StringBuilder b=new StringBuilder();for(android.hardware.usb.UsbDevice d:m.getDeviceList().values()){b.append(d.getDeviceName()).append("\nVID: ").append(Integer.toHexString(d.getVendorId())).append(" PID: ").append(Integer.toHexString(d.getProductId())).append("\n");for(int i=0;i<d.getInterfaceCount();i++){android.hardware.usb.UsbInterface u=d.getInterface(i);if(u.getInterfaceClass()==8)b.append("USB Mass Storage — wykryto interfejs dysku\n");}b.append("Zgoda USB: ").append(m.hasPermission(d)?"tak":"nie").append("\n\n");}new AlertDialog.Builder(this).setTitle("Diagnostyka USB").setMessage(b.length()==0?"Android nie wykrywa urządzeń USB. Sprawdź OTG, przewód i zasilanie.":b.toString()).setPositiveButton("OK",null).setNeutralButton("Udziel dostępu USB",(d,w)->startActivity(new Intent(this,UsbActivity.class))).show();}
 void home(){
    root.removeAllViews();
    LinearLayout parent=root;
    ScrollView scroll=new ScrollView(this);
    parent.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
    root=new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(root);
    heading("USB File Explorer","Odczyt i kopiowanie z dysku USB bez montowania w Androidzie.");
    button("Otwórz dysk USB",()->startActivity(new Intent(this,UsbActivity.class)));
    button("Pamięć telefonu i nośniki Androida",()->startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),1));
    button("Diagnostyka USB",this::usbDiagnostics);
    button("O programie i licencje",this::about);
    root=parent;
 }
 void show(){root.removeAllViews();heading("Pliki i katalogi",stack.peek());button("Zmień nośnik",()->home());button("Wstecz",()->{if(stack.size()>1){stack.pop();show();}else home();});ScrollView sc=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(1);sc.addView(list);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));String id=stack.peek();Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
 int count=0;try(Cursor c=getContentResolver().query(children,new String[]{"document_id","_display_name","mime_type","_size"},null,null,null)){while(c!=null&&c.moveToNext()){count++;String child=c.getString(0),name=c.getString(1),mime=c.getString(2);boolean dir=DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);Uri u=DocumentsContract.buildDocumentUriUsingTree(tree,child);Button b=new Button(this);style(b);b.setGravity(3|16);b.setText((dir?"[Katalog] ":"")+name+(dir?"":" ("+c.getLong(3)+" B)"));list.addView(b);b.setOnClickListener(v->{if(dir){stack.push(child);show();}else new AlertDialog.Builder(this).setTitle(name).setItems(new String[]{"Otwórz","Kopiuj do..."},(d,w)->{if(w==0){try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(u,mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(Exception e){toast(e.toString());}}else{pending=u;startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime==null?"application/octet-stream":mime).putExtra(Intent.EXTRA_TITLE,name),2);}}).show();});}if(count==0){TextView empty=new TextView(this);empty.setText("Brak plików w katalogu");empty.setTextColor(0xff14243b);list.addView(empty);}}catch(Exception e){TextView error=new TextView(this);error.setText("Błąd odczytu: "+e.getMessage());error.setTextColor(0xffa02020);list.addView(error);}}
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 protected void onActivityResult(int r,int c,Intent d){super.onActivityResult(r,c,d);if(c!=RESULT_OK||d==null)return;if(r==1){tree=d.getData();stack.clear();stack.push(DocumentsContract.getTreeDocumentId(tree));show();}else if(r==2&&pending!=null){Uri src=pending,dst=d.getData();new Thread(()->{try(java.io.InputStream in=getContentResolver().openInputStream(src);java.io.OutputStream out=getContentResolver().openOutputStream(dst)){byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);runOnUiThread(()->toast("Skopiowano"));}catch(Exception e){runOnUiThread(()->toast(e.toString()));}}).start();}}
}
