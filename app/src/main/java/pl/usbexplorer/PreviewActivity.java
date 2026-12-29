package pl.usbexplorer;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.*;
import java.util.concurrent.*;
import static pl.usbexplorer.ExplorerUI.*;

public final class PreviewActivity extends Activity {
    private final ExecutorService loader=Executors.newSingleThreadExecutor();
    private Uri uri;
    private String type;
    private TextView status;
    private FrameLayout content;
    private VideoView player;

    static boolean supports(String type) {
        return type.startsWith("text/") || type.startsWith("image/") ||
               type.startsWith("audio/") || type.startsWith("video/") ||
               type.equals("application/json") || type.equals("application/xml");
    }

    static Intent external(Uri uri,String type) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(uri,type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        uri=getIntent().getData();
        type=getIntent().getType();
        if (uri==null || type==null) { finish(); return; }
        LinearLayout root=screen(this);
        TextView title=label(this,uri.getLastPathSegment(),20,TEXT,true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        root.addView(title);
        status=label(this,"Otwieranie z USB…",16,DETAIL,false);
        status.setPadding(0,dp(this,8),0,dp(this,8));
        root.addView(status);
        content=new FrameLayout(this);
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bar=new LinearLayout(this);
        bar.setPadding(0,dp(this,8),0,0);
        Button back=button(this,"Wstecz"), other=button(this,"Otwórz w…");
        back.setOnClickListener(v->finish());
        other.setOnClickListener(v->{
            try {
                startActivity(Intent.createChooser(external(uri,type),"Otwórz w innej aplikacji"));
            } catch (ActivityNotFoundException e) { status.setText("Brak aplikacji dla tego formatu."); }
        });
        bar.addView(back,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);
        params.leftMargin=dp(this,10);
        bar.addView(other,params);
        root.addView(bar);
        if (type.startsWith("audio/") || type.startsWith("video/")) play();
        else loader.execute(()->{
            try {
                if (type.startsWith("image/")) image();
                else text();
            } catch (IOException | RuntimeException e) { runOnUiThread(this::failed); }
        });
    }

    private InputStream input() throws IOException {
        InputStream input=getContentResolver().openInputStream(uri);
        if (input==null) throw new IOException("USB");
        return input;
    }

    private void text() throws IOException {
        int limit=256*1024;
        byte[] buffer=new byte[limit+1];
        int used=0;
        try (InputStream in=input()) {
            while (used<buffer.length) {
                int n=in.read(buffer,used,buffer.length-used);
                if (n<=0) break;
                used+=n;
            }
        }
        boolean more=used>limit;
        Charset encoding=StandardCharsets.UTF_8;
        if (used>=2 && ((buffer[0]==-1 && buffer[1]==-2) || (buffer[0]==-2 && buffer[1]==-1)))
            encoding=StandardCharsets.UTF_16;
        String value=new String(buffer,0,Math.min(limit,used),encoding);
        runOnUiThread(()->{
            if (isDestroyed() || isFinishing()) return;
            ScrollView scroll=new ScrollView(this);
            TextView display=label(this,value,17,TEXT,false);
            display.setTextIsSelectable(true);
            scroll.addView(display);
            content.addView(scroll);
            status.setText(more?"Początek pliku • 256 KiB":value.isEmpty()?"Pusty plik":"Odczyt z USB");
        });
    }

    private void image() throws IOException {
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        try (InputStream in=input()) { BitmapFactory.decodeStream(in,null,opts); }
        if (opts.outWidth<=0 || opts.outHeight<=0) throw new IOException("Obraz");
        opts.inJustDecodeBounds=false;
        opts.inSampleSize=1;
        while (Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>2560)
            opts.inSampleSize*=2;
        Bitmap picture;
        try (InputStream in=input()) { picture=BitmapFactory.decodeStream(in,null,opts); }
        if (picture==null) throw new IOException("Obraz");
        runOnUiThread(()->{
            if (isDestroyed() || isFinishing()) { picture.recycle(); return; }
            ImageView image=new ImageView(this);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setImageBitmap(picture);
            content.addView(image);
            status.setText("Odczyt z USB");
        });
    }

    private void play() {
        player=new VideoView(this);
        content.addView(player,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        MediaController controls=new MediaController(this);
        player.setMediaController(controls);
        player.setOnErrorListener((mp,what,extra)->{ failed(); return true; });
        player.setOnPreparedListener(mp->{
            status.setText("Odtwarzanie z USB");
            controls.show(type.startsWith("audio/")?0:3000);
        });
        player.setVideoURI(uri);
        player.start();
    }

    private void failed() {
        if (!isDestroyed()) status.setText("Nie udało się otworzyć pliku. Sprawdź USB lub wybierz „Otwórz w…”.");
    }

    @Override protected void onPause() {
        if (player!=null && player.isPlaying()) player.pause();
        super.onPause();
    }
    @Override protected void onDestroy() {
        loader.shutdownNow();
        if (player!=null) player.stopPlayback();
        super.onDestroy();
    }
}
