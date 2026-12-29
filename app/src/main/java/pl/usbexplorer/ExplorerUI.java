package pl.usbexplorer;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;

final class ExplorerUI {
    static final int CANVAS=0xff091425, PANEL=0xff182b42, TEXT=0xfffafcff, DETAIL=0xffcadaec;
    static final int MINT=0xff65ecd3, BLUE=0xff95c6ff, AMBER=0xffffd383, WARNING=0xffffaba8;
    static int dp(Context c, int n) {
        return Math.round(n*c.getResources().getDisplayMetrics().density);
    }

    static LinearLayout screen(Activity activity) {
        LinearLayout root=new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(CANVAS);
        root.setOnApplyWindowInsetsListener((v,i)->{
            int inset=Math.max(dp(activity,18),(activity.getResources().getDisplayMetrics().widthPixels-dp(activity,680))/2);
            v.setPadding(inset+i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop()+dp(activity,8),
                    inset+i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom()+dp(activity,8));
            return i;
        });
        activity.setContentView(root);
        root.requestApplyInsets();
        return root;
    }

    static TextView label(Context c, String text, int sp, int color, boolean bold) {
        TextView t=new TextView(c);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.DEFAULT,bold?Typeface.BOLD:Typeface.NORMAL);
        t.setLineSpacing(0,1.05f);
        return t;
    }

    static TextView caption(LinearLayout parent, String text) {
        Context c=parent.getContext();
        TextView t=label(c,text,16,DETAIL,true);
        t.setPadding(dp(c,2),dp(c,20),0,dp(c,10));
        parent.addView(t);
        return t;
    }

    private static GradientDrawable shape(Context c,int fill,int radius) {
        GradientDrawable d=new GradientDrawable();
        d.setCornerRadius(dp(c,radius));
        d.setColor(fill);
        return d;
    }

    private static Drawable press(Context c,int color) {
        return new RippleDrawable(ColorStateList.valueOf(0x5088cfff),shape(c,color,16),null);
    }

    static Button button(Context c,String text) {
        Button b=new Button(c);
        b.setAllCaps(false);
        b.setText(text);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextSize(17);
        b.setMinHeight(dp(c,54));
        b.setPadding(dp(c,10),dp(c,10),dp(c,10),dp(c,10));
        b.setBackgroundTintList(null);
        b.setBackground(press(c,MINT));
        b.setTextColor(CANVAS);
        b.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        return b;
    }

    static void action(LinearLayout parent,int icon,String title,String detail,Runnable action) {
        Context c=parent.getContext();
        Card item=new Card(c);
        item.bind(icon,title,detail,0);
        item.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        params.bottomMargin=dp(c,10);
        parent.addView(item,params);
    }

    static final class Card extends LinearLayout {
        private final TextView title, detail;
        private final ImageView badge, arrow;
        Card(Context c) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(c,68));
            setPadding(dp(c,14),dp(c,15),dp(c,12),dp(c,15));
            setBackground(press(c,PANEL));
            badge=new ImageView(c);
            int pad=dp(c,9);
            badge.setPadding(pad,pad,pad,pad);
            addView(badge,dp(c,42),dp(c,42));
            LinearLayout words=new LinearLayout(c);
            words.setOrientation(VERTICAL);
            words.setPadding(dp(c,14),0,dp(c,6),0);
            title=label(c,"",18,TEXT,true);
            words.addView(title);
            detail=label(c,"",15,DETAIL,false);
            detail.setPadding(0,dp(c,3),0,0);
            words.addView(detail);
            addView(words,new LayoutParams(0,WRAP_CONTENT,1));
            arrow=new ImageView(c);
            addView(arrow,dp(c,22),dp(c,22));
        }
        void copyAction(String name,Runnable action) {
            Context c=getContext();
            int size=dp(c,action==null?22:48);
            arrow.setLayoutParams(new LayoutParams(size,size));
            arrow.setScaleType(ImageView.ScaleType.CENTER);
            arrow.setContentDescription(action==null?null:"Kopiuj plik "+name);
            arrow.setOnClickListener(action==null?null:v->action.run());
            arrow.setClickable(action!=null);
            arrow.setFocusable(false);
            arrow.setBackground(action==null?null:press(c,0xff223e55));
        }

        void bind(int icon,String text,String note,int endIcon) {
            Context c=getContext();
            int accent=(icon==R.drawable.ic_folder || icon==R.drawable.ic_file)?BLUE:
                    icon==R.drawable.ic_pulse?AMBER:icon==R.drawable.ic_info?DETAIL:MINT;
            badge.setImageResource(icon);
            badge.setColorFilter(CANVAS);
            badge.setBackground(shape(c,accent,12));
            title.setText(text);
            title.setTextColor(TEXT);
            title.setTypeface(icon==R.drawable.ic_file?Typeface.DEFAULT:Typeface.DEFAULT_BOLD);
            detail.setText(note);
            detail.setVisibility(note==null || note.isEmpty()?GONE:VISIBLE);
            arrow.setImageResource(endIcon==0?R.drawable.ic_next:endIcon);
            arrow.setColorFilter(endIcon==R.drawable.ic_save?MINT:DETAIL);
        }
    }
}
