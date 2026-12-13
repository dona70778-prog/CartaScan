package it.cartascan.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.database.Cursor;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.os.Bundle;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import com.google.mlkit.vision.documentscanner.*;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.google.android.gms.tasks.Tasks;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

public final class MainActivity extends Activity {
    private static final int SCAN=1, IMPORT=2, EXPORT=3, IMPORT_PDF=4, EXPORT_TXT=5, EXPORT_SEARCHABLE=6, LIMIT=20;
    private static final int INK=0xff173338, PETROL=0xff133c43, GREEN=0xff176760,
        PAPER=0xfff1f6f4, WHITE=0xffffffff, MUTED=0xff4a6668, ORANGE=0xffffba7b;
    private static final Pattern ID=Pattern.compile("[0-9a-f-]{36}");
    private final ExecutorService queue=Executors.newSingleThreadExecutor();
    private File library;
    private LinearLayout root, body;
    private ScrollView scroll;
    private android.app.ProgressDialog progress;
    private String current, pending, scanAppend, searchableDraft;
    private int page;
    private boolean busy;

    static final class Doc {
        final File dir;
        final ArrayList<Sheet> sheets=new ArrayList<>();
        String name;
        Doc(File dir,String name){this.dir=dir;this.name=name;}
    }
    static final class Sheet {
        final String file;
        int turn;
        Sheet(String file,int turn){this.file=file;this.turn=turn;}
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        library=new File(getFilesDir(),"documents");
        library.mkdirs();
        if(b!=null){current=b.getString("current");pending=b.getString("pending");scanAppend=b.getString("scanAppend");searchableDraft=b.getString("searchableDraft");page=b.getInt("page");}
        render();
    }

    @Override public void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);b.putString("current",current);b.putString("pending",pending);b.putString("scanAppend",scanAppend);b.putString("searchableDraft",searchableDraft);b.putInt("page",page);
    }
    @Override public void onDestroy() {
        if(progress!=null){progress.dismiss();progress=null;}
        queue.shutdown();
        super.onDestroy();
    }
    @Override public void onBackPressed(){if(busy)return;if(current!=null){current=null;render();}else super.onBackPressed();}

    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable round(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private LinearLayout col(){LinearLayout x=new LinearLayout(this);x.setOrientation(1);return x;}
    private TextView text(String s,int size,int color,boolean bold){
        TextView x=new TextView(this);x.setText(s);x.setTextColor(color);x.setTextSize(size);x.setLineSpacing(dp(2),1);
        if(bold)x.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return x;
    }
    private void add(LinearLayout parent,View v,int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);parent.addView(v,lp);
    }
    private Button btn(String label, boolean primary,Runnable action){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(15);
        b.setMinHeight(dp(48));b.setTextColor(primary?WHITE:PETROL);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x35a5baae),round(primary?GREEN:0xffe3eeeb,12),null));
        b.setPadding(dp(10),dp(8),dp(10),dp(8));b.setOnClickListener(v->{if(!busy)action.run();});return b;
    }
    private void row(LinearLayout box,Button... buttons){
        LinearLayout r=new LinearLayout(this);r.setOrientation(0);
        for(int i=0;i<buttons.length;i++){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.leftMargin=i==0?0:dp(8);r.addView(buttons[i],lp);
        }
        add(box,r,8);
    }

    private void render(){
        root=col();root.setBackgroundColor(PAPER);
        if(android.os.Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(a.left,a.top,a.right,a.bottom);return i;
        });
        setContentView(root);
        LinearLayout head=col();head.setPadding(dp(20),dp(13),dp(20),dp(13));head.setBackgroundColor(PETROL);
        add(head,text("CARTASCAN  /  SCANNER DOCUMENTI",12,ORANGE,true),0);
        add(head,text(current==null?"Il tuo archivio":"Documento",25,WHITE,true),2);add(root,head,0);
        scroll=new ScrollView(this);scroll.setFillViewport(true);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=col();body.setPadding(dp(16),dp(14),dp(16),dp(24));scroll.addView(body);
        if(current!=null){
            try{detail(read(current)); return;}catch(Exception e){current=null;info("Documento non disponibile.");}
        }
        add(body,text("Scansiona, controlla il ritaglio e salva.",19,INK,true),0);
        add(body,btn("Scansiona documento",true,()->scan(null,LIMIT)),14);
        row(body,btn("Importa foto",false,this::pick),btn("Importa PDF",false,this::pickPdf));
        add(body,text("Scansioni e testo restano su questo dispositivo. Il primo avvio dello scanner può richiedere Internet.",13,MUTED,false),13);
        add(body,text("Documenti salvati",18,INK,true),22);
        File[] dirs=library.listFiles(f->f.isDirectory()&&ID.matcher(f.getName()).matches());
        int count=0;
        if(dirs!=null){
            Arrays.sort(dirs, Comparator.comparingLong((File d)->new File(d,"index.json").lastModified()).reversed());
            for(File dir:dirs)try{
                Doc d=read(dir.getName());count++;
                add(body,btn(d.name+"\n"+d.sheets.size()+(d.sheets.size()==1?" pagina":" pagine"),false,()->open(d.dir.getName())),8);
            }catch(Exception ignored){}
        }
        if(count==0)add(body,text("Nessuna scansione salvata.",15,MUTED,false),8);
        add(body,text("CartaScan 1.0.0 · beta 3",12,MUTED,false),22);
    }

    private void open(String id){current=id;page=0;render();}
    private void detail(Doc d) throws IOException {
        page=Math.min(Math.max(0,page),d.sheets.size()-1);
        Sheet sheet=d.sheets.get(page);
        add(body,btn("‹ Archivio",false,()->{current=null;render();}),0);
        add(body,text(d.name,23,INK,true),12);
        add(body,text("Pagina "+(page+1)+" di "+d.sheets.size(),15,MUTED,true),6);
        ImageView preview=new ImageView(this);preview.setBackground(round(WHITE,12));preview.setContentDescription("Anteprima della pagina "+(page+1));
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);preview.setImageBitmap(bitmap(d,sheet,800));
        LinearLayout.LayoutParams img=new LinearLayout.LayoutParams(-1,dp(300));img.topMargin=dp(10);body.addView(preview,img);
        Button prev=btn("‹ Prec.",false,()->{--page;render();}),next=btn("Succ. ›",false,()->{++page;render();});
        prev.setEnabled(page>0);next.setEnabled(page+1<d.sheets.size());row(body,prev,next);
        row(body,btn("Ruota 90°",false,()->edit(d,()->sheet.turn=(sheet.turn+90)%360)),
            btn("Sposta prima",false,()->{if(page>0)edit(d,()->{Collections.swap(d.sheets,page,page-1);page--;});}));
        row(body,btn("Rimuovi pagina",false,()->{
            if(d.sheets.size()<=1){info("Per rimuovere l’ultima pagina, elimina il documento.");return;}
            confirm("Rimuovere questa pagina?",()->{
                edit(d,()->d.sheets.remove(sheet));
                if(!d.sheets.contains(sheet) && !containsSheetOnDisk(d.dir.getName(),sheet.file))new File(d.dir,sheet.file).delete();
            });
        }),btn("Rinomina",false,()->rename(d)));
        row(body,btn("Aggiungi foto",false,()->{if(d.sheets.size()<LIMIT)pick();else info("Limite: "+LIMIT+" pagine.");}),btn("Leggi testo",false,()->ocr(d)));
        add(body,btn("Scansiona altre pagine",false,()->{if(d.sheets.size()<LIMIT)scan(d.dir.getName(),LIMIT-d.sheets.size());else info("Limite: "+LIMIT+" pagine.");}),8);
        add(body,btn("Salva PDF",true,()->pickPdfMode(d,false)),12);
        row(body,btn("Condividi PDF",false,()->pickPdfMode(d,true)),btn("Condividi JPG",false,()->jpg(d,sheet)));
        add(body,btn("Unisci con un altro documento",false,()->mergePicker(d)),8);
        add(body,btn("Elimina documento",false,()->confirm("Eliminare il documento e le pagine?",()->run("Eliminazione…",()->{
            deleteTree(d.dir);return null;
        },x->{current=null;render();}))),12);
    }

    private boolean containsSheetOnDisk(String id,String file){
        try{return read(id).sheets.stream().anyMatch(x->x.file.equals(file));}catch(Exception e){return true;}
    }
    private void edit(Doc d,Runnable change){
        try{change.run();write(d);}catch(Exception e){info("Impossibile salvare la modifica.");}
        render();
    }
    private void rename(Doc d){
        EditText input=new EditText(this);input.setSingleLine(true);input.setText(d.name);input.selectAll();
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        new AlertDialog.Builder(this).setTitle("Rinomina documento").setView(input)
            .setNegativeButton("Annulla",null).setPositiveButton("Salva",(x,y)->{
                String v=input.getText().toString().trim();if(!v.isEmpty())edit(d,()->d.name=v);
            }).show();
    }
    private void confirm(String s,Runnable action){new AlertDialog.Builder(this).setMessage(s).setNegativeButton("Annulla",null).setPositiveButton("Elimina",(d,w)->action.run()).show();}
    private void info(String s){if(!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setMessage(s).setPositiveButton("OK",null).show();}

    private void scan(String append,int limit){
        busy=true;scanAppend=append;
        GmsDocumentScannerOptions options=new GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true).setPageLimit(limit)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build();
        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener(this,sender->{
                try {startIntentSenderForResult(sender,SCAN,null,0,0,0);}
                catch(IntentSender.SendIntentException e){busy=false;info("Impossibile aprire lo scanner. Usa Importa foto.");}
            }).addOnFailureListener(this,e->{busy=false;info("Lo scanner non è disponibile. Controlla Google Play Services e la connessione al primo avvio, oppure usa Importa foto.");});
    }
    private void pick(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{startActivityForResult(i,IMPORT);}catch(ActivityNotFoundException e){info("Il selettore di immagini non è disponibile.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==SCAN)busy=false;
        if(request==EXPORT_SEARCHABLE){
            String draft=searchableDraft;searchableDraft=null;
            if(draft!=null&&result==RESULT_OK&&data!=null&&data.getData()!=null)exportPreparedPdf(data.getData(),draft);
            return;
        }
        if(request==EXPORT_TXT){saveText(result==RESULT_OK&&data!=null?data.getData():null);return;}
        if(request==IMPORT_PDF){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null){
                Uri incoming=data.getData();
                run("Importazione PDF…",()->importPdf(incoming),this::open);
            }
            return;
        }
        if(request==EXPORT){
            String id=pending;pending=null;
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&id!=null)try{pdf(read(id),data.getData());}catch(Exception e){info("Documento non disponibile.");}
            return;
        }
        if(result!=RESULT_OK||data==null||!(request==SCAN||request==IMPORT))return;
        ArrayList<Uri> uris=new ArrayList<>();
        if(request==SCAN){
            GmsDocumentScanningResult resultPages=GmsDocumentScanningResult.fromActivityResultIntent(data);
            if(resultPages!=null&&resultPages.getPages()!=null) for(GmsDocumentScanningResult.Page p:resultPages.getPages())uris.add(p.getImageUri());
        }else if(data.getClipData()!=null) {
            for(int i=0;i<data.getClipData().getItemCount()&&i<=LIMIT;i++)uris.add(data.getClipData().getItemAt(i).getUri());
        }else if(data.getData()!=null) uris.add(data.getData());
        if(uris.isEmpty()){info("Nessuna pagina ricevuta.");return;}
        String append=request==IMPORT?current:scanAppend;
        if(request==SCAN)scanAppend=null;
        run("Salvataggio delle pagine…",()->store(uris,append),this::open);
    }

    private Doc read(String id) throws Exception {
        if(id==null||!ID.matcher(id).matches())throw new IOException("Invalid document");
        File dir=new File(library,id);
        JSONObject j=new JSONObject(new String(new AtomicFile(new File(dir,"index.json")).readFully(),StandardCharsets.UTF_8));
        Doc d=new Doc(dir,j.getString("name"));JSONArray pages=j.getJSONArray("pages");
        if(pages.length()<1||pages.length()>LIMIT)throw new IOException("Invalid page count");
        for(int i=0;i<pages.length();i++){
            JSONObject row=pages.getJSONObject(i);
            String f=row.getString("file");int angle=row.getInt("turn");
            if(!f.matches("[0-9a-f-]{36}\\.jpg")||angle<0||angle>=360||angle%90!=0||!new File(dir,f).isFile())throw new IOException("Invalid page");
            d.sheets.add(new Sheet(f,angle));
        }return d;
    }
    private void write(Doc d) throws Exception {
        JSONObject j=new JSONObject();j.put("name",d.name);JSONArray a=new JSONArray();
        for(Sheet s:d.sheets)a.put(new JSONObject().put("file",s.file).put("turn",s.turn));j.put("pages",a);
        AtomicFile dst=new AtomicFile(new File(d.dir,"index.json"));FileOutputStream stream=dst.startWrite();
        try{stream.write(j.toString().getBytes(StandardCharsets.UTF_8));dst.finishWrite(stream);}
        catch(Exception e){dst.failWrite(stream);throw e;}
    }
    private String store(List<Uri> uris,String id) throws Exception {
        Doc d=id==null?new Doc(new File(library,UUID.randomUUID().toString()),"Scansione "+new SimpleDateFormat("dd-MM-yyyy HH.mm",Locale.ITALY).format(new Date())):read(id);
        if(d.sheets.size()+uris.size()>LIMIT)throw new IOException("Puoi salvare al massimo "+LIMIT+" pagine in un documento.");
        if(id==null&&!d.dir.mkdir())throw new IOException("Spazio non disponibile.");
        ArrayList<File> created=new ArrayList<>();
        try{
            for(Uri uri:uris){
                if(uri==null||!"content".equals(uri.getScheme()))throw new IOException("File non valido.");
                Bitmap bitmap=decode(ImageDecoder.createSource(getContentResolver(),uri),2560);
                String name=UUID.randomUUID()+".jpg";File f=new File(d.dir,name);created.add(f);
                try(FileOutputStream s=new FileOutputStream(f)){
                    if(!bitmap.compress(Bitmap.CompressFormat.JPEG,92,s))throw new IOException("Impossibile salvare l’immagine.");
                }finally{bitmap.recycle();}
                d.sheets.add(new Sheet(name,0));
            }
            write(d);return d.dir.getName();
        }catch(Exception e){
            for(File f:created)f.delete();
            if(id==null)d.dir.delete();
            throw e;
        }
    }
    private static Bitmap decode(ImageDecoder.Source src,int bound) throws IOException {
        return ImageDecoder.decodeBitmap(src,(d,info,s)->{
            int w=info.getSize().getWidth(), h=info.getSize().getHeight();
            float k=Math.min(1f,(float)bound/Math.max(w,h));
            if(k<1)d.setTargetSize(Math.max(1,Math.round(w*k)),Math.max(1,Math.round(h*k)));
            d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }
    private Bitmap bitmap(Doc d,Sheet s,int bound) throws IOException {
        Bitmap b=decode(ImageDecoder.createSource(new File(d.dir,s.file)),bound);
        if(s.turn==0)return b;
        Matrix m=new Matrix();m.postRotate(s.turn);
        Bitmap rotated=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),m,true);
        if(rotated!=b)b.recycle();
        return rotated;
    }
    private static void deleteTree(File f) throws IOException {
        File[] children=f.listFiles();if(children!=null)for(File c:children)deleteTree(c);
        if(!f.delete())throw new IOException("Impossibile completare l’eliminazione.");
    }
    private static String safeName(String name){
        String n=name.replaceAll("[^\\p{L}\\p{N} ._-]","_").trim();return n.isEmpty()||n.startsWith(".")?"Scansione":n;
    }
    private void choosePdf(Doc d){
        pending=d.dir.getName();
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_TITLE,safeName(d.name)+".pdf");
        try{startActivityForResult(i,EXPORT);}catch(ActivityNotFoundException e){pending=null;info("Il selettore File non è disponibile.");}
    }
    private File output(Doc d,String name){
        File out=new File(d.dir,"export");out.mkdirs();return new File(out,name);
    }
    private void pdf(Doc d,Uri destination){
        run("Preparazione PDF…",()->{
            File f=output(d,safeName(d.name)+".pdf");
            PdfDocument doc=new PdfDocument();
            try{
                int number=0;
                for(Sheet sheet:d.sheets){
                    Bitmap b=bitmap(d,sheet,1900);
                    try{
                        int w=b.getWidth()>b.getHeight()?842:595,h=w==842?595:842;
                        PdfDocument.Page p=doc.startPage(new PdfDocument.PageInfo.Builder(w,h,++number).create());
                        Canvas can=p.getCanvas();can.drawColor(Color.WHITE);
                        float scale=Math.min((w-30f)/b.getWidth(),(h-30f)/b.getHeight());
                        float bw=b.getWidth()*scale,bh=b.getHeight()*scale;
                        can.drawBitmap(b,null,new RectF((w-bw)/2,(h-bh)/2,(w+bw)/2,(h+bh)/2),new Paint(Paint.FILTER_BITMAP_FLAG));
                        doc.finishPage(p);
                    }finally{b.recycle();}
                }
                try(OutputStream o=new BufferedOutputStream(new FileOutputStream(f))){doc.writeTo(o);}
            }catch(Exception e){f.delete();throw e;}finally{doc.close();}
            if(destination!=null){
                try(OutputStream o=getContentResolver().openOutputStream(destination,"wt")){
                    if(o==null)throw new IOException("Destinazione non disponibile.");Files.copy(f.toPath(),o);
                }
            }return f;
        },f->{if(destination==null)share(f,"application/pdf");else Toast.makeText(this,"PDF salvato",Toast.LENGTH_LONG).show();});
    }
    private void jpg(Doc d,Sheet sheet){
        run("Preparazione immagine…",()->{
            File target=output(d,safeName(d.name)+"-"+sheet.file.substring(0,8)+".jpg");
            Bitmap b=bitmap(d,sheet,2560);
            try(FileOutputStream out=new FileOutputStream(target)){
                if(!b.compress(Bitmap.CompressFormat.JPEG,94,out))throw new IOException("JPG non disponibile.");
            }finally{b.recycle();}
            return target;
        },file->share(file,"image/jpeg"));
    }
    private void share(File f,String type){
        Uri u=FileProvider.getUriForFile(this,getPackageName()+".files",f);
        Intent i=new Intent(Intent.ACTION_SEND).setType(type);
        i.putExtra(Intent.EXTRA_STREAM,u);i.setClipData(ClipData.newRawUri("Documento",u));i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i,"Condividi documento"));
    }
    private void ocr(Doc d){
        run("Lettura testo sul dispositivo…",()->{
            StringBuilder t=new StringBuilder();int number=0;
            try(var recognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)){
                for(Sheet s:d.sheets){
                    Bitmap b=bitmap(d,s,2400);
                    try{
                        String content=Tasks.await(recognizer.process(InputImage.fromBitmap(b,0)),25,TimeUnit.SECONDS).getText();
                        t.append("Pagina ").append(++number).append("\n").append(content.trim().isEmpty()?"[Nessun testo rilevato]":content).append("\n\n");
                    }finally{b.recycle();}
                }
            }
            return t.toString().trim();
        },value->{
            EditText field=new EditText(this);field.setText(value);field.setMinLines(4);field.setMaxLines(12);
            new AlertDialog.Builder(this).setTitle("Testo rilevato · controlla il risultato").setView(field)
                .setNegativeButton("Chiudi",null).setNeutralButton("Salva TXT",(a,b)->chooseText(d,field.getText())).setPositiveButton("Copia",(a,b)->{
                    ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Testo scansione",field.getText()));
                }).show();
        });
    }


    private void pickPdfMode(Doc d,boolean sharing){
        new AlertDialog.Builder(this).setTitle(sharing?"Condividi PDF":"Salva PDF")
            .setItems(new String[]{"PDF ricercabile · riconosce il testo","PDF immagine · senza OCR"},(dialog,which)->{
                if(which==0)searchable(d,sharing);
                else if(sharing)pdf(d,null);
                else choosePdf(d);
            }).setNegativeButton("Annulla",null).show();
    }

    private void searchable(Doc d,boolean sharing){
        run("Riconoscimento OCR e creazione PDF…",()->{
            File target=output(d,safeName(d.name)+" - ricercabile.pdf");
            File t=File.createTempFile("ocr-pdf-",".tmp",target.getParentFile());
            int found=0;
            try{
                try(SearchablePdf pdf=new SearchablePdf(new BufferedOutputStream(new FileOutputStream(t)),d.sheets.size());
                    var engine=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)){
                    Paint measure=new Paint();
                    measure.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
                    measure.setTextSize(1000);
                    for(Sheet sheet:d.sheets){
                        Bitmap b=bitmap(d,sheet,2240);
                        try{
                            var result=Tasks.await(engine.process(InputImage.fromBitmap(b,0)),25,TimeUnit.SECONDS);
                            ArrayList<SearchablePdf.Line> lines=new ArrayList<>();
                            for(var block:result.getTextBlocks())for(var line:block.getLines()){
                                Rect r=line.getBoundingBox();
                                String v=SearchablePdf.clean(line.getText());
                                if(r==null||r.isEmpty()||v.isEmpty())continue;
                                double em=Math.max(.01,measure.measureText(SearchablePdf.latinDisplay(v))/1000);
                                lines.add(new SearchablePdf.Line(v,r.left,r.top,r.right,r.bottom,em));
                            }
                            found+=lines.size();
                            try(ByteArrayOutputStream image=new ByteArrayOutputStream()){
                                if(!b.compress(Bitmap.CompressFormat.JPEG,93,image))throw new IOException("Impossibile salvare la pagina.");
                                pdf.page(image.toByteArray(),b.getWidth(),b.getHeight(),lines);
                            }
                        }finally{b.recycle();}
                    }
                    if(found==0)throw new IOException("Nessun testo rilevato. Puoi usare l’opzione PDF immagine.");
                    pdf.finish();
                }
                Files.move(t.toPath(),target.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return target;
            }finally{t.delete();}
        },f->{if(sharing)share(f,"application/pdf");else choosePreparedPdf(d,f);});
    }

    private void choosePreparedPdf(Doc d,File file){
        searchableDraft=d.dir.getName()+"/export/"+file.getName();
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_TITLE,file.getName());
        try{startActivityForResult(intent,EXPORT_SEARCHABLE);}catch(ActivityNotFoundException e){
            searchableDraft=null;info("Il selettore File non è disponibile.");
        }
    }

    private void exportPreparedPdf(Uri destination,String relative){
        run("Salvataggio PDF ricercabile…",()->{
            File f=new File(library,relative).getCanonicalFile();
            String prefix=library.getCanonicalPath()+File.separator;
            if(!f.getPath().startsWith(prefix)||!f.isFile())throw new IOException("PDF non disponibile.");
            try(OutputStream output=getContentResolver().openOutputStream(destination,"wt")){
                if(output==null)throw new IOException("Destinazione non disponibile.");
                Files.copy(f.toPath(),output);
            }
            return null;
        },x->Toast.makeText(this,"PDF ricercabile salvato",Toast.LENGTH_LONG).show());
    }

    private static final long PDF_IMPORT_LIMIT=80L*1024*1024;

    private void pickPdf() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(i,IMPORT_PDF);}catch(ActivityNotFoundException e){info("Il selettore dei PDF non è disponibile.");}
    }

    private String pdfName(Uri uri){
        try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()){
                String n=c.getString(0);
                if(n!=null){n=n.replaceFirst("(?i)\\.pdf$","").replaceAll("[\\p{Cntrl}]"," ").trim();
                    if(!n.isEmpty())return n.substring(0,Math.min(n.length(),80));}
            }
        }catch(RuntimeException ignored){}
        return "Documento importato";
    }

    private String importPdf(Uri uri) throws Exception {
        if(!"content".equals(uri.getScheme()))throw new IOException("PDF non valido.");
        File source=File.createTempFile("pdf-import-",".pdf",getCacheDir());
        Doc draft=new Doc(new File(library,UUID.randomUUID().toString()),pdfName(uri));
        CompletableFuture<IPdfImport> remote=new CompletableFuture<>();
        ServiceConnection link=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName name,android.os.IBinder binder){remote.complete(IPdfImport.Stub.asInterface(binder));}
            @Override public void onServiceDisconnected(ComponentName name){remote.completeExceptionally(new IOException("Lettore PDF non disponibile."));}
            @Override public void onNullBinding(ComponentName name){onServiceDisconnected(name);}
            @Override public void onBindingDied(ComponentName name){onServiceDisconnected(name);}
        };
        android.content.Context ctx=getApplicationContext();
        boolean bound=false, committed=false;
        try{
            try(InputStream input=getContentResolver().openInputStream(uri);
                OutputStream out=new BufferedOutputStream(new FileOutputStream(source))){
                if(input==null)throw new IOException("PDF non leggibile.");
                byte[] chunk=new byte[32768];long bytes=0;int n;
                while((n=input.read(chunk))!=-1){
                    bytes+=n;if(bytes>PDF_IMPORT_LIMIT)throw new IOException("Il PDF supera 80 MB.");
                    out.write(chunk,0,n);
                }
            }
            bound=ctx.bindService(new Intent(ctx,PdfImportService.class),link,Context.BIND_AUTO_CREATE);
            if(!bound)throw new IOException("Lettore PDF non disponibile.");
            IPdfImport parser=remote.get(15,TimeUnit.SECONDS);
            int count;
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY)){count=parser.pages(fd);}
            if(count==-2)throw new IOException("Il PDF è protetto. Seleziona un PDF senza password.");
            if(count<1)throw new IOException("PDF non leggibile o privo di pagine.");
            if(count>LIMIT)throw new IOException("Il PDF supera il limite di "+LIMIT+" pagine.");
            if(!draft.dir.mkdir())throw new IOException("Spazio non disponibile.");
            for(int j=0;j<count;j++){
                String name=UUID.randomUUID()+".jpg";File image=new File(draft.dir,name);
                try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY);
                    ParcelFileDescriptor out=ParcelFileDescriptor.open(image,ParcelFileDescriptor.MODE_WRITE_ONLY|ParcelFileDescriptor.MODE_CREATE|ParcelFileDescriptor.MODE_TRUNCATE)){
                    if(!parser.render(fd,j,out)||image.length()==0)throw new IOException("Impossibile leggere la pagina "+(j+1)+".");
                }
                draft.sheets.add(new Sheet(name,0));
            }
            write(draft);committed=true;return draft.dir.getName();
        }finally{
            if(bound)ctx.unbindService(link);
            source.delete();
            if(!committed&&draft.dir.exists())try{deleteTree(draft.dir);}catch(IOException ignored){}
        }
    }

    private void mergePicker(Doc first){
        File[] dirs=library.listFiles(f->f.isDirectory()&&ID.matcher(f.getName()).matches()&&!f.equals(first.dir));
        ArrayList<Doc> options=new ArrayList<>();
        if(dirs!=null)for(File dir:dirs)try{options.add(read(dir.getName()));}catch(Exception ignored){}
        if(options.isEmpty()){info("Servono almeno due documenti nell’archivio.");return;}
        options.sort(Comparator.comparing(d->d.name,String.CASE_INSENSITIVE_ORDER));
        String[] names=new String[options.size()];
        for(int j=0;j<names.length;j++)names[j]=options.get(j).name+" · "+options.get(j).sheets.size()+" pag.";
        new AlertDialog.Builder(this).setTitle("Unisci dopo questo documento")
            .setItems(names,(picker,which)->{
                Doc second=options.get(which);
                if(first.sheets.size()+second.sheets.size()>LIMIT){info("Il documento unito supererebbe "+LIMIT+" pagine.");return;}
                run("Creazione di una nuova copia…",()->merge(first,second),this::open);
            }).setNegativeButton("Annulla",null).show();
    }

    private String merge(Doc first,Doc second) throws Exception {
        Doc mixed=new Doc(new File(library,UUID.randomUUID().toString()),"Unione "+new SimpleDateFormat("dd-MM-yyyy HH.mm",Locale.ITALY).format(new Date()));
        if(first.sheets.size()+second.sheets.size()>LIMIT)throw new IOException("Troppe pagine per l’unione.");
        if(!mixed.dir.mkdir())throw new IOException("Spazio non disponibile.");
        boolean committed=false;
        try{
            for(Doc source:Arrays.asList(first,second))for(Sheet sheet:source.sheets){
                String file=UUID.randomUUID()+".jpg";
                Files.copy(new File(source.dir,sheet.file).toPath(),new File(mixed.dir,file).toPath());
                mixed.sheets.add(new Sheet(file,sheet.turn));
            }
            write(mixed);committed=true;return mixed.dir.getName();
        }finally{
            if(!committed)try{deleteTree(mixed.dir);}catch(IOException ignored){}
        }
    }

    private final static String TEXT_DRAFT="ocr-export-draft.txt";
    private void chooseText(Doc d,CharSequence value){
        try {
            Files.write(new File(getCacheDir(),TEXT_DRAFT).toPath(),value.toString().getBytes(StandardCharsets.UTF_8));
            Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE);
            i.putExtra(Intent.EXTRA_TITLE,safeName(d.name)+".txt");
            startActivityForResult(i,EXPORT_TXT);
        }catch(IOException|ActivityNotFoundException e){
            new File(getCacheDir(),TEXT_DRAFT).delete();info("Impossibile preparare il file di testo.");
        }
    }

    private void saveText(Uri uri){
        File draft=new File(getCacheDir(),TEXT_DRAFT);
        if(uri==null){draft.delete();return;}
        run("Salvataggio TXT…",()->{
            try(OutputStream o=getContentResolver().openOutputStream(uri,"wt")){
                if(o==null)throw new IOException("Destinazione non disponibile.");
                Files.copy(draft.toPath(),o);
            }finally{draft.delete();}
            return null;
        },x->Toast.makeText(this,"TXT salvato",Toast.LENGTH_LONG).show());
    }
    private <T> void run(String label,Callable<T> action,java.util.function.Consumer<T> done){
        if(busy)return;
        busy=true;progress=ProgressDialog.show(this,"CartaScan",label,true,false);
        queue.execute(()->{
            T value=null;String error=null;
            try{value=action.call();}catch(Exception e){
                error=e instanceof IOException&&e.getMessage()!=null&&!e.getMessage().contains("/")&&!e.getMessage().contains("\\")?e.getMessage():"Operazione non riuscita. Riprova con un altro file.";
            }
            T result=value;String message=error;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                if(progress!=null)progress.dismiss();progress=null;busy=false;
                if(message!=null)info(message);else done.accept(result);
            });
        });
    }
}
