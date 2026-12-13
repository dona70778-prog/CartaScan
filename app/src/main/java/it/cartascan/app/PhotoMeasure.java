package it.cartascan.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.NumberFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import static it.cartascan.app.MeasureGeometry.Point;

/** Local photo-plane estimate. No image is modified, written or exported. */
final class PhotoMeasure {
    private static final int PAPER=0xFFF1F6F4, INK=0xFF173338, MUTED=0xFF405B59;
    private static final int ORANGE=0xFFB34300, BLUE=0xFF235AB6, GREEN=0xFF086852;
    private static final int MAX_VERTICES=32, MAX_UNDO=96;
    private enum Mode { CALIBRATION, LENGTH, AREA }
    private PhotoMeasure(){}

    static AlertDialog show(Activity activity,Bitmap original){return show(activity,original,()->{});}
    static AlertDialog show(Activity activity,Bitmap original,Runnable onClosed){
        Objects.requireNonNull(original);
        Objects.requireNonNull(onClosed);
        AlertDialog dialog=new AlertDialog.Builder(activity).create();
        Measure view=new Measure(activity,original);
        dialog.setOnDismissListener(ignored->{view.dismissChild();onClosed.run();});
        LinearLayout root=new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activity,12),dp(activity,8),dp(activity,12),dp(activity,8));
        root.setBackgroundColor(PAPER);
        if(Build.VERSION.SDK_INT>=35){
            root.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets a=insets.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
                v.setPadding(a.left+dp(activity,12),a.top+dp(activity,8),a.right+dp(activity,12),a.bottom+dp(activity,8));
                return insets;
            });
        }
        TextView heading=text(activity,L10n.t(activity,"Misura dalla foto"),21,INK,true);
        root.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        TextView warning=text(activity,L10n.t(activity,"Stima 2D: riferimento e oggetto sullo stesso piano, foto frontale. Non usare per misure di sicurezza, lavoro o acquisti."),12,MUTED,false);
        root.addView(warning,new LinearLayout.LayoutParams(-1,-2));
        root.addView(view,new LinearLayout.LayoutParams(-1,0,1));
        view.result=text(activity,"",17,INK,true);
        view.result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(view.result,new LinearLayout.LayoutParams(-1,-2));
        view.hint=text(activity,"",12,MUTED,false);
        view.hint.setMinHeight(dp(activity,33));
        root.addView(view.hint,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout tabs=new LinearLayout(activity);
        view.ref=button(activity,L10n.t(activity,"Riferimento"),()->view.select(Mode.CALIBRATION));
        view.length=button(activity,L10n.t(activity,"Distanza"),()->view.select(Mode.LENGTH));
        view.area=button(activity,L10n.t(activity,"Area"),()->view.select(Mode.AREA));
        equal(tabs,view.ref,view.length,view.area);root.addView(tabs);
        LinearLayout controls=new LinearLayout(activity);
        view.calibrate=button(activity,L10n.t(activity,"Lunghezza rif."),view::askReference);
        view.undo=button(activity,L10n.t(activity,"Annulla ultima"),view::undo);
        view.clear=button(activity,L10n.t(activity,"Azzera"),view::clear);
        Button close=button(activity,L10n.t(activity,"Chiudi"),dialog::dismiss);
        equal(controls,view.calibrate,view.undo,view.clear,close);root.addView(controls);
        view.refresh();
        dialog.setView(root,0,0,0,0);
        dialog.show();
        Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawable(new ColorDrawable(PAPER));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);
            window.setStatusBarColor(PAPER);window.setNavigationBarColor(PAPER);
            root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        return dialog;
    }
    private static int dp(Context c,float d){return Math.round(d*c.getResources().getDisplayMetrics().density);}
    private static TextView text(Context c,String label,int size,int color,boolean bold){
        TextView t=new TextView(c);t.setText(label);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private static Button button(Context c,String label,Runnable action){
        Button b=new Button(c);b.setText(label);b.setAllCaps(false);b.setTextSize(12);b.setTextColor(INK);
        b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));b.setMinWidth(0);b.setMinimumWidth(0);
        b.setGravity(Gravity.CENTER);b.setPadding(dp(c,2),0,dp(c,2),0);b.setOnClickListener(v->action.run());return b;
    }
    private static void equal(LinearLayout row,Button... buttons){
        for(Button b:buttons)row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    }

    private static final class State {
        final ArrayList<Point> reference, segment, outline;
        final double known;
        final Mode mode;
        State(Measure m){
            reference=new ArrayList<>(m.reference);segment=new ArrayList<>(m.segment);outline=new ArrayList<>(m.outline);
            known=m.known;mode=m.mode;
        }
    }

    private static final class Measure extends View {
        final Activity activity;final Bitmap original;
        final RectF imageBox=new RectF();
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final ArrayList<Point> reference=new ArrayList<>(),segment=new ArrayList<>(),outline=new ArrayList<>();
        final ArrayDeque<State> history=new ArrayDeque<>();
        final NumberFormat number;
        TextView hint,result;Button ref,length,area,undo,clear,calibrate;
        AlertDialog child;
        Mode mode=Mode.CALIBRATION;
        double known=Double.NaN;
        float fit=0,startX,startY;
        boolean tap;

        Measure(Activity a,Bitmap b){
            super(a);activity=a;original=b;number=NumberFormat.getNumberInstance(L10n.locale(activity));number.setMaximumFractionDigits(2);
            setBackgroundColor(0xFFDAE8E3);setClickable(true);
            setContentDescription(L10n.t(activity,"Foto: tocca i punti di riferimento o di misura."));
        }
        @Override protected void onSizeChanged(int vw,int vh,int oldW,int oldH){
            int pad=dp(activity,8);
            fit=Math.max(0,Math.min((vw-2f*pad)/original.getWidth(),(vh-2f*pad)/original.getHeight()));
            float dw=original.getWidth()*fit,dh=original.getHeight()*fit;
            imageBox.set((vw-dw)/2,(vh-dh)/2,(vw+dw)/2,(vh+dh)/2);
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);if(fit<=0||original.isRecycled())return;
            paint.setColor(Color.WHITE);paint.setStyle(Paint.Style.FILL);
            c.drawRect(imageBox,paint);c.drawBitmap(original,null,imageBox,paint);
            c.save();c.clipRect(imageBox);
            marks(c,reference,ORANGE,"R",false);
            marks(c,segment,BLUE,"D",false);
            marks(c,outline,GREEN,"",outline.size()>=3);
            c.restore();
        }
        private void marks(Canvas canvas,List<Point> points,int color,String prefix,boolean closed){
            if(points.isEmpty())return;
            Path path=new Path();
            for(int i=0;i<points.size();i++){
                float xx=sx(points.get(i)),yy=sy(points.get(i));
                if(i==0)path.moveTo(xx,yy);else path.lineTo(xx,yy);
            }
            if(closed){
                path.close();paint.setStyle(Paint.Style.FILL);paint.setColor(0x38086852);canvas.drawPath(path,paint);
            }
            if(points.size()>1){
                paint.setStyle(Paint.Style.STROKE);paint.setColor(Color.WHITE);paint.setStrokeWidth(dp(activity,4));
                canvas.drawPath(path,paint);
                paint.setColor(color);paint.setStrokeWidth(dp(activity,2));canvas.drawPath(path,paint);
            }
            paint.setStyle(Paint.Style.FILL);
            for(int i=0;i<points.size();i++){
                float x=sx(points.get(i)),y=sy(points.get(i));
                paint.setColor(Color.WHITE);canvas.drawCircle(x,y,dp(activity,5),paint);
                paint.setColor(color);canvas.drawCircle(x,y,dp(activity,3),paint);
                paint.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));paint.setTextSize(dp(activity,11));
                String label=prefix+(i+1);
                float lx=Math.max(imageBox.left+dp(activity,3),Math.min(x+dp(activity,6),imageBox.right-paint.measureText(label)-dp(activity,3)));
                float ly=Math.max(imageBox.top+dp(activity,12),Math.min(y-dp(activity,6),imageBox.bottom-dp(activity,2)));
                paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(activity,2));paint.setColor(Color.WHITE);
                canvas.drawText(label,lx,ly,paint);
                paint.setStyle(Paint.Style.FILL);paint.setColor(color);canvas.drawText(label,lx,ly,paint);
            }
        }
        private float sx(Point p){return (float)(imageBox.left+p.x*fit);}
        private float sy(Point p){return (float)(imageBox.top+p.y*fit);}
        @Override public boolean performClick(){return super.performClick();}
        @Override public boolean onTouchEvent(MotionEvent e){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                startX=e.getX();startY=e.getY();tap=fit>0&&imageBox.contains(startX,startY);return tap;
            }
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN){tap=false;return true;}
            if((action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP)
                &&Math.hypot(e.getX()-startX,e.getY()-startY)>dp(activity,12))tap=false;
            if(action==MotionEvent.ACTION_UP&&tap){
                tap=false;addPoint(new Point((startX-imageBox.left)/fit,(startY-imageBox.top)/fit));performClick();
            }
            return true;
        }

        void select(Mode next){mode=next;refresh();}
        private void remember(){
            if(history.size()==MAX_UNDO)history.removeFirst();
            history.addLast(new State(this));
        }
        void undo(){
            if(history.isEmpty())return;
            State p=history.removeLast();
            reference.clear();reference.addAll(p.reference);
            segment.clear();segment.addAll(p.segment);
            outline.clear();outline.addAll(p.outline);known=p.known;mode=p.mode;
            refresh();
        }
        void clear(){
            if(reference.isEmpty()&&segment.isEmpty()&&outline.isEmpty())return;
            AlertDialog confirm=new AlertDialog.Builder(activity)
                .setTitle(L10n.t(activity,"Azzera tutte le misure?"))
                .setMessage(L10n.t(activity,"La foto non viene modificata."))
                .setNegativeButton(L10n.t(activity,"Annulla"),null).setPositiveButton(L10n.t(activity,"Azzera"),(d,w)->{
                    remember();reference.clear();segment.clear();outline.clear();
                    known=Double.NaN;mode=Mode.CALIBRATION;refresh();
                }).create();
            showChild(confirm);
        }
        private void addPoint(Point p){
            ArrayList<Point> active=mode==Mode.CALIBRATION?reference:mode==Mode.LENGTH?segment:outline;
            if(mode!=Mode.AREA&&active.size()==2){
                if(mode==Mode.CALIBRATION&&Double.isNaN(known)){askReference();return;}
                hint.setText(L10n.t(activity,"I due punti sono impostati. Usa Annulla o Azzera per cambiarli."));return;
            }
            if(active.size()>=MAX_VERTICES){hint.setText(L10n.t(activity,"Limite: 32 vertici."));return;}
            if(!active.isEmpty()&&MeasureGeometry.distance(active.get(active.size()-1),p)<Math.max(4,dp(activity,7)/fit)){
                hint.setText(L10n.t(activity,"Punti troppo vicini. Scegli un punto più distante."));return;
            }
            remember();active.add(p);refresh();
            if(mode==Mode.CALIBRATION&&reference.size()==2)askReference();
        }
        void askReference(){
            if(reference.size()!=2)return;
            EditText input=new EditText(activity);
            input.setSingleLine(true);input.setHint(L10n.t(activity,"Esempio: 12,5"));
            input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16)});
            if(Double.isFinite(known)){input.setText(L10n.isEnglish(activity)?Double.toString(known):Double.toString(known).replace('.',','));input.selectAll();}
            AlertDialog edit=new AlertDialog.Builder(activity)
                .setTitle(L10n.t(activity,"Distanza reale tra R1 e R2 (cm)"))
                .setMessage(L10n.t(activity,"Usa una lunghezza che conosci già, nello stesso piano dell’oggetto."))
                .setView(input).setNegativeButton(L10n.t(activity,"Annulla"),null).setPositiveButton(L10n.t(activity,"Imposta"),null).create();
            edit.setOnShowListener(d->{
                input.requestFocus();
                Window w=edit.getWindow();
                if(w!=null)w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
                edit.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                    String raw=input.getText().toString().trim().replace(',','.');
                    double value;
                    try{value=raw.matches("[0-9]+(?:\\.[0-9]+)?")?Double.parseDouble(raw):Double.NaN;}
                    catch(NumberFormatException e){value=Double.NaN;}
                    if(!Double.isFinite(value)||value<.01||value>100000){
                        input.setError(L10n.t(activity,"Inserisci da 0,01 a 100.000 cm, senza separatori delle migliaia."));return;
                    }
                    remember();known=value;mode=Mode.LENGTH;refresh();edit.dismiss();
                });
            });
            showChild(edit);
        }
        private void showChild(AlertDialog overlay){
            dismissChild();child=overlay;
            overlay.setOnDismissListener(d->{if(child==overlay)child=null;});overlay.show();
        }
        void dismissChild(){AlertDialog dlg=child;child=null;if(dlg!=null)dlg.dismiss();}
        private String qty(double value,String unit){
            if(value<.01)return "< "+number.format(.01)+" "+unit;
            return number.format(value)+" "+unit;
        }
        void refresh(){
            double scale=reference.size()==2?MeasureGeometry.cmPerPixel(known,reference.get(0),reference.get(1)):Double.NaN;
            calibrate.setEnabled(reference.size()==2);
            undo.setEnabled(!history.isEmpty());
            clear.setEnabled(!reference.isEmpty()||!segment.isEmpty()||!outline.isEmpty());
            style(ref,mode==Mode.CALIBRATION,ORANGE);
            style(length,mode==Mode.LENGTH,BLUE);style(area,mode==Mode.AREA,GREEN);
            switch(mode){
                case CALIBRATION:
                    hint.setText(reference.size()<2?L10n.t(activity,"Tocca due estremi ben distanti di una lunghezza nota."):L10n.t(activity,"Imposta in centimetri la distanza reale tra i due punti arancioni."));
                    result.setText(Double.isNaN(scale)?L10n.t(activity,"Imposta il riferimento"):L10n.t(activity,"Riferimento: ")+qty(known,"cm"));break;
                case LENGTH:
                    hint.setText(L10n.t(activity,"Tocca i due estremi della distanza da stimare."));
                    result.setText(Double.isNaN(scale)?L10n.t(activity,"Prima calibra il riferimento"):segment.size()!=2?L10n.t(activity,"Distanza stimata: —"):
                        L10n.t(activity,"Distanza stimata: ")+qty(scale*MeasureGeometry.distance(segment.get(0),segment.get(1)),"cm"));break;
                case AREA:
                    hint.setText(L10n.t(activity,"Tocca, in ordine, i vertici del contorno. Non incrociare i lati."));
                    double pixelArea=MeasureGeometry.area(outline);
                    if(Double.isNaN(scale))result.setText(L10n.t(activity,"Prima calibra il riferimento"));
                    else if(outline.size()<3)result.setText(L10n.t(activity,"Area stimata: —"));
                    else if(Double.isNaN(pixelArea))result.setText(L10n.t(activity,"Contorno non valido: controlla i vertici"));
                    else {
                        double cm2=pixelArea*scale*scale;
                        result.setText(L10n.t(activity,"Area stimata: ")+(cm2>=10000?qty(cm2/10000,"m²"):qty(cm2,"cm²")));
                    }
                    break;
            }
            invalidate();
        }
        private void style(Button b,boolean active,int color){
            b.setSelected(active);b.setBackgroundTintList(active?ColorStateList.valueOf(color):null);
            b.setTextColor(active?Color.WHITE:INK);b.setTypeface(Typeface.DEFAULT,active?Typeface.BOLD:Typeface.NORMAL);
        }
    }
}
