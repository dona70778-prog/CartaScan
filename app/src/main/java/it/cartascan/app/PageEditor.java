package it.cartascan.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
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
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Local editor: the caller saves the result as a new document and retains the original. */
final class PageEditor {
    private static final int PAPER=0xFFF1F6F4, INK=0xFF173338, GREEN=0xFF176760;
    private static final int BLUE=0xFF142A65, CONFIDENTIAL=0x801F554F;
    private static final int HIGHLIGHT_YELLOW=0x80FFF350, HIGHLIGHT_GREEN=0x80A8E6A3, HIGHLIGHT_PINK=0x80F48FB1, HIGHLIGHT_BLUE=0x8081D4FA;
    private static final int MAX_CHANGES=100, MAX_SIGNATURE_POINTS=1800;
    private enum Tool { SIGN, TEXT, WATERMARK, REDACT, HIGHLIGHT, SHAPE, STAMP }
    private enum ShapeType { RECT, ELLIPSE, ARROW }

    private PageEditor(){}

    /** The caller owns both bitmaps. The input must remain valid while the editor is open. */
    static AlertDialog show(Activity activity,Bitmap original,Consumer<Bitmap> onEdited) {
        return show(activity,original,onEdited,()->{});
    }

    /** Calls onClosed after confirmation/cancellation and after a successful onEdited callback. */
    static AlertDialog show(Activity activity,Bitmap original,Consumer<Bitmap> onEdited,Runnable onClosed) {
        Objects.requireNonNull(original);
        Objects.requireNonNull(onEdited);
        AlertDialog dialog=new AlertDialog.Builder(activity).create();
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
        TextView title=new TextView(activity);
        title.setText(L10n.t(activity,"Modifica pagina"));
        title.setTextSize(20);
        title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        title.setTextColor(INK);
        root.addView(title,new LinearLayout.LayoutParams(-1,-2));
        EditorView preview=new EditorView(activity,original);
        dialog.setOnDismissListener(ignored->{preview.dismissChild();onClosed.run();});
        root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
        TextView hint=new TextView(activity);
        hint.setTextColor(INK);
        hint.setTextSize(13);
        hint.setMinHeight(dp(activity,36));
        hint.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(hint,new LinearLayout.LayoutParams(-1,-2));
        preview.hint=hint;
        LinearLayout tools=row(activity);
        Button sign=button(activity,L10n.t(activity,"Firma"),()->preview.select(Tool.SIGN));
        Button text=button(activity,L10n.t(activity,"Testo"),()->preview.prompt(Tool.TEXT));
        Button watermark=button(activity,L10n.t(activity,"Filigrana"),()->preview.prompt(Tool.WATERMARK));
        Button redact=button(activity,L10n.t(activity,"Oscura"),()->preview.select(Tool.REDACT));
        Button highlight=button(activity,L10n.t(activity,"Evidenziatore"),()->preview.selectHighlight());
        Button shape=button(activity,L10n.t(activity,"Forme"),()->preview.selectShape());
        Button stamp=button(activity,L10n.t(activity,"Timbri"),()->preview.selectStamp());
        equal(tools,sign,text,watermark,redact,highlight,shape,stamp);
        root.addView(tools);
        LinearLayout end=row(activity);
        Button undo=button(activity,L10n.t(activity,"Annulla ultimo"),preview::undo);
        Button cancel=button(activity,L10n.t(activity,"Esci"),dialog::cancel);
        Button save=button(activity,L10n.t(activity,"Crea copia"),()->{
            if(preview.changes.isEmpty())return;
            AlertDialog.Builder decision=new AlertDialog.Builder(activity)
                .setTitle(L10n.t(activity,"Crea una copia modificata?"))
                .setMessage(preview.hasRedaction()
                    ?L10n.t(activity,"La copia avrà i riquadri neri impressi nell'immagine. L'originale non cambia: per condividere i dati oscurati, usa solo la copia.")
                    :L10n.t(activity,"Firma, testo, filigrana, evidenziature, forme e timbri saranno impressi nella copia. L'originale non cambia."));
            AlertDialog confirmation=decision.setNegativeButton(L10n.t(activity,"Resta qui"),null).setPositiveButton(L10n.t(activity,"Crea copia"),(d,which)->{
                Bitmap output;
                try{output=preview.flatten();}
                catch(OutOfMemoryError e){
                    preview.showChild(new AlertDialog.Builder(activity).setMessage(L10n.t(activity,"Memoria insufficiente per creare la copia.")).setPositiveButton("OK",null).create());
                    return;
                }
                try{onEdited.accept(output);}
                finally{dialog.dismiss();}
            }).create();
            preview.showChild(confirmation);
        });
        save.setTextColor(GREEN);
        equal(end,undo,cancel,save);root.addView(end);
        preview.undo=undo;preview.save=save;
        preview.select(Tool.SIGN);
        dialog.setView(root,0,0,0,0);
        dialog.show();
        Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawable(new ColorDrawable(PAPER));
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);
            window.setStatusBarColor(PAPER);
            window.setNavigationBarColor(PAPER);
            root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        return dialog;
    }

    private static int dp(Activity a,float d){return Math.round(d*a.getResources().getDisplayMetrics().density);}
    private static LinearLayout row(Activity a){LinearLayout r=new LinearLayout(a);r.setOrientation(LinearLayout.HORIZONTAL);return r;}
    private static void equal(LinearLayout row,Button... buttons){
        for(Button b:buttons)row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    }
    private static Button button(Activity a,String label,Runnable action){
        Button b=new Button(a);b.setText(label);b.setAllCaps(false);b.setTextColor(INK);
        b.setMinHeight(dp(a,48));b.setMinimumHeight(dp(a,48));
        b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(a,2),0,dp(a,2),0);
        b.setTextSize(12);b.setMaxLines(2);b.setOnClickListener(v->action.run());return b;
    }

    private interface Mark {void draw(Canvas c,Paint p,boolean preview);}
    private static final class Signature implements Mark {
        final Path path=new Path();
        final float startX,startY,width;
        int points=0;
        float lastX,lastY;
        Signature(float x,float y,float width){startX=lastX=x;startY=lastY=y;this.width=width;path.moveTo(x,y);}
        void extend(float x,float y){
            if(points>=MAX_SIGNATURE_POINTS||(x==lastX&&y==lastY))return;
            path.lineTo(x,y);lastX=x;lastY=y;points++;
        }
        @Override public void draw(Canvas c,Paint p,boolean preview){
            p.setColor(BLUE);p.setStrokeWidth(width);p.setStrokeJoin(Paint.Join.ROUND);p.setStrokeCap(Paint.Cap.ROUND);
            p.setStyle(Paint.Style.STROKE);
            if(points>0)c.drawPath(path,p);
            else{p.setStyle(Paint.Style.FILL);c.drawCircle(startX,startY,width/2,p);}
        }
    }
    private static final class Block implements Mark {
        final RectF rect=new RectF();final float x,y;
        Block(float x,float y){this.x=x;this.y=y;extend(x,y);}
        void extend(float rx,float ry){rect.set(Math.min(x,rx),Math.min(y,ry),Math.max(x,rx),Math.max(y,ry));}
        boolean usable(float min){return rect.width()>=min&&rect.height()>=min;}
        @Override public void draw(Canvas c,Paint p,boolean preview){
            if(preview)p.setColor(0xB0000000);else p.setColor(Color.BLACK);
            p.setStyle(Paint.Style.FILL);
            p.setAntiAlias(false);
            c.drawRect((float)Math.floor(rect.left),(float)Math.floor(rect.top),
                (float)Math.ceil(rect.right),(float)Math.ceil(rect.bottom),p);
            p.setAntiAlias(true);
        }
    }
    private static final class Label implements Mark {
        final Tool tool;final String value;final int width,height;
        float x,y;
        Label(Tool tool,String value,int width,int height,float x,float y){
            this.tool=tool;this.value=value;this.width=width;this.height=height;this.x=x;this.y=y;
        }
        @Override public void draw(Canvas c,Paint p,boolean preview){
            boolean watermark=tool==Tool.WATERMARK;
            p.setTypeface(Typeface.create("sans-serif",watermark?Typeface.BOLD:Typeface.NORMAL));
            p.setColor(watermark?CONFIDENTIAL:INK);p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(Math.max(8,Math.min(width,height)*(watermark?.085f:.04f)));
            float available=width*(watermark?.74f:.92f);
            float textWidth=p.measureText(value);
            if(textWidth>available)p.setTextSize(p.getTextSize()*available/textWidth);
            textWidth=p.measureText(value);
            float half=textWidth/2+2;
            float xx=Math.max(half,Math.min(width-half,x));
            float low=-p.ascent()+2,high=height-p.descent()-2;
            float yy=Math.max(low,Math.min(high,y));
            if(watermark){
                c.save();c.rotate(-24,xx,yy);c.drawText(value,xx,yy,p);c.restore();
            }else c.drawText(value,xx,yy,p);
        }
    }
    private static final class Highlight implements Mark {
        final RectF rect=new RectF();
        final float x,y;
        final int color;
        Highlight(float x,float y,int color){this.x=x;this.y=y;this.color=color;extend(x,y);}
        void extend(float rx,float ry){rect.set(Math.min(x,rx),Math.min(y,ry),Math.max(x,rx),Math.max(y,ry));}
        boolean usable(float min){return rect.width()>=min&&rect.height()>=min;}
        @Override public void draw(Canvas c,Paint p,boolean preview){
            p.setColor(color);
            p.setStyle(Paint.Style.FILL);
            p.setAntiAlias(true);
            c.drawRect((float)Math.floor(rect.left),(float)Math.floor(rect.top),
                (float)Math.ceil(rect.right),(float)Math.ceil(rect.bottom),p);
            p.setAntiAlias(false);
        }
    }
    private static final class Shape implements Mark {
        final ShapeType type;
        final RectF rect=new RectF();
        final float x,y;
        final int strokeColor,fillColor;
        final float strokeWidth;
        Shape(ShapeType type,float x,float y,int strokeColor,int fillColor,float strokeWidth){
            this.type=type;this.x=x;this.y=y;
            this.strokeColor=strokeColor;this.fillColor=fillColor;this.strokeWidth=strokeWidth;
            extend(x,y);
        }
        void extend(float rx,float ry){rect.set(Math.min(x,rx),Math.min(y,ry),Math.max(x,rx),Math.max(y,ry));}
        boolean usable(float min){return rect.width()>=min&&rect.height()>=min;}
        @Override public void draw(Canvas c,Paint p,boolean preview){
            if(type==ShapeType.RECT){
                p.setColor(fillColor!=0?fillColor:strokeColor);
                p.setStyle(fillColor!=0?Paint.Style.FILL_AND_STROKE:Paint.Style.STROKE);
                p.setStrokeWidth(strokeWidth);
                p.setAntiAlias(true);
                c.drawRect(rect,p);
            }else if(type==ShapeType.ELLIPSE){
                p.setColor(fillColor!=0?fillColor:strokeColor);
                p.setStyle(fillColor!=0?Paint.Style.FILL_AND_STROKE:Paint.Style.STROKE);
                p.setStrokeWidth(strokeWidth);
                p.setAntiAlias(true);
                c.drawOval(rect,p);
            }else if(type==ShapeType.ARROW){
                p.setColor(strokeColor);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(strokeWidth);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setAntiAlias(true);
                float cx=rect.centerX(),cy=rect.centerY();
                float w=rect.width()/2f,h=rect.height()/2f;
                Path arrow=new Path();
                arrow.moveTo(cx-w,cy-h);
                arrow.lineTo(cx,cy);
                arrow.lineTo(cx-w,cy+h);
                arrow.moveTo(cx,cy);
                arrow.lineTo(cx+w,cy);
                c.drawPath(arrow,p);
                if(fillColor!=0){
                    p.setColor(fillColor);
                    p.setStyle(Paint.Style.FILL);
                    Path head=new Path();
                    head.moveTo(cx+w,cy);
                    head.lineTo(cx+w*0.6f,cy-h*0.3f);
                    head.lineTo(cx+w*0.6f,cy+h*0.3f);
                    head.close();
                    c.drawPath(head,p);
                }
            }
        }
    }
    private static final class Stamp implements Mark {
        final String text;
        final int width,height;
        float x,y;
        Stamp(String text,int width,int height,float x,float y){
            this.text=text;this.width=width;this.height=height;this.x=x;this.y=y;
        }
        @Override public void draw(Canvas c,Paint p,boolean preview){
            p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
            p.setColor(INK);
            p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(Math.max(12,Math.min(width,height)*0.05f));
            float available=width*0.85f;
            float textWidth=p.measureText(text);
            if(textWidth>available)p.setTextSize(p.getTextSize()*available/textWidth);
            textWidth=p.measureText(text);
            float half=textWidth/2+4;
            float xx=Math.max(half,Math.min(width-half,x));
            float low=-p.ascent()+2,high=height-p.descent()-2;
            float yy=Math.max(low,Math.min(high,y));
            Paint boxPaint=new Paint(p);
            boxPaint.setColor(0xFF000000);
            boxPaint.setStyle(Paint.Style.FILL);
            c.drawRect(xx-textWidth/2-6,yy+p.descent()-2,xx+textWidth/2+6,yy-p.ascent()+2,boxPaint);
            p.setColor(0xFFFFFFFF);
            c.drawText(text,xx,yy,p);
        }
    }
    private static final class EditorView extends View {
        final Activity activity;final Bitmap original;final int width,height;
        final Paint bitmapPaint=new Paint(Paint.FILTER_BITMAP_FLAG);
        final Paint markPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF imageBox=new RectF();
        final ArrayList<Mark> changes=new ArrayList<>();
        final ArrayList<Runnable> history=new ArrayList<>();
        Tool tool=Tool.SIGN;
        ShapeType shapeType=ShapeType.RECT;
        int highlightColorIndex=0;
        String selectedStampText;
        TextView hint;Button undo,save;
        Mark live;
        Mark selected;
        float oldX,oldY,scale;
        int pointer=-1;
        AlertDialog child;

        EditorView(Activity activity,Bitmap original){
            super(activity);
            this.activity=activity;this.original=original;width=original.getWidth();height=original.getHeight();
            selectedStampText=L10n.t(activity,"APPROVATO");
            setBackgroundColor(0xFFDAE8E3);
            setContentDescription(L10n.t(activity,"Anteprima da modificare. Usa i comandi Firma, Testo, Filigrana, Oscura, Evidenziatore, Forme e Timbri."));
            setClickable(true);
        }

        void select(Tool next){
            if(live!=null)cancelStroke();
            tool=next;selected=null;refresh();
        }
        void selectHighlight(){
            if(live!=null)cancelStroke();
            tool=Tool.HIGHLIGHT;selected=null;
            showHighlightColorPicker();
        }
        void selectShape(){
            if(live!=null)cancelStroke();
            tool=Tool.SHAPE;selected=null;
            showShapeTypePicker();
        }
        void selectStamp(){
            if(live!=null)cancelStroke();
            tool=Tool.STAMP;selected=null;
            showStampPicker();
        }
        void showChild(AlertDialog overlay){
            dismissChild();child=overlay;
            overlay.setOnDismissListener(ignored->{if(child==overlay)child=null;});
            overlay.show();
        }
        void dismissChild(){
            AlertDialog overlay=child;child=null;
            if(overlay!=null)overlay.dismiss();
        }
        void showHighlightColorPicker(){
            String[] colors={L10n.t(activity,"Giallo"),L10n.t(activity,"Verde"),L10n.t(activity,"Rosa"),L10n.t(activity,"Blu")};
            int[] colorValues={HIGHLIGHT_YELLOW,HIGHLIGHT_GREEN,HIGHLIGHT_PINK,HIGHLIGHT_BLUE};
            AlertDialog.Builder builder=new AlertDialog.Builder(activity).setTitle(L10n.t(activity,"Colore evidenziatore"));
            builder.setSingleChoiceItems(colors,highlightColorIndex,(d,which)->{highlightColorIndex=which;d.dismiss();});
            showChild(builder.create());
        }
        void showShapeTypePicker(){
            String[] types={L10n.t(activity,"Rettangolo"),L10n.t(activity,"Ellisse"),L10n.t(activity,"Freccia")};
            AlertDialog.Builder builder=new AlertDialog.Builder(activity).setTitle(L10n.t(activity,"Tipo forma"));
            builder.setSingleChoiceItems(types,shapeType.ordinal(),(d,which)->{shapeType=ShapeType.values()[which];d.dismiss();});
            showChild(builder.create());
        }
        void showStampPicker(){
            String[] stamps={L10n.t(activity,"APPROVATO"),L10n.t(activity,"RISERVATO"),L10n.t(activity,"BOZZA"),L10n.t(activity,"COPIA"),L10n.t(activity,"ORIGINALE"),L10n.t(activity,"URGENTE"),L10n.t(activity,"FIRMATO"),L10n.t(activity,"ANNULLATO")};
            AlertDialog.Builder builder=new AlertDialog.Builder(activity).setTitle(L10n.t(activity,"Seleziona timbro"));
            builder.setItems(stamps,(d,which)->{
                selectedStampText=stamps[which];
                if(changes.size()>=MAX_CHANGES)return;
                select(Tool.STAMP);
                selected=new Stamp(selectedStampText,width,height,width/2f,height/2f);
                addMark(selected);refresh();d.dismiss();
            });
            showChild(builder.create());
        }
        void prompt(Tool next){
            EditText input=new EditText(activity);
            input.setSingleLine(true);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
            input.setHint(next==Tool.TEXT?L10n.t(activity,"Scrivi un'annotazione"):L10n.t(activity,"Esempio: COPIA"));
            if(next==Tool.WATERMARK){input.setText(L10n.t(activity,"COPIA"));input.selectAll();}
            final AlertDialog edit=new AlertDialog.Builder(activity)
                .setTitle(next==Tool.TEXT?L10n.t(activity,"Aggiungi testo"):L10n.t(activity,"Aggiungi filigrana"))
                .setView(input).setNegativeButton(L10n.t(activity,"Annulla"),null).setPositiveButton(L10n.t(activity,"Inserisci"),null).create();
            edit.setOnShowListener(d->edit.getButton(Dialog.BUTTON_POSITIVE).setOnClickListener(v->{
                String value=input.getText().toString().trim();
                if(value.isEmpty()){input.setError(L10n.t(activity,"Inserisci un testo"));return;}
                if(changes.size()>=MAX_CHANGES){input.setError(L10n.t(activity,"Troppe modifiche a questa pagina"));return;}
                select(next);
                selected=new Label(next,value,width,height,width/2f,height/2f);
                addMark(selected);refresh();edit.dismiss();
            }));
            Window w=edit.getWindow();
            if(w!=null)w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            input.requestFocus();showChild(edit);
        }
        void remember(Runnable revert){
            if(history.size()==MAX_CHANGES*4)history.remove(0);
            history.add(revert);
        }
        void addMark(Mark mark){
            changes.add(mark);
            remember(()->changes.remove(mark));
        }
        void undo(){
            if(live!=null){cancelStroke();return;}
            if(!history.isEmpty())history.remove(history.size()-1).run();
            selected=null;
            for(int i=changes.size()-1;i>=0;i--){
                Mark m=changes.get(i);
                if(m instanceof Label&&((Label)m).tool==tool){selected=(Label)m;break;}
                if(m instanceof Highlight&&tool==Tool.HIGHLIGHT){selected=null;break;}
                if(m instanceof Shape&&tool==Tool.SHAPE){selected=null;break;}
                if(m instanceof Stamp&&tool==Tool.STAMP){selected=null;break;}
            }
            refresh();
        }
        boolean hasRedaction(){for(Mark m:changes)if(m instanceof Block)return true;return false;}
        void refresh(){
            if(hint!=null)switch(tool){
                case SIGN:hint.setText(L10n.t(activity,"Firma: disegna direttamente sulla pagina. Non è una firma digitale."));break;
                case TEXT:hint.setText(L10n.t(activity,"Testo: tocca o trascina sulla pagina per spostare l'ultima annotazione."));break;
                case WATERMARK:hint.setText(L10n.t(activity,"Filigrana: tocca o trascina sulla pagina per spostarla."));break;
                case REDACT:hint.setText(L10n.t(activity,"Oscura: trascina un riquadro che copra interamente il dato, con margine."));break;
                case HIGHLIGHT:hint.setText(L10n.t(activity,"Evidenziatore: trascina per evidenziare un'area. Colore selezionato: ")+getHighlightColorName());break;
                case SHAPE:hint.setText(L10n.t(activity,"Forme: trascina per disegnare ")+getShapeTypeName()+L10n.t(activity,". Tocca il pulsante Forme per cambiare tipo."));break;
                case STAMP:hint.setText(L10n.t(activity,"Timbri: tocca per posizionare il timbro selezionato."));break;
            }
            if(undo!=null)undo.setEnabled(live!=null||!history.isEmpty());
            if(save!=null)save.setEnabled(live==null&&!changes.isEmpty());
            invalidate();
        }
        String getHighlightColorName(){
            String[] names={L10n.t(activity,"Giallo"),L10n.t(activity,"Verde"),L10n.t(activity,"Rosa"),L10n.t(activity,"Blu")};
            return names[Math.max(0,Math.min(highlightColorIndex,names.length-1))];
        }
        String getShapeTypeName(){
            String[] names={L10n.t(activity,"Rettangolo"),L10n.t(activity,"Ellisse"),L10n.t(activity,"Freccia")};
            return names[Math.max(0,Math.min(shapeType.ordinal(),names.length-1))];
        }

        @Override protected void onSizeChanged(int vw,int vh,int oldW,int oldH){
            int pad=dp(activity,8);
            scale=Math.max(0,Math.min((vw-2f*pad)/width,(vh-2f*pad)/height));
            float w=width*scale,h=height*scale;
            imageBox.set((vw-w)/2,(vh-h)/2,(vw+w)/2,(vh+h)/2);
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            if(scale<=0||original.isRecycled())return;
            c.save();
            c.translate(imageBox.left,imageBox.top);
            c.scale(scale,scale);
            drawPage(c,true);
            c.restore();
        }
        private void drawPage(Canvas c,boolean preview){
            c.save();c.clipRect(0,0,width,height);
            c.drawColor(Color.WHITE);
            c.drawBitmap(original,null,new RectF(0,0,width,height),bitmapPaint);
            // Redaction masks are applied last, independently of editing order.
            for(Mark m:changes)if(!(m instanceof Block))m.draw(c,markPaint,preview);
            if(live!=null&&live!=selected&&!(live instanceof Block))live.draw(c,markPaint,preview);
            for(Mark m:changes)if(m instanceof Block)m.draw(c,markPaint,false);
            if(live instanceof Block)live.draw(c,markPaint,true);
            c.restore();
        }
        Bitmap flatten(){
            Bitmap output=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            output.setHasAlpha(false);
            drawPage(new Canvas(output),false);
            return output;
        }
        @Override public boolean performClick(){return super.performClick();}
        @Override public boolean onTouchEvent(MotionEvent e){
            if(scale<=0)return false;
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                float screenX=e.getX(),screenY=e.getY();
                if(!imageBox.contains(screenX,screenY))return false;
                float x=ux(screenX),y=uy(screenY);
                boolean label=tool==Tool.TEXT||tool==Tool.WATERMARK||tool==Tool.STAMP;
                if(label&&selected==null)return false;
                if(!label&&changes.size()>=MAX_CHANGES){hint.setText(L10n.t(activity,"Limite modifiche: annulla l'ultima o crea la copia."));return true;}
                pointer=e.getPointerId(0);
                if(label){
                    if(selected instanceof Label){Label l=(Label)selected;oldX=l.x;oldY=l.y;live=l;l.x=x;l.y=y;}
                    else if(selected instanceof Stamp){Stamp s=(Stamp)selected;oldX=s.x;oldY=s.y;live=s;s.x=x;s.y=y;}
                    else if(selected instanceof Highlight){Highlight h=(Highlight)selected;oldX=h.x;oldY=h.y;live=h;h.extend(x,y);}
                    else if(selected instanceof Shape){Shape sh=(Shape)selected;oldX=sh.x;oldY=sh.y;live=sh;sh.extend(x,y);}
                }else if(tool==Tool.SIGN)live=new Signature(x,y,Math.max(1.7f,Math.min(width,height)*.005f));
                else if(tool==Tool.HIGHLIGHT)live=new Highlight(x,y,new int[]{HIGHLIGHT_YELLOW,HIGHLIGHT_GREEN,HIGHLIGHT_PINK,HIGHLIGHT_BLUE}[highlightColorIndex]);
                else if(tool==Tool.SHAPE)live=new Shape(shapeType,x,y,INK,0,Math.max(2f,Math.min(width,height)*.006f));
                else if(tool==Tool.STAMP){
                    // Stamp is placed on tap, not dragged
                    if(changes.size()>=MAX_CHANGES){hint.setText(L10n.t(activity,"Limite modifiche: annulla l'ultima o crea la copia."));return true;}
                    selected=new Stamp(selectedStampText,width,height,x,y);
                    addMark(selected);refresh();live=null;pointer=-1;return true;
                }
                else live=new Block(x,y);
                refresh();return true;
            }
            if(live==null)return false;
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN){
                cancelStroke();return true;
            }
            int i=e.findPointerIndex(pointer);
            if(i<0){cancelStroke();return true;}
            if(action==MotionEvent.ACTION_MOVE||action==MotionEvent.ACTION_UP){
                if(live instanceof Signature)for(int j=0;j<e.getHistorySize();j++)
                    update(ux(e.getHistoricalX(i,j)),uy(e.getHistoricalY(i,j)));
                update(ux(e.getX(i)),uy(e.getY(i)));
                if(action==MotionEvent.ACTION_UP){
                    if(live==selected){
                        if(selected instanceof Label){Label label=(Label)selected;float startX=oldX,startY=oldY;if(label.x!=startX||label.y!=startY)remember(()->{label.x=startX;label.y=startY;});}
                        else if(selected instanceof Stamp){Stamp s=(Stamp)selected;float startX=oldX,startY=oldY;if(s.x!=startX||s.y!=startY)remember(()->{s.x=startX;s.y=startY;});}
                        else if(selected instanceof Highlight){Highlight h=(Highlight)selected;float startX=oldX,startY=oldY;if(h.x!=startX||h.y!=startY)remember(()->{h.extend(startX,startY);});}
                        else if(selected instanceof Shape){Shape sh=(Shape)selected;float startX=oldX,startY=oldY;if(sh.x!=startX||sh.y!=startY)remember(()->{sh.extend(startX,startY);});}
                    }else if(!(live instanceof Block)||((Block)live).usable(Math.max(1,2.5f/scale)))addMark(live);
                    live=null;pointer=-1;performClick();
                }
                refresh();return true;
            }
            return true;
        }
        private void update(float x,float y){
            if(live instanceof Signature)((Signature)live).extend(x,y);
            else if(live instanceof Block)((Block)live).extend(x,y);
            else if(live instanceof Highlight)((Highlight)live).extend(x,y);
            else if(live instanceof Shape)((Shape)live).extend(x,y);
            else if(live instanceof Label){Label p=(Label)live;p.x=x;p.y=y;}
        }
        private float ux(float x){return Math.max(0,Math.min(width,(x-imageBox.left)/scale));}
        private float uy(float y){return Math.max(0,Math.min(height,(y-imageBox.top)/scale));}
        private void cancelStroke(){
            if(live!=null&&live==selected){
                if(selected instanceof Label){Label l=(Label)selected;l.x=oldX;l.y=oldY;}
                else if(selected instanceof Stamp){Stamp s=(Stamp)selected;s.x=oldX;s.y=oldY;}
                else if(selected instanceof Highlight){Highlight h=(Highlight)selected;h.extend(oldX,oldY);}
                else if(selected instanceof Shape){Shape sh=(Shape)selected;sh.extend(oldX,oldY);}
            }
            live=null;pointer=-1;refresh();
        }
    }
}