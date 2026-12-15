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
import android.os.Build;
import android.provider.MediaStore;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import com.google.mlkit.vision.documentscanner.*;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions;
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;
import com.google.android.gms.tasks.Tasks;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import it.cartascan.app.MultiImageToPdf;
import it.cartascan.app.IOfficeImport;
import it.cartascan.app.PdfCompressor;
import it.cartascan.app.BatchOcrManager;
import it.cartascan.app.DocumentTemplate;
import it.cartascan.app.ZipExport;
import it.cartascan.app.PdfPageEditor;
import it.cartascan.app.ArchiveUnpacker;
import it.cartascan.app.TextToSpeechHelper;

public final class MainActivity extends Activity {
    private static final int SCAN=1, IMPORT=2, EXPORT=3, IMPORT_PDF=4, EXPORT_TXT=5, EXPORT_SEARCHABLE=6, BACKUP_IN=7, BACKUP_OUT=8, IMPORT_OFFICE=9, IMPORT_IMAGES_TO_PDF=10, COMPRESS_PDF=11, ZIP_EXPORT=12, IMPORT_ARCHIVE=13, MERGE_SPLIT_PDF=14, LIMIT=20;
    private static final int INK=0xff232831, STEEL=0xff363d47, SLATE=0xff465260,
        PAPER=0xffeff1f4, WHITE=0xffffffff, MUTED=0xff515b68, ORANGE=0xffffbe80;
    private static final Pattern ID=Pattern.compile("[0-9a-f-]{36}");
    private final ExecutorService queue=Executors.newSingleThreadExecutor();
    private File library;
    private ArchiveGate gate;
    private AlertDialog editorDialog;
    private String archiveQuery="";
    private String pendingQrResult;
    private LinearLayout root, body;
    private ScrollView scroll;
    private android.app.ProgressDialog progress;
    private String current, pending, scanAppend, searchableDraft;
    private File compressSourcePdf;
    private PdfCompressor.Quality compressQuality=PdfCompressor.Quality.MEDIUM;
    private String scanType;
    private int scanRequired;
    private int activeScript;
    private static final String[] OCR_SCRIPTS={"Latino · italiano e altre lingue","Cinese","Giapponese","Coreano","Devanagari · ad es. hindi"};
    private int page;
    private boolean busy;
    private TextToSpeechHelper.TtsManager ttsManager;

    static final class Doc {
        final File dir;
        final ArrayList<Sheet> sheets=new ArrayList<>();
        String name, folder="";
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
        gate=new ArchiveGate(this,this::render);
        activeScript=Math.max(0,Math.min(OCR_SCRIPTS.length-1,getPreferences(MODE_PRIVATE).getInt("ocr_script",0)));
        ttsManager=new TextToSpeechHelper.TtsManager(this);
        if(b!=null){current=b.getString("current");pending=b.getString("pending");scanAppend=b.getString("scanAppend");scanType=b.getString("scanType");scanRequired=b.getInt("scanRequired");searchableDraft=b.getString("searchableDraft");page=b.getInt("page");}
        render();
    }

    @Override protected void onStart(){super.onStart();if(gate!=null)gate.onStart();}
    @Override protected void onStop(){
        if(ttsManager!=null)ttsManager.stop();
        if(gate!=null&&gate.isEnabled())hidePrivateDialogs();
        if(gate!=null)gate.onStop();
        super.onStop();
    }

    @Override public void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);b.putString("current",current);b.putString("pending",pending);b.putString("scanAppend",scanAppend);b.putString("scanType",scanType);b.putInt("scanRequired",scanRequired);b.putString("searchableDraft",searchableDraft);b.putInt("page",page);
    }
    @Override public void onDestroy() {
        hidePrivateDialogs();clearBackupPassword();if(gate!=null)gate.close();
        if(progress!=null){progress.dismiss();progress=null;}
        if(ttsManager!=null)ttsManager.shutdown();
        queue.shutdown();
        super.onDestroy();
    }
    @Override public void onBackPressed(){if(busy)return;if(current!=null){current=null;render();}else super.onBackPressed();}

    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable round(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private LinearLayout col(){LinearLayout x=new LinearLayout(this);x.setOrientation(1);return x;}
    private GradientDrawable brushedSteel(int radius){
        GradientDrawable shade=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            new int[]{0xff535f6c,0xff444e59,0xff303740});
        shade.setCornerRadius(dp(radius));
        return shade;
    }
    private TextView text(String s,int size,int color,boolean bold){
        TextView x=new TextView(this);x.setText(s);x.setTextColor(color);x.setTextSize(size);x.setLineSpacing(dp(2),1);
        if(bold)x.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return x;
    }
    private void add(LinearLayout parent,View v,int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(top);parent.addView(v,lp);
    }
    private Button btn(String label, boolean primary,Runnable action){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextSize(15);
        b.setMinHeight(dp(48));b.setTextColor(primary?WHITE:STEEL);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x30798b9c),primary?brushedSteel(12):round(0xffe4e8ed,12),null));
        b.setPadding(dp(10),dp(8),dp(10),dp(8));b.setOnClickListener(v->{if(!busy&&mayShow())action.run();});return b;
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
        LinearLayout head=new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16),dp(12),dp(16),dp(12));head.setBackground(brushedSteel(0));
        ImageView mark=new ImageView(this);
        mark.setImageResource(R.drawable.ic_scan);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams markSize=new LinearLayout.LayoutParams(dp(42),dp(42));
        markSize.rightMargin=dp(10);head.addView(mark,markSize);
        LinearLayout title=col();
        head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        add(title,text("CARTASCAN",12,ORANGE,true),0);
        add(title,text(current==null?tr("Il tuo scanner"):tr("Documento"),22,WHITE,true),2);
        if(mayShow()){
            Button update=btn(tr("Aggiorna"),false,()->CartaUpdate.show(this));
            update.setTextColor(STEEL);
            update.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33303c47),round(ORANGE,12),null));
            update.setPadding(dp(12),dp(6),dp(12),dp(6));
            LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(-2,-2);
            right.leftMargin=dp(10);head.addView(update,right);
        }
        add(root,head,0);
        scroll=new ScrollView(this);scroll.setFillViewport(true);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=col();body.setPadding(dp(16),dp(14),dp(16),dp(24));scroll.addView(body);
        if(!mayShow()){add(body,gate.lockScreen(),0);return;}
        if(pendingQrResult!=null)root.post(this::deliverLiveQr);
        if(current!=null){
            try{detail(read(current)); return;}catch(Exception e){current=null;info(tr("Documento non disponibile."));}
        }
        LinearLayout capture=surface();
        add(capture,text(tr("NUOVO DOCUMENTO"),12,SLATE,true),0);
        add(capture,text(tr("Scansiona un foglio"),25,INK,true),5);
        add(capture,text(tr("Inquadra la pagina e controlla il ritaglio prima di salvare."),15,MUTED,false),5);
        add(capture,illustratedAction(R.drawable.cartoon_scan,tr("Scansiona documento"),true,()->scan(null,LIMIT)),15);
        illustratedRow(capture,illustratedAction(R.drawable.cartoon_qr,tr("Scansiona QR"),false,this::scanLiveQr),
            illustratedAction(R.drawable.cartoon_import,tr("Importa file"),false,this::pickFileMenu));
        add(body,capture,0);
        add(body,officeHome(),12);
        illustratedRow(body,illustratedAction(R.drawable.cartoon_id,tr("Documenti d’identità"),false,this::idScanMenu),
            illustratedAction(R.drawable.cartoon_backup,tr("Protezione e backup"),false,this::archiveSettings));
        illustratedRow(body,illustratedAction(R.drawable.cartoon_scan,tr("OCR Batch"),false,()->{
            File[] dirs=library.listFiles(f->f.isDirectory()&&ID.matcher(f.getName()).matches());
            ArrayList<BatchOcrManager.DocInfo> allDocs=new ArrayList<>();
            if(dirs!=null)for(File dir:dirs){
                try{
                    Doc d=read(dir.getName());
                    allDocs.add(new BatchOcrManager.DocInfo(d.dir.getName(),d.name,d.sheets.size()));
                }catch(Exception ignored){}
            }
            BatchOcrManager.showBatchOcrDialog(this,allDocs,activeScript,()->render());
        }),illustratedAction(R.drawable.cartoon_qr,tr("QR Batch"),false,()->{
            // TODO: Implement QR batch scanning
            info(tr("Scansione QR batch non ancora implementata."));
        }));
        illustratedRow(body,illustratedAction(R.drawable.cartoon_import,tr("Template (Biglietto/Ricevuta/Contratto)"),false,()->{
            File[] dirs=library.listFiles(f->f.isDirectory()&&ID.matcher(f.getName()).matches());
            ArrayList<DocumentTemplate.DocInfo> allDocs=new ArrayList<>();
            if(dirs!=null)for(File dir:dirs){
                try{
                    Doc d=read(dir.getName());
                    allDocs.add(new DocumentTemplate.DocInfo(d.dir.getName(),d.name,d.sheets.size()));
                }catch(Exception ignored){}
            }
            DocumentTemplate.showTemplateDialog(this,allDocs,activeScript,()->render());
        }),illustratedAction(R.drawable.cartoon_scan,tr("Anteprima Template"),false,()->{
            info(tr("Seleziona un documento per vedere l'anteprima del template."));
        }));
        illustratedRow(body,illustratedAction(R.drawable.cartoon_backup,tr("Export ZIP Multi-formato"),false,()->{
            File[] dirs=library.listFiles(f->f.isDirectory()&&ID.matcher(f.getName()).matches());
            ArrayList<ZipExport.DocInfo> allDocs=new ArrayList<>();
            if(dirs!=null)for(File dir:dirs){
                try{
                    Doc d=read(dir.getName());
                    allDocs.add(new ZipExport.DocInfo(d.dir.getName(),d.name,d.sheets.size()));
                }catch(Exception ignored){}
            }
            ZipExport.showExportDialog(this,allDocs,activeScript,ZIP_EXPORT,()->render());
        }),illustratedAction(R.drawable.cartoon_qr,tr("Anteprima Export"),false,()->{
            info(tr("Seleziona documenti e formati per vedere l'anteprima dell'export."));
        }));
        add(body,btn(tr("Lingua")+" · "+(L10n.isEnglish(this)?"English":"Italiano"),false,this::chooseLanguage),8);
        add(body,text(tr("Le scansioni restano sul dispositivo."),13,MUTED,false),12);
        add(body,text(tr("Archivio"),22,INK,true),25);
        add(body,text(tr("Ritrova le scansioni per nome o cartella."),14,MUTED,false),4);
        File[] dirs=library.listFiles(f->f.isDirectory()&&ID.matcher(f.getName()).matches());
        ArrayList<Doc> docs=new ArrayList<>();
        if(dirs!=null)for(File dir:dirs)try{docs.add(read(dir.getName()));}catch(Exception ignored){}
        docs.sort(Comparator.comparing((Doc d)->d.folder,String.CASE_INSENSITIVE_ORDER).thenComparing(
            Comparator.comparingLong((Doc d)->new File(d.dir,"index.json").lastModified()).reversed()));
        EditText search=new EditText(this);search.setSingleLine(true);search.setTextSize(15);
        search.setHint(tr("Cerca per nome o cartella"));search.setText(archiveQuery);
        search.setPadding(dp(13),dp(11),dp(13),dp(11));
        search.setMinHeight(dp(48));search.setBackground(round(WHITE,12));search.setTextColor(INK);
        add(body,search,10);
        LinearLayout listing=col();add(body,listing,5);
        archiveRows(listing,docs,archiveQuery);
        search.addTextChangedListener(new android.text.TextWatcher(){
            @Override public void beforeTextChanged(CharSequence value,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence value,int start,int before,int count){
                archiveQuery=value.toString();archiveRows(listing,docs,archiveQuery);
            }
            @Override public void afterTextChanged(android.text.Editable value){}
        });
        body.setFocusableInTouchMode(true);body.requestFocus();
        add(body,text("CartaScan "+BuildConfig.VERSION_NAME,12,MUTED,false),22);
    }

    private void open(String id){current=id;page=0;render();}
    private void detail(Doc d) throws IOException {
        page=Math.min(Math.max(0,page),d.sheets.size()-1);
        Sheet sheet=d.sheets.get(page);
        add(body,btn(tr("‹ Archivio"),false,()->{current=null;render();}),0);
        LinearLayout metadata=surface();
        add(metadata,text(d.name,22,INK,true),0);
        if(!d.folder.isEmpty())add(metadata,text(d.folder,14,MUTED,false),4);
        add(metadata,text(tr("PAGINA ")+(page+1)+" / "+d.sheets.size(),13,SLATE,true),7);
        add(body,metadata,12);
        ImageView preview=new ImageView(this);preview.setBackground(round(WHITE,12));preview.setContentDescription(tr("Anteprima della pagina ")+(page+1));
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);preview.setImageBitmap(bitmap(d,sheet,800));
        LinearLayout.LayoutParams img=new LinearLayout.LayoutParams(-1,dp(300));img.topMargin=dp(10);body.addView(preview,img);
        Button prev=btn(tr("‹ Prec."),false,()->{--page;render();}),next=btn(tr("Succ. ›"),false,()->{++page;render();});
        prev.setEnabled(page>0);next.setEnabled(page+1<d.sheets.size());row(body,prev,next);
        add(body,text(tr("Strumenti pagina"),18,INK,true),18);
        row(body,btn(tr("Ruota 90°"),false,()->edit(d,()->sheet.turn=(sheet.turn+90)%360)),
            btn(tr("Sposta prima"),false,()->{if(page>0)edit(d,()->{Collections.swap(d.sheets,page,page-1);page--;});}));
        row(body,btn(tr("Rimuovi pagina"),false,()->{
            if(d.sheets.size()<=1){info(tr("Per rimuovere l'ultima pagina, elimina il documento."));return;}
            confirm(tr("Rimuovere questa pagina?"),()->{
                edit(d,()->d.sheets.remove(sheet));
                if(!d.sheets.contains(sheet) && !containsSheetOnDisk(d.dir.getName(),sheet.file))new File(d.dir,sheet.file).delete();
            });
        }),btn(tr("Rinomina"),false,()->rename(d)));
        row(body,btn(tr("Aggiungi foto"),false,()->{if(d.sheets.size()<LIMIT)pick();else info(tr("Limite: ")+LIMIT+tr(" pagine."));}),btn(tr("Leggi testo"),false,()->ocr(d)));
        row(body,btn(tr("Modifica pagina"),false,()->editor(d,sheet)),btn(tr("Leggi QR"),false,()->readQr(d,sheet)));
        row(body,btn(tr("Estrai pagine"),false,()->split(d)),btn(tr("Cartella"),false,()->folder(d)));
        // Merge/Split/Reorder PDF pages (for PDF-based documents)
        row(body,btn(tr("Unisci/Dividi/Riordina PDF"),false,()->pdfPageEditor(d)),btn(tr("Leggi ad alta voce (TTS)"),false,()->speakDocument(d)));
        add(body,btn(tr("Scansiona altre pagine"),false,()->{if(d.sheets.size()<LIMIT)scan(d.dir.getName(),LIMIT-d.sheets.size());else info(tr("Limite: ")+LIMIT+tr(" pagine."));}),8);
        add(body,text(tr("Esporta e condividi"),18,INK,true),18);
        add(body,btn(tr("Salva PDF"),true,()->pickPdfMode(d,false)),12);
        row(body,btn(tr("Condividi PDF"),false,()->pickPdfMode(d,true)),btn(tr("Condividi JPG"),false,()->jpg(d,sheet)));
        row(body,btn(tr("Unisci documenti"),false,()->mergePicker(d)),btn(tr("Esporta Office"),false,()->office(d)));
        row(body,btn(tr("Comprimi PDF"),false,()->compressPdf(d)),btn(tr("Esporta TXT"),false,()->pickTxt(d)));
        illustratedRow(body,illustratedAction(R.drawable.cartoon_scan,tr("Scrittura OCR"),false,this::ocrScriptPicker),
            illustratedAction(R.drawable.cartoon_tools,tr("Strumenti foto"),false,()->photoTools(d,sheet)));
        add(body,btn(tr("Elimina documento"),false,()->confirm(tr("Eliminare il documento e le pagine?"),()->run("Eliminazione…",()->{
            deleteTree(d.dir);return null;
        },x->{current=null;render();}))),12);
    }

    private boolean containsSheetOnDisk(String id,String file){
        try{return read(id).sheets.stream().anyMatch(x->x.file.equals(file));}catch(Exception e){return true;}
    }
    private void edit(Doc d,Runnable change){
        try{change.run();write(d);}catch(Exception e){info(tr("Impossibile salvare la modifica."));}
        render();
    }
    private void rename(Doc d){
        EditText input=new EditText(this);input.setSingleLine(true);input.setText(d.name);input.selectAll();
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Rinomina documento")).setView(input)
            .setNegativeButton(tr("Annulla"),null).setPositiveButton(tr("Salva"),(x,y)->{
                String v=input.getText().toString().trim();if(!v.isEmpty())edit(d,()->d.name=v);
            }));
    }
    private void confirm(String s,Runnable action){showDialog(new AlertDialog.Builder(this).setMessage(s).setNegativeButton(tr("Annulla"),null).setPositiveButton(tr("Elimina"),(d,w)->action.run()));}
    private void info(String s){if(mayShow()&&!isFinishing()&&!isDestroyed())showDialog(new AlertDialog.Builder(this).setMessage(tr(s)).setPositiveButton(tr("OK"),null));}

    private void idScanMenu(){
        String[] options={tr("Carta d’identità · fronte e retro"),tr("Passaporto · pagina dei dati")};
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Documenti d’identità"))
            .setItems(options,(dialog,selected)->{
                String label=selected==0?tr("Carta d’identità"):tr("Passaporto");
                int required=selected==0?2:1;
                showDialog(new AlertDialog.Builder(this).setTitle(label)
                    .setMessage(selected==0?tr("Scansiona prima il fronte e poi il retro. Foto e dati restano nell’archivio locale."):tr("Scansiona la sola pagina dei dati. Non viene eseguita alcuna verifica d’identità."))
                    .setNegativeButton(tr("Annulla"),null)
                    .setPositiveButton(tr("Scansiona"),(confirm,which)->scan(null,required,label,required)));
            }).setNegativeButton(tr("Annulla"),null));
    }

    private void scan(String append,int limit){scan(append,limit,null,0);}
    private void scan(String append,int limit,String type,int required){
        busy=true;scanAppend=append;scanType=type;scanRequired=required;
        GmsDocumentScannerOptions options=new GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true).setPageLimit(limit)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build();
        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener(this,sender->{
                try {startIntentSenderForResult(sender,SCAN,null,0,0,0);}
                catch(IntentSender.SendIntentException e){busy=false;info(tr("Impossibile aprire lo scanner. Usa Importa foto."));}
            }).addOnFailureListener(this,e->{busy=false;info(tr("Lo scanner non è disponibile. Controlla Google Play Services e la connessione al primo avvio, oppure usa Importa foto."));});
    }
    private void pick(){
        if(Build.VERSION.SDK_INT>=33){
            Intent photos=new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
            photos.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,Math.min(LIMIT,MediaStore.getPickImagesMaxLimit()));
            try{startActivityForResult(photos,IMPORT);return;}
            catch(ActivityNotFoundException ignored){/* Use the document picker instead. */}
        }
        pickImageFile();
    }
    private void pickImageFile(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
        try{startActivityForResult(i,IMPORT);}catch(ActivityNotFoundException e){info(tr("Il selettore di immagini non è disponibile."));}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(gate!=null&&gate.onActivityResult(request,result))return;
        if(request==BACKUP_IN||request==BACKUP_OUT){
            backupResult(request==BACKUP_IN,result==RESULT_OK&&data!=null?data.getData():null);return;
        }
        final String completedType=request==SCAN?scanType:null;
        final int completedRequired=request==SCAN?scanRequired:0;
        if(request==SCAN){busy=false;scanType=null;scanRequired=0;}
        if(request==EXPORT_SEARCHABLE){
            String draft=searchableDraft;searchableDraft=null;
            if(draft!=null&&result==RESULT_OK&&data!=null&&data.getData()!=null)exportPreparedPdf(data.getData(),draft);
            return;
        }
        if(request==EXPORT_TXT){saveText(result==RESULT_OK&&data!=null?data.getData():null);return;}
        if(request==IMPORT_PDF){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null){
                Uri incoming=data.getData();
                run(tr("Importazione PDF…"),()->importPdf(incoming),this::open);
            }
            return;
        }
        if(request==IMPORT_OFFICE){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null){
                Uri incoming=data.getData();
                run(tr("Importazione documento Office…"),()->importOffice(incoming),this::open);
            }
            return;
        }
        if(request==IMPORT_IMAGES_TO_PDF){
            if(result==RESULT_OK&&data!=null){
                List<Uri> selected=selectedImages(data);
                if(selected==null||selected.isEmpty()){
                    info(tr("Il selettore non ha fornito immagini leggibili."));
                    return;
                }
                run(tr("Creazione PDF da immagini…"),()->importImagesToPdf(selected),this::open);
            }
            return;
        }
        if(request==IMPORT_ARCHIVE){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null){
                Uri incoming=data.getData();
                run(tr("Analisi archivio…"),()->{
                    // Check if encrypted
                    boolean encrypted=ArchiveUnpacker.isEncrypted(this,incoming);
                    return encrypted;
                },encrypted->{
                    String pwd=null;
                    if(encrypted){
                        // Show password dialog
                        showPasswordDialog(incoming, p->{
                            if(p!=null){
                                run(tr("Estrazione archivio…"),()->ArchiveUnpacker.unpack(this,incoming,p,getArchiveDestDir()),this::handleArchiveResult);
                            }
                        });
                    }else{
                        run(tr("Estrazione archivio…"),()->ArchiveUnpacker.unpack(this,incoming,null,getArchiveDestDir()),this::handleArchiveResult);
                    }
                });
            }
            return;
        }
        if(request==MERGE_SPLIT_PDF){
            if(result==RESULT_OK&&data!=null){
                List<Uri> selected=new ArrayList<>();
                if(data.getClipData()!=null){
                    for(int i=0;i<data.getClipData().getItemCount();i++){
                        Uri uri=data.getClipData().getItemAt(i).getUri();
                        if(uri!=null)selected.add(uri);
                    }
                }else if(data.getData()!=null){
                    selected.add(data.getData());
                }
                if(!selected.isEmpty()){
                    run(tr("Elaborazione PDF…"),()->handlePdfPageEdit(selected),this::open);
                }
            }
            return;
        }
        if(request==COMPRESS_PDF){
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&compressSourcePdf!=null){
                Uri destination=data.getData();
                run(tr("Compressione PDF…"),()->{
                    File outputPdf=new File(getCacheDir(),"compressed_"+System.currentTimeMillis()+".pdf");
                    Uri sourceUri=FileProvider.getUriForFile(this,getPackageName()+".files",compressSourcePdf);
                    boolean ok=PdfCompressor.compress(this,sourceUri,outputPdf,compressQuality);
                    if(ok){
                        try(OutputStream o=getContentResolver().openOutputStream(destination,"wt")){
                            if(o==null)throw new IOException(tr("Destinazione non disponibile."));
                            Files.copy(outputPdf.toPath(),o);
                        }
                    }else{
                        throw new IOException(tr("Compressione fallita."));
                    }
                    return outputPdf;
                },f->{
                    compressSourcePdf=null;
                    if(f!=null&&f.exists()){Toast.makeText(this,tr("PDF compresso salvato"),Toast.LENGTH_LONG).show();}
                    else info(tr("Errore durante la compressione."));
                });
            }else{
                compressSourcePdf=null;
            }
            return;
        }
        if(request==ZIP_EXPORT){
            ZipExport.handleExportResult(this, request, result, data, ()->render());
            return;
        }
        if(request==EXPORT){
            String id=pending;pending=null;
            if(result==RESULT_OK&&data!=null&&data.getData()!=null&&id!=null)try{pdf(read(id),data.getData());}catch(Exception e){info(tr("Documento non disponibile."));}
            return;
        }
        if(result!=RESULT_OK||data==null||!(request==SCAN||request==IMPORT))return;
        ArrayList<Uri> uris=new ArrayList<>();
        if(request==SCAN){
            GmsDocumentScanningResult resultPages=GmsDocumentScanningResult.fromActivityResultIntent(data);
            if(resultPages!=null&&resultPages.getPages()!=null) for(GmsDocumentScanningResult.Page p:resultPages.getPages())uris.add(p.getImageUri());
        }else{
            List<Uri> selected=selectedImages(data);
            if(selected==null){info(tr("Il selettore non ha fornito una foto leggibile. Riprova con Foto o immagine."));return;}
            uris.addAll(selected);
        }
        if(uris.isEmpty()){info(tr("Nessuna pagina ricevuta."));return;}
        String append=request==IMPORT?current:scanAppend;
        if(request==SCAN)scanAppend=null;
        if(completedRequired>0&&uris.size()!=completedRequired){
            String expected=completedRequired==2?tr("fronte e retro (due pagine)"):tr("una sola pagina");
            if(mayShow())info(tr("Servono ")+expected+tr(". Nessuna scansione parziale è stata salvata."));
            else Toast.makeText(this,tr("Documento incompleto: nessuna pagina salvata."),Toast.LENGTH_LONG).show();
            return;
        }
        run(tr("Salvataggio delle pagine."),()->store(uris,append,completedType,request==SCAN),this::open);
    }

    private static List<Uri> selectedImages(Intent result){
        LinkedHashSet<Uri> clip=new LinkedHashSet<>();
        ClipData items=result.getClipData();
        if(items!=null)for(int i=0;i<items.getItemCount();i++){
            Uri uri=items.getItemAt(i).getUri();
            if(uri==null)continue; // Some pickers include non-image metadata items.
            if(!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))return null;
            clip.add(uri);
            if(clip.size()>LIMIT)break; // Retain one overflow item so the whole import is rejected.
        }
        Uri primary=result.getData();
        if(primary!=null&&!ContentResolver.SCHEME_CONTENT.equals(primary.getScheme()))return null;
        ArrayList<Uri> selected=new ArrayList<>();
        if(primary!=null&&!clip.contains(primary))selected.add(primary);
        selected.addAll(clip);
        return selected;
    }

    private Doc read(String id) throws Exception {
        if(id==null||!ID.matcher(id).matches())throw new IOException("Invalid document");
        File dir=new File(library,id);
        JSONObject j=new JSONObject(new String(new AtomicFile(new File(dir,"index.json")).readFully(),StandardCharsets.UTF_8));
        Doc d=new Doc(dir,j.getString("name"));d.folder=j.optString("folder","");JSONArray pages=j.getJSONArray("pages");
        if(pages.length()<1||pages.length()>LIMIT)throw new IOException("Invalid page count");
        for(int i=0;i<pages.length();i++){
            JSONObject row=pages.getJSONObject(i);
            String f=row.getString("file");int angle=row.getInt("turn");
            if(!f.matches("[0-9a-f-]{36}\\.jpg")||angle<0||angle>=360||angle%90!=0||!new File(dir,f).isFile())throw new IOException("Invalid page");
            d.sheets.add(new Sheet(f,angle));
        }return d;
    }
    private void write(Doc d) throws Exception {
        JSONObject j=new JSONObject();j.put("name",d.name);if(!d.folder.isEmpty())j.put("folder",d.folder);JSONArray a=new JSONArray();
        for(Sheet s:d.sheets)a.put(new JSONObject().put("file",s.file).put("turn",s.turn));j.put("pages",a);
        AtomicFile dst=new AtomicFile(new File(d.dir,"index.json"));FileOutputStream stream=dst.startWrite();
        try{stream.write(j.toString().getBytes(StandardCharsets.UTF_8));dst.finishWrite(stream);}
        catch(Exception e){dst.failWrite(stream);throw e;}
    }
    private String store(List<Uri> uris,String id,String namePrefix,boolean fromScanner) throws Exception {
        Doc d=id==null?new Doc(new File(library,UUID.randomUUID().toString()),(namePrefix==null?tr("Scansione"):namePrefix)+" "+new SimpleDateFormat("dd-MM-yyyy HH.mm",Locale.ITALY).format(new Date())):read(id);
        if(d.sheets.size()+uris.size()>LIMIT)throw new IOException(tr("Puoi salvare al massimo ")+LIMIT+tr(" pagine in un documento."));
        if(id==null&&!d.dir.mkdir())throw new IOException(tr("Spazio non disponibile."));
        ArrayList<File> created=new ArrayList<>();
        try{
            for(Uri uri:uris){
                Bitmap bitmap=decode(scanImageSource(uri,fromScanner),2560);
                String name=UUID.randomUUID()+".jpg";File f=new File(d.dir,name);created.add(f);
                try(FileOutputStream s=new FileOutputStream(f)){
                    if(!bitmap.compress(Bitmap.CompressFormat.JPEG,92,s))throw new IOException(tr("Impossibile salvare l’immagine."));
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
    private ImageDecoder.Source scanImageSource(Uri uri,boolean fromScanner) throws IOException {
        if(uri!=null&&ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())){
            return ImageDecoder.createSource(getContentResolver(),uri);
        }
        // ML Kit may hand back a JPEG in this app's private cache as a file URI.
        // Never allow file URIs from the document picker or paths outside the cache.
        if(fromScanner&&uri!=null&&ContentResolver.SCHEME_FILE.equals(uri.getScheme())
                &&(uri.getAuthority()==null||uri.getAuthority().isEmpty())
                &&uri.getPath()!=null&&uri.getPath().startsWith("/")){
            File cache=getCacheDir().getCanonicalFile();
            File image=new File(uri.getPath()).getCanonicalFile();
            if(image.toPath().startsWith(cache.toPath())&&image.isFile()){
                return ImageDecoder.createSource(image);
            }
        }
        throw new IOException(tr("File non valido."));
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
    private void deleteTree(File f) throws IOException {
        File[] children=f.listFiles();if(children!=null)for(File c:children)deleteTree(c);
        if(!f.delete())throw new IOException(tr("Impossibile completare l’eliminazione."));
    }
    private String safeName(String name){
        String n=name.replaceAll("[^\\p{L}\\p{N} ._-]","_").trim();return n.isEmpty()||n.startsWith(".")?tr("Scansione"):n;
    }
    private void choosePdf(Doc d){
        if(!mayShow())return;
        pending=d.dir.getName();
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_TITLE,safeName(d.name)+".pdf");
        try{startActivityForResult(i,EXPORT);}catch(ActivityNotFoundException e){pending=null;info(tr("Il selettore File non è disponibile."));}
    }
    private File output(Doc d,String name){
        File out=new File(d.dir,"export");out.mkdirs();return new File(out,name);
    }
    private void pdf(Doc d,Uri destination){
        run(tr("Preparazione PDF…"),()->{
            File f=output(d,safeName(d.name)+".pdf");
            imagePdf(d,f);
            if(destination!=null){
                try(OutputStream o=getContentResolver().openOutputStream(destination,"wt")){
                    if(o==null)throw new IOException(tr("Destinazione non disponibile."));Files.copy(f.toPath(),o);
                }
            }return f;
        },f->{if(destination==null)share(f,"application/pdf");else Toast.makeText(this,tr("PDF salvato"),Toast.LENGTH_LONG).show();});
    }
    private void imagePdf(Doc d,File f) throws Exception {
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
    }
    private void jpg(Doc d,Sheet sheet){
        run(tr("Preparazione immagine…"),()->{
            File target=output(d,safeName(d.name)+"-"+sheet.file.substring(0,8)+".jpg");
            Bitmap b=bitmap(d,sheet,2560);
            try(FileOutputStream out=new FileOutputStream(target)){
                if(!b.compress(Bitmap.CompressFormat.JPEG,94,out))throw new IOException(tr("JPG non disponibile."));
            }finally{b.recycle();}
            return target;
        },file->share(file,"image/jpeg"));
    }
    private void share(File f,String type){
        if(!mayShow())return;
        Uri u=FileProvider.getUriForFile(this,getPackageName()+".files",f);
        Intent i=new Intent(Intent.ACTION_SEND).setType(type);
        i.putExtra(Intent.EXTRA_STREAM,u);i.setClipData(ClipData.newRawUri(tr("Documento"),u));i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i,tr("Condividi documento")));
    }
    private void compressPdf(Doc d){
        run(tr("Preparazione PDF per compressione…"),()->{
            File sourcePdf=output(d,safeName(d.name)+"_source.pdf");
            imagePdf(d,sourcePdf);
            return sourcePdf;
        },sourcePdf->{
            if(sourcePdf==null||!sourcePdf.exists()){info(tr("Errore preparazione PDF."));return;}
            compressSourcePdf=sourcePdf;
            // Show quality picker
            String[] labels={PdfCompressor.Quality.HIGH.label,PdfCompressor.Quality.MEDIUM.label,PdfCompressor.Quality.LOW.label};
            showDialog(new AlertDialog.Builder(this).setTitle(tr("Comprimi PDF"))
                .setSingleChoiceItems(labels,1,(dialog,which)->{
                    dialog.dismiss();
                    compressQuality=PdfCompressor.Quality.values()[which];
                    // Show destination picker
                    Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
                    i.putExtra(Intent.EXTRA_TITLE,safeName(d.name)+"_compressed.pdf");
                    try{startActivityForResult(i,COMPRESS_PDF);}catch(ActivityNotFoundException e){info(tr("Selettore file non disponibile."));}
                })
                .setNegativeButton(tr("Annulla"),null));
        });
    }
    private void pickTxt(Doc d){
        run(tr("Estrazione testo…"),()->{
            StringBuilder t=new StringBuilder();
            for(Sheet s:d.sheets){
                Bitmap b=bitmap(d,s,2240);
                try(var recognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)){
                    com.google.mlkit.vision.text.Text result=Tasks.await(recognizer.process(com.google.mlkit.vision.common.InputImage.fromBitmap(b,0)));
                    if(result!=null)t.append(result.getText()).append("\n\n");
                }finally{b.recycle();}
            }
            File txtFile=output(d,safeName(d.name)+".txt");
            Files.write(txtFile.toPath(),t.toString().getBytes(StandardCharsets.UTF_8));
            return txtFile;
        },file->{if(file!=null&&file.exists())share(file,"text/plain");else info(tr("Errore estrazione testo."));});
    }
    private void ocrScriptPicker(){
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Scrittura da riconoscere"))
            .setSingleChoiceItems(scriptsForUi(),activeScript,(dialog,which)->{
                activeScript=which;
                getPreferences(MODE_PRIVATE).edit().putInt("ocr_script",which).apply();
                dialog.dismiss();
                Toast.makeText(this,"OCR: "+tr(OCR_SCRIPTS[which]),Toast.LENGTH_LONG).show();
            }).setNegativeButton(tr("Chiudi"),null));
    }

    private static TextRecognizer recognizerFor(int script){
        switch(script){
            case 1:return TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
            case 2:return TextRecognition.getClient(new JapaneseTextRecognizerOptions.Builder().build());
            case 3:return TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
            case 4:return TextRecognition.getClient(new DevanagariTextRecognizerOptions.Builder().build());
            default:return TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        }
    }

    private void ocr(Doc d){
        final int script=activeScript;
        run(tr("Lettura testo sul dispositivo…"),()->{
            StringBuilder t=new StringBuilder();int number=0;
            try(var recognizer=recognizerFor(script)){
                for(Sheet s:d.sheets){
                    Bitmap b=bitmap(d,s,2400);
                    try{
                        String content=Tasks.await(recognizer.process(InputImage.fromBitmap(b,0)),25,TimeUnit.SECONDS).getText();
                        t.append(tr("Pagina ")).append(++number).append("\n").append(content.trim().isEmpty()?tr("[Nessun testo rilevato]"):content).append("\n\n");
                    }finally{b.recycle();}
                }
            }
            return t.toString().trim();
        },value->{
            if(!mayShow())return;
            EditText field=new EditText(this);field.setText(value);field.setMinLines(4);field.setMaxLines(12);
            AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(tr("Testo rilevato · controlla il risultato")).setView(field)
                .setNegativeButton(tr("Chiudi"),null).setNeutralButton(tr("Salva TXT"),(a,b)->chooseText(d,field.getText())).setPositiveButton(tr("Copia"),(a,b)->{
                    copySensitive(tr("Testo scansione"),field.getText());
                });
            // Add TTS button if TTS is available
            if(ttsManager!=null){
                builder.setNeutralButton(tr("Leggi ad alta voce"),(a,b)->{
                    TextToSpeechHelper.showLanguagePicker(this, ttsManager, ()->ttsManager.speak(value));
                });
            }
            showDialog(builder);
        });
    }


    private void pickPdfMode(Doc d,boolean sharing){
        showDialog(new AlertDialog.Builder(this).setTitle(sharing?tr("Condividi PDF"):tr("Salva PDF"))
            .setItems(new String[]{tr("PDF ricercabile · OCR latino"),tr("PDF immagine · senza OCR"),tr("PDF immagine con password")},(dialog,which)->{
                if(which==0)searchable(d,sharing);
                else if(which==2)passwordPdf(d,sharing);
                else if(sharing)pdf(d,null);
                else choosePdf(d);
            }).setNegativeButton(tr("Annulla"),null));
    }

    private void searchable(Doc d,boolean sharing){
        run(tr("Riconoscimento OCR e creazione PDF…"),()->{
            File target=output(d,safeName(d.name)+tr(" - ricercabile.pdf"));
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
                                if(!b.compress(Bitmap.CompressFormat.JPEG,93,image))throw new IOException(tr("Impossibile salvare la pagina."));
                                pdf.page(image.toByteArray(),b.getWidth(),b.getHeight(),lines);
                            }
                        }finally{b.recycle();}
                    }
                    if(found==0)throw new IOException(tr("Nessun testo rilevato. Puoi usare l’opzione PDF immagine."));
                    pdf.finish();
                }
                Files.move(t.toPath(),target.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return target;
            }finally{t.delete();}
        },f->{if(sharing)share(f,"application/pdf");else choosePreparedPdf(d,f);});
    }

    private void choosePreparedPdf(Doc d,File file){choosePrepared(d,file,"application/pdf");}

    private void exportPreparedPdf(Uri destination,String relative){
        run(tr("Salvataggio file…"),()->{
            File f=new File(library,relative).getCanonicalFile();
            String prefix=library.getCanonicalPath()+File.separator;
            if(!f.getPath().startsWith(prefix)||!f.isFile())throw new IOException(tr("PDF non disponibile."));
            try(OutputStream output=getContentResolver().openOutputStream(destination,"wt")){
                if(output==null)throw new IOException(tr("Destinazione non disponibile."));
                Files.copy(f.toPath(),output);
            }
            return null;
        },x->Toast.makeText(this,tr("File salvato"),Toast.LENGTH_LONG).show());
    }

    private static final long PDF_IMPORT_LIMIT=80L*1024*1024;

    private void pickPdf() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(i,IMPORT_PDF);}catch(ActivityNotFoundException e){info(tr("Il selettore dei PDF non è disponibile."));}
    }

    private void pickOffice() {
        // MIME types per Office Open XML
        String[] mimeTypes = {
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document", // DOCX
            "application/msword", // DOC (legacy)
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", // XLSX
            "application/vnd.ms-excel", // XLS (legacy)
            "application/vnd.openxmlformats-officedocument.presentationml.presentation", // PPTX
            "application/vnd.ms-powerpoint" // PPT (legacy)
        };
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        try{startActivityForResult(i,IMPORT_OFFICE);}catch(ActivityNotFoundException e){info(tr("Il selettore dei documenti Office non è disponibile."));}
    }

    private void pickImagesToPdf() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try{startActivityForResult(i,IMPORT_IMAGES_TO_PDF);}catch(ActivityNotFoundException e){info(tr("Il selettore di immagini non è disponibile."));}
    }

    private String pdfName(Uri uri){
        try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()){
                String n=c.getString(0);
                if(n!=null){n=n.replaceFirst("(?i)\\.pdf$","").replaceAll("[\\p{Cntrl}]"," ").trim();
                    if(!n.isEmpty())return n.substring(0,Math.min(n.length(),80));}
            }
        }catch(RuntimeException ignored){}
        return tr("Documento importato");
    }

    private String importPdf(Uri uri) throws Exception {
        if(!"content".equals(uri.getScheme()))throw new IOException(tr("PDF non valido."));
        File source=File.createTempFile("pdf-import-",".pdf",getCacheDir());
        Doc draft=new Doc(new File(library,UUID.randomUUID().toString()),pdfName(uri));
        CompletableFuture<IPdfImport> remote=new CompletableFuture<>();
        ServiceConnection link=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName name,android.os.IBinder binder){remote.complete(IPdfImport.Stub.asInterface(binder));}
            @Override public void onServiceDisconnected(ComponentName name){remote.completeExceptionally(new IOException(tr("Lettore PDF non disponibile.")));}
            @Override public void onNullBinding(ComponentName name){onServiceDisconnected(name);}
            @Override public void onBindingDied(ComponentName name){onServiceDisconnected(name);}
        };
        android.content.Context ctx=getApplicationContext();
        boolean bound=false, committed=false;
        try{
            try(InputStream input=getContentResolver().openInputStream(uri);
                OutputStream out=new BufferedOutputStream(new FileOutputStream(source))){
                if(input==null)throw new IOException(tr("PDF non leggibile."));
                byte[] chunk=new byte[32768];long bytes=0;int n;
                while((n=input.read(chunk))!=-1){
                    bytes+=n;if(bytes>PDF_IMPORT_LIMIT)throw new IOException(tr("Il PDF supera 80 MB."));
                    out.write(chunk,0,n);
                }
            }
            bound=ctx.bindService(new Intent(ctx,PdfImportService.class),link,Context.BIND_AUTO_CREATE);
            if(!bound)throw new IOException(tr("Lettore PDF non disponibile."));
            IPdfImport parser=remote.get(15,TimeUnit.SECONDS);
            int count;
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY)){count=parser.pages(fd);}
            if(count==-2)throw new IOException(tr("Il PDF è protetto. Seleziona un PDF senza password."));
            if(count<1)throw new IOException(tr("PDF non leggibile o privo di pagine."));
            if(count>LIMIT)throw new IOException(tr("Il PDF supera il limite di ")+LIMIT+tr(" pagine."));
            if(!draft.dir.mkdir())throw new IOException(tr("Spazio non disponibile."));
            for(int j=0;j<count;j++){
                String name=UUID.randomUUID()+".jpg";File image=new File(draft.dir,name);
                try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY);
                    ParcelFileDescriptor out=ParcelFileDescriptor.open(image,ParcelFileDescriptor.MODE_WRITE_ONLY|ParcelFileDescriptor.MODE_CREATE|ParcelFileDescriptor.MODE_TRUNCATE)){
                    if(!parser.render(fd,j,out)||image.length()==0)throw new IOException(tr("Impossibile leggere la pagina ")+(j+1)+".");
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

    private String importOffice(Uri uri) throws Exception {
        if(!"content".equals(uri.getScheme()))throw new IOException(tr("Documento non valido."));
        String name=officeName(uri);
        Doc draft=new Doc(new File(library,UUID.randomUUID().toString()),name);

        // Estrae il testo via OfficeImportService
        CompletableFuture<IOfficeImport> remote=new CompletableFuture<>();
        ServiceConnection link=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName name,android.os.IBinder binder){remote.complete(IOfficeImport.Stub.asInterface(binder));}
            @Override public void onServiceDisconnected(ComponentName name){remote.completeExceptionally(new IOException(tr("Servizio import Office non disponibile.")));}
            @Override public void onNullBinding(ComponentName name){onServiceDisconnected(name);}
            @Override public void onBindingDied(ComponentName name){onServiceDisconnected(name);}
        };
        android.content.Context ctx=getApplicationContext();
        boolean bound=false, committed=false;
        try{
            // Copia il file in cache per il servizio
            File source=File.createTempFile("office-import-",".tmp",getCacheDir());
            try(InputStream input=getContentResolver().openInputStream(uri);
                OutputStream out=new BufferedOutputStream(new FileOutputStream(source))){
                if(input==null)throw new IOException(tr("Documento non leggibile."));
                byte[] chunk=new byte[32768];long bytes=0;int n;
                while((n=input.read(chunk))!=-1){
                    bytes+=n;if(bytes>PDF_IMPORT_LIMIT)throw new IOException(tr("Il documento supera 80 MB."));
                    out.write(chunk,0,n);
                }
            }

            bound=ctx.bindService(new Intent(ctx,OfficeImportService.class),link,Context.BIND_AUTO_CREATE);
            if(!bound)throw new IOException(tr("Servizio import Office non disponibile."));

            IOfficeImport parser=remote.get(20,TimeUnit.SECONDS);
            String extractedText;
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY)){
                if(!parser.isSupportedFormat(fd)){
                    throw new IOException(tr("Formato non supportato. Usa DOCX, XLSX o PPTX."));
                }
                extractedText=parser.extractText(fd);
            }

            if(extractedText==null||extractedText.trim().isEmpty()){
                throw new IOException(tr("Nessun testo estraibile dal documento."));
            }

            // Salva il testo estratto come file di testo nel documento
            if(!draft.dir.mkdir())throw new IOException(tr("Spazio non disponibile."));
            File textFile=new File(draft.dir,"content.txt");
            try(FileOutputStream fos=new FileOutputStream(textFile)){
                fos.write(extractedText.getBytes(StandardCharsets.UTF_8));
            }
            // Crea una pagina placeholder (immagine bianca) per rappresentare il documento nell'archivio
            android.graphics.Bitmap placeholder=android.graphics.Bitmap.createBitmap(800,1130,android.graphics.Bitmap.Config.ARGB_8888);
            placeholder.eraseColor(0xFFFFFFFF);
            String pageName=UUID.randomUUID()+".jpg";
            File pageFile=new File(draft.dir,pageName);
            try(FileOutputStream fos=new FileOutputStream(pageFile)){
                placeholder.compress(android.graphics.Bitmap.CompressFormat.JPEG,92,fos);
            }
            placeholder.recycle();
            draft.sheets.add(new Sheet(pageName,0));

            // Salva anche il testo per ricerca/OCR futuro
            File indexFile=new File(draft.dir,"index.json");
            org.json.JSONObject j=new org.json.JSONObject();
            j.put("name",draft.name);
            j.put("folder","");
            org.json.JSONArray pages=new org.json.JSONArray();
            pages.put(new org.json.JSONObject().put("file",pageName).put("turn",0).put("textExtracted",true));
            j.put("pages",pages);
            java.nio.file.Files.write(indexFile.toPath(),j.toString().getBytes(StandardCharsets.UTF_8));

            committed=true;
            source.delete();
            return draft.dir.getName();
        }finally{
            if(bound)ctx.unbindService(link);
            if(!committed&&draft.dir.exists())try{deleteTree(draft.dir);}catch(IOException ignored){}
        }
    }

    private String officeName(Uri uri){
        try(android.database.Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst()){
                String n=c.getString(0);
                if(n!=null){
                    n=n.replaceFirst("(?i)\\.(docx|doc|xlsx|xls|pptx|ppt)$","").replaceAll("[\\p{Cntrl}]"," ").trim();
                    if(!n.isEmpty())return n.substring(0,Math.min(n.length(),80));
                }
            }
        }catch(RuntimeException ignored){}
        return tr("Documento Office importato");
    }

    private String importImagesToPdf(List<Uri> uris) throws Exception {
        if(uris==null||uris.isEmpty())throw new IOException(tr("Nessuna immagine selezionata."));
        if(uris.size()>LIMIT)throw new IOException(tr("Puoi importare al massimo ")+LIMIT+tr(" immagini alla volta."));

        String name=tr("Da immagini ")+new java.text.SimpleDateFormat("dd-MM-yyyy HH.mm",java.util.Locale.ITALY).format(new java.util.Date());
        Doc draft=new Doc(new File(library,UUID.randomUUID().toString()),name);

        File outputPdf=new File(draft.dir,UUID.randomUUID()+".pdf");
        if(!draft.dir.mkdir())throw new IOException(tr("Spazio non disponibile."));

        boolean ok=new MultiImageToPdf.Builder(this)
            .addUris(uris)
            .fitToPage(true)
            .marginPercent(0.02f)
            .build(outputPdf);

        if(!ok||!outputPdf.exists()||outputPdf.length()==0){
            throw new IOException(tr("Impossibile creare il PDF."));
        }

        // Renderizza il PDF creato in pagine JPG per l'archivio (come per import PDF)
        CompletableFuture<IPdfImport> remote=new CompletableFuture<>();
        ServiceConnection link=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName name,android.os.IBinder binder){remote.complete(IPdfImport.Stub.asInterface(binder));}
            @Override public void onServiceDisconnected(ComponentName name){remote.completeExceptionally(new IOException(tr("Lettore PDF non disponibile.")));}
            @Override public void onNullBinding(ComponentName name){onServiceDisconnected(name);}
            @Override public void onBindingDied(ComponentName name){onServiceDisconnected(name);}
        };
        android.content.Context ctx=getApplicationContext();
        boolean bound=false, committed=false;
        try{
            bound=ctx.bindService(new Intent(ctx,PdfImportService.class),link,Context.BIND_AUTO_CREATE);
            if(!bound)throw new IOException(tr("Lettore PDF non disponibile."));
            IPdfImport parser=remote.get(15,TimeUnit.SECONDS);
            int count;
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(outputPdf,ParcelFileDescriptor.MODE_READ_ONLY)){
                count=parser.pages(fd);
            }
            if(count<1)throw new IOException(tr("PDF creato ma non leggibile."));
            if(count>LIMIT)throw new IOException(tr("Il PDF supera il limite di ")+LIMIT+tr(" pagine."));

            for(int j=0;j<count;j++){
                String pageName=UUID.randomUUID()+".jpg";
                File image=new File(draft.dir,pageName);
                try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(outputPdf,ParcelFileDescriptor.MODE_READ_ONLY);
                    ParcelFileDescriptor out=ParcelFileDescriptor.open(image,ParcelFileDescriptor.MODE_WRITE_ONLY|ParcelFileDescriptor.MODE_CREATE|ParcelFileDescriptor.MODE_TRUNCATE)){
                    if(!parser.render(fd,j,out)||image.length()==0)throw new IOException(tr("Impossibile leggere la pagina ")+(j+1)+".");
                }
                draft.sheets.add(new Sheet(pageName,0));
            }
            write(draft);committed=true;return draft.dir.getName();
        }finally{
            if(bound)ctx.unbindService(link);
            outputPdf.delete();
            if(!committed&&draft.dir.exists())try{deleteTree(draft.dir);}catch(IOException ignored){}
        }
    }

    private void mergePicker(Doc first){
        File[] dirs=library.listFiles(f->f.isDirectory()&&ID.matcher(f.getName()).matches()&&!f.equals(first.dir));
        ArrayList<Doc> options=new ArrayList<>();
        if(dirs!=null)for(File dir:dirs)try{options.add(read(dir.getName()));}catch(Exception ignored){}
        if(options.isEmpty()){info(tr("Servono almeno due documenti nell’archivio."));return;}
        options.sort(Comparator.comparing(d->d.name,String.CASE_INSENSITIVE_ORDER));
        String[] names=new String[options.size()];
        for(int j=0;j<names.length;j++)names[j]=options.get(j).name+" · "+options.get(j).sheets.size()+tr(" pag.");
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Unisci dopo questo documento"))
            .setItems(names,(picker,which)->{
                Doc second=options.get(which);
                if(first.sheets.size()+second.sheets.size()>LIMIT){info(tr("Il documento unito supererebbe ")+LIMIT+tr(" pagine."));return;}
                run(tr("Creazione di una nuova copia…"),()->merge(first,second),this::open);
            }).setNegativeButton(tr("Annulla"),null));
    }

    private String merge(Doc first,Doc second) throws Exception {
        Doc mixed=new Doc(new File(library,UUID.randomUUID().toString()),tr("Unione ")+new SimpleDateFormat("dd-MM-yyyy HH.mm",Locale.ITALY).format(new Date()));
        if(first.sheets.size()+second.sheets.size()>LIMIT)throw new IOException(tr("Troppe pagine per l’unione."));
        if(!mixed.dir.mkdir())throw new IOException(tr("Spazio non disponibile."));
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
            new File(getCacheDir(),TEXT_DRAFT).delete();info(tr("Impossibile preparare il file di testo."));
        }
    }

    private void saveText(Uri uri){
        File draft=new File(getCacheDir(),TEXT_DRAFT);
        if(uri==null){draft.delete();return;}
        run(tr("Salvataggio TXT…"),()->{
            try(OutputStream o=getContentResolver().openOutputStream(uri,"wt")){
                if(o==null)throw new IOException(tr("Destinazione non disponibile."));
                Files.copy(draft.toPath(),o);
            }finally{draft.delete();}
            return null;
        },x->Toast.makeText(this,tr("TXT salvato"),Toast.LENGTH_LONG).show());
    }

    private final ArrayList<android.app.Dialog> privateDialogs=new ArrayList<>();
    private String tr(String italian){return L10n.t(this,italian);}
    private String[] scriptsForUi(){
        String[] result=OCR_SCRIPTS.clone();
        for(int i=0;i<result.length;i++)result[i]=tr(result[i]);
        return result;
    }
    private void chooseLanguage(){
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Lingua dell’interfaccia"))
            .setSingleChoiceItems(new String[]{"Italiano","English"},L10n.isEnglish(this)?1:0,(dialog,choice)->{
                dialog.dismiss();
                L10n.setEnglish(this,choice==1);
                render();
            }).setNegativeButton(tr("Annulla"),null));
    }
    private boolean mayShow(){return gate==null||gate.mayShowArchive();}
    private AlertDialog showDialog(AlertDialog.Builder builder){
        AlertDialog d=builder.create();
        privateDialogs.add(d);
        d.setOnDismissListener(x->privateDialogs.remove(d));
        d.show();
        if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        return d;
    }
    private void hidePrivateDialogs(){
        for(android.app.Dialog d:new ArrayList<>(privateDialogs))d.dismiss();
        privateDialogs.clear();
        if(editorDialog!=null){editorDialog.dismiss();editorDialog=null;}
    }
    private static String normalized(String text){
        return java.text.Normalizer.normalize(text,java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).trim();
    }
    private View illustratedAction(int icon,String label,boolean primary,Runnable action){
        LinearLayout card=new LinearLayout(this);
        card.setOrientation(primary?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        card.setGravity(primary?Gravity.CENTER_VERTICAL:Gravity.CENTER);
        card.setPadding(dp(9),dp(8),dp(9),dp(8));card.setMinimumHeight(dp(primary?66:92));
        card.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x38798b9c),primary?brushedSteel(14):round(WHITE,14),null));
        ImageView image=new ImageView(this);image.setImageResource(icon);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size=dp(primary?51:45);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(size,size);
        if(primary)ip.rightMargin=dp(9);
        card.addView(image,ip);
        TextView t=text(label,primary?16:14,primary?WHITE:STEEL,true);
        t.setGravity(primary?Gravity.START:Gravity.CENTER);
        t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(primary?0:-1,-2,primary?1:0);
        if(!primary)tp.topMargin=dp(4);
        card.addView(t,tp);
        card.setContentDescription(label);card.setFocusable(true);
        card.setOnClickListener(v->{if(!busy&&mayShow())action.run();});
        card.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo node){
                super.onInitializeAccessibilityNodeInfo(host,node);node.setClassName(Button.class.getName());
            }
        });
        return card;
    }
    private void illustratedRow(LinearLayout parent,View left,View right){
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBaselineAligned(false);
        row.addView(left,new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout.LayoutParams pos=new LinearLayout.LayoutParams(0,-1,1);pos.leftMargin=dp(8);
        row.addView(right,pos);add(parent,row,8);
    }

    private LinearLayout surface(){
        LinearLayout box=col();box.setPadding(dp(16),dp(15),dp(16),dp(15));box.setBackground(round(WHITE,17));
        return box;
    }
    private void pickFileMenu(){
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Importa un file"))
            .setItems(new String[]{
                    tr("Foto o immagine"),
                    tr("Foto da File"),
                    tr("Documento PDF"),
                    tr("Documento Office (DOCX/XLSX/PPTX)"),
                    tr("Immagini multiple → PDF"),
                    tr("Archivio ZIP/7Z (con password)")
            },(dialog,choice)->{
                if(choice==0)pick();
                else if(choice==1)pickImageFile();
                else if(choice==2)pickPdf();
                else if(choice==3)pickOffice();
                else if(choice==4)pickImagesToPdf();
                else pickArchive();
            }).setNegativeButton(tr("Annulla"),null));
    }
    private View archiveCard(Doc doc){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.HORIZONTAL);card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(dp(62));card.setPadding(dp(12),dp(10),dp(12),dp(10));
        card.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x30798b9c),round(WHITE,13),null));
        ImageView glyph=new ImageView(this);glyph.setImageResource(R.drawable.cartoon_folder);
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams tile=new LinearLayout.LayoutParams(dp(43),dp(43));tile.rightMargin=dp(11);card.addView(glyph,tile);
        LinearLayout info=col();card.addView(info,new LinearLayout.LayoutParams(0,-2,1));
        add(info,text(doc.name,16,INK,true),0);
        String p=doc.sheets.size()+(doc.sheets.size()==1?tr(" pagina"):tr(" pagine"));
        add(info,text(p,13,MUTED,false),2);
        TextView edge=text("›",24,SLATE,true);edge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(edge,new LinearLayout.LayoutParams(-2,-2));
        card.setContentDescription(doc.name+", "+p);
        card.setFocusable(true);
        card.setOnClickListener(v->{if(!busy&&mayShow())open(doc.dir.getName());});
        return card;
    }
    private void archiveRows(LinearLayout list,List<Doc> docs,String query){
        list.removeAllViews();
        String terms=normalized(query);
        String heading=null;
        int n=0;
        for(Doc doc:docs){
            String key=normalized(doc.name+" "+doc.folder);
            boolean match=true;
            for(String term:terms.split("\\s+"))if(!key.contains(term)){match=false;break;}
            if(!match)continue;
            String group=doc.folder.isEmpty()?tr("Senza cartella"):doc.folder;
            if(!group.equals(heading)){
                add(list,text(group,14,MUTED,true),10);
                heading=group;
            }
            add(list,archiveCard(doc),8);
            n++;
        }
        if(n==0)add(list,text(docs.isEmpty()?tr("Nessuna scansione salvata."):tr("Nessun documento corrisponde alla ricerca."),15,MUTED,false),8);
    }
    private void folder(Doc d){
        EditText value=new EditText(this);value.setSingleLine(true);value.setHint(tr("Vuoto = senza cartella"));
        value.setText(d.folder);
        value.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Cartella")).setView(value).setNegativeButton(tr("Annulla"),null)
            .setPositiveButton(tr("Salva"),(x,y)->edit(d,()->d.folder=value.getText().toString().trim())));
    }
    private void editor(Doc d,Sheet selected){
        final int index=d.sheets.indexOf(selected);
        run(tr("Apertura editor…"),()->bitmap(d,selected,2240),original->{
            if(!mayShow()){original.recycle();return;}
            editorDialog=PageEditor.show(this,original,modified->{
                if(!mayShow()){modified.recycle();return;}
                run(tr("Creazione della copia modificata…"),()->{
                    try{return copyPages(d,allPages(d),index,modified,d.name+tr(" - modificato"));}
                    finally{modified.recycle();}
                },this::open);
            },()->{original.recycle();editorDialog=null;});
            if(editorDialog!=null&&editorDialog.getWindow()!=null)editorDialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        });
    }
    private static List<Integer> allPages(Doc d){
        ArrayList<Integer> indices=new ArrayList<>();
        for(int i=0;i<d.sheets.size();i++)indices.add(i);
        return indices;
    }
    private String copyPages(Doc d,List<Integer> indices,int replaced,Bitmap updated,String name) throws Exception {
        if(indices.isEmpty()||indices.size()>LIMIT)throw new IOException(tr("Numero di pagine non valido."));
        if(name.length()>80)name=name.substring(0,80);
        Doc copy=new Doc(new File(library,UUID.randomUUID().toString()),name);
        copy.folder=d.folder;
        if(!copy.dir.mkdir())throw new IOException(tr("Spazio non disponibile."));
        boolean committed=false;
        try{
            for(int j:indices){
                Sheet sheet=d.sheets.get(j);
                String file=UUID.randomUUID()+".jpg";
                File target=new File(copy.dir,file);
                if(j==replaced){
                    try(FileOutputStream s=new FileOutputStream(target)){
                        if(!updated.compress(Bitmap.CompressFormat.JPEG,95,s))throw new IOException(tr("Impossibile salvare la pagina modificata."));
                    }
                    copy.sheets.add(new Sheet(file,0));
                }else{
                    Files.copy(new File(d.dir,sheet.file).toPath(),target.toPath());
                    copy.sheets.add(new Sheet(file,sheet.turn));
                }
            }
            write(copy);committed=true;return copy.dir.getName();
        }finally{
            if(!committed)try{deleteTree(copy.dir);}catch(IOException ignored){}
        }
    }
    private void split(Doc doc){
        String[] labels=new String[doc.sheets.size()];boolean[] selected=new boolean[labels.length];
        for(int i=0;i<labels.length;i++)labels[i]=tr("Pagina ")+(i+1);
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Estrai pagine in una nuova copia"))
            .setMultiChoiceItems(labels,selected,(d,which,checked)->selected[which]=checked)
            .setNegativeButton(tr("Annulla"),null).setPositiveButton(tr("Estrai"),(d,w)->{
                ArrayList<Integer> indices=new ArrayList<>();
                for(int i=0;i<selected.length;i++)if(selected[i])indices.add(i);
                if(indices.isEmpty()){info(tr("Seleziona almeno una pagina."));return;}
                run(tr("Estrazione delle pagine…"),()->copyPages(doc,indices,-1,null,doc.name+tr(" - estratto")),this::open);
            }));
    }

    private void pickArchive(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip","application/x-7z-compressed"});
        try{startActivityForResult(i,IMPORT_ARCHIVE);}catch(ActivityNotFoundException e){info(tr("Il selettore di file non è disponibile."));}
    }

    private void pdfPageEditor(Doc doc){
        // Check if this document was imported from PDF (has textExtracted flag or we can detect)
        // For now, show a dialog to choose: import new PDF to merge/split, or work with existing
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Unisci / Dividi / Riordina PDF"))
            .setItems(new String[]{
                    tr("Importa PDF e unisci a questo documento"),
                    tr("Importa più PDF e unisci in nuovo documento"),
                    tr("Dividi un PDF in più documenti"),
                    tr("Riordina pagine di un PDF importato")
            },(dialog,which)->{
                if(which==0)mergePdfWithDoc(doc);
                else if(which==1)mergeMultiplePdfs();
                else if(which==2)splitPdfPicker();
                else reorderPdfPicker();
            }).setNegativeButton(tr("Annulla"),null));
    }

    private void mergePdfWithDoc(Doc existingDoc){
        pickPdfForMerge(existingDoc, false);
    }

    private void mergeMultiplePdfs(){
        pickPdfForMerge(null, true);
    }

    private void pickPdfForMerge(Doc existingDoc, boolean multiple){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
        try{startActivityForResult(i, MERGE_SPLIT_PDF);}catch(ActivityNotFoundException e){info(tr("Il selettore PDF non è disponibile."));}
    }

    private void splitPdfPicker(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(i, MERGE_SPLIT_PDF);}catch(ActivityNotFoundException e){info(tr("Il selettore PDF non è disponibile."));}
    }

    private void reorderPdfPicker(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("application/pdf").addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(i, MERGE_SPLIT_PDF);}catch(ActivityNotFoundException e){info(tr("Il selettore PDF non è disponibile."));}
    }

    private void speakDocument(Doc doc){
        if(ttsManager==null){info(tr("Motore TTS non inizializzato."));return;}
        // Extract text from all pages via OCR and speak
        run(tr("Estrazione testo per lettura…"),()->{
            StringBuilder allText=new StringBuilder();
            final int script=activeScript;
            try(var recognizer=recognizerFor(script)){
                for(int i=0;i<doc.sheets.size();i++){
                    Sheet s=doc.sheets.get(i);
                    Bitmap b=bitmap(doc,s,2400);
                    try{
                        String content=Tasks.await(recognizer.process(InputImage.fromBitmap(b,0)),25,TimeUnit.SECONDS).getText();
                        if(!content.trim().isEmpty()){
                            allText.append(tr("Pagina ")).append(i+1).append(". ").append(content).append(" ");
                        }
                    }finally{b.recycle();}
                }
            }
            return allText.toString().trim();
        },text->{
            if(text.isEmpty()){
                info(tr("Nessun testo rilevato nel documento."));
                return;
            }
            // Show language picker then speak
            TextToSpeechHelper.showLanguagePicker(this, ttsManager, ()->{
                ttsManager.speak(text);
            });
        });
    }

    private void showPasswordDialog(Uri archiveUri, java.util.function.Consumer<String> onPassword){
        EditText pass=new EditText(this);
        pass.setSingleLine(true);pass.setHint(tr("Password archivio"));
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(128)});
        LinearLayout form=col();form.setPadding(dp(20),dp(8),dp(20),dp(8));
        add(form,text(tr("L'archivio è protetto da password."),14,MUTED,false),0);
        add(form,pass,8);
        AlertDialog dialog=showDialog(new AlertDialog.Builder(this).setTitle(tr("Password archivio")).setView(form)
            .setNegativeButton(tr("Annulla"),null).setPositiveButton(tr("Estrai"),null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String pwd=pass.getText().toString();
            if(pwd.isEmpty()){pass.setError(tr("Inserisci la password"));return;}
            pass.getText().clear();dialog.dismiss();
            onPassword.accept(pwd);
        });
    }

    private File getArchiveDestDir(){
        File dir=new File(library,UUID.randomUUID().toString());
        dir.mkdirs();
        return dir;
    }

    private void handleArchiveResult(ArchiveUnpacker.Result result){
        if(!result.success){
            info(result.errorMessage);
            return;
        }
        // Create document entries for extracted files
        // Group by type: images become pages, PDFs become documents, etc.
        List<ArchiveUnpacker.ExtractedFile> images=new ArrayList<>();
        List<ArchiveUnpacker.ExtractedFile> pdfs=new ArrayList<>();
        List<ArchiveUnpacker.ExtractedFile> others=new ArrayList<>();
        for(ArchiveUnpacker.ExtractedFile f:result.files){
            String name=f.name.toLowerCase(java.util.Locale.ROOT);
            if(name.endsWith(".jpg")||name.endsWith(".jpeg")||name.endsWith(".png")||name.endsWith(".bmp")||name.endsWith(".webp")){
                images.add(f);
            }else if(name.endsWith(".pdf")){
                pdfs.add(f);
            }else{
                others.add(f);
            }
        }

        if(!images.isEmpty()){
            // Create a document from images
            createDocFromImages(images, result.destinationDir);
        }
        if(!pdfs.isEmpty()){
            // Import each PDF
            for(ArchiveUnpacker.ExtractedFile pdf:pdfs){
                importPdfFromFile(pdf.file);
            }
        }
        if(!others.isEmpty() && images.isEmpty() && pdfs.isEmpty()){
            info(tr("Archivio estratto: ")+others.size()+tr(" file non supportati. Solo immagini e PDF vengono importati."));
        }
        render();
    }

    private void createDocFromImages(List<ArchiveUnpacker.ExtractedFile> images, File sourceDir){
        run(tr("Creazione documento da immagini…"),()->{
            images.sort((a,b)->a.name.compareTo(b.name));
            Doc draft=new Doc(new File(library,UUID.randomUUID().toString()),tr("Da archivio ")+new SimpleDateFormat("dd-MM-yyyy HH.mm",Locale.ITALY).format(new Date()));
            if(!draft.dir.mkdir())throw new IOException(tr("Spazio non disponibile."));
            for(ArchiveUnpacker.ExtractedFile img:images){
                String name=UUID.randomUUID()+".jpg";
                File target=new File(draft.dir,name);
                Files.copy(img.file.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING);
                draft.sheets.add(new Sheet(name,0));
                if(draft.sheets.size()>=LIMIT)break;
            }
            write(draft);
            return draft.dir.getName();
        },id->{if(id!=null)open(id);});
    }

    private void importPdfFromFile(File pdfFile){
        run(tr("Importazione PDF…"),()->{
            Uri uri=FileProvider.getUriForFile(this,getPackageName()+".files",pdfFile);
            return importPdf(uri);
        },id->{if(id!=null)open(id);});
    }

    private String handlePdfPageEdit(List<Uri> pdfUris) throws Exception {
        // Determine operation based on what was selected
        // For now, merge all selected PDFs into a new document
        if(pdfUris.size()==1){
            // Single PDF - import it normally
            return importPdf(pdfUris.get(0));
        }else{
            // Multiple PDFs - merge them
            File outputPdf=new File(getCacheDir(),"merged_"+System.currentTimeMillis()+".pdf");
            List<int[]> pageOrder=new ArrayList<>();
            int sourceIdx=0;
            for(Uri uri:pdfUris){
                List<PdfPageEditor.PageInfo> pages=PdfPageEditor.getPageInfos(this,uri);
                for(int i=0;i<pages.size();i++){
                    pageOrder.add(new int[]{sourceIdx,i});
                }
                sourceIdx++;
            }
            PdfPageEditor.Result result=PdfPageEditor.mergePdfs(this,pdfUris,pageOrder,outputPdf);
            if(result.success){
                // Import the merged PDF
                return importPdf(FileProvider.getUriForFile(this,getPackageName()+".files",outputPdf));
            }else{
                throw new IOException(result.errorMessage);
            }
        }
    }

    private void scanLiveQr(){
        if(busy||!mayShow())return;
        busy=true;
        GmsBarcodeScannerOptions settings=new GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build();
        try{
            GmsBarcodeScanning.getClient(this,settings).startScan().addOnCompleteListener(result->{
                busy=false;
                if(isDestroyed()||isFinishing()||result.isCanceled())return;
                if(!result.isSuccessful()){
                    if(mayShow())info(tr("Fotocamera QR non disponibile. Al primo avvio, verifica Internet e Google Play Services. Puoi ancora importare una foto e toccare Leggi QR."));
                    else Toast.makeText(this,tr("Scanner QR non disponibile. Riprova dopo lo sblocco."),Toast.LENGTH_LONG).show();
                    return;
                }
                Barcode code=result.getResult();
                String raw=code==null?null:code.getRawValue();
                if(code==null||code.getFormat()!=Barcode.FORMAT_QR_CODE||raw==null||raw.trim().isEmpty()){
                    info(tr("Il codice non contiene testo leggibile."));
                    return;
                }
                // Private, ephemeral memory only. Do not copy, save or open the payload automatically.
                pendingQrResult=raw;
                if(mayShow())deliverLiveQr();
            });
        }catch(RuntimeException e){
            busy=false;info(tr("La fotocamera QR non è disponibile. Puoi usare Leggi QR da una foto importata."));
        }
    }

    private void deliverLiveQr(){
        if(pendingQrResult==null||isFinishing()||isDestroyed()||!mayShow())return;
        String value=pendingQrResult;
        pendingQrResult=null;
        showQrPayload(value);
    }

    private void photoTools(Doc d,Sheet sheet){
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Strumenti foto"))
            .setItems(new String[]{tr("Misura lunghezza o area"),tr("Conta oggetti con marcatori")},(dialog,which)->{
                run(tr("Preparazione anteprima."),()->bitmap(d,sheet,2000),original->{
                    if(!mayShow()){original.recycle();return;}
                    Runnable close=()->{original.recycle();editorDialog=null;};
                    try{
                        editorDialog=which==0?PhotoMeasure.show(this,original,close):PhotoCount.show(this,original,close);
                        if(editorDialog!=null&&editorDialog.getWindow()!=null)
                            editorDialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
                    }catch(RuntimeException e){if(!original.isRecycled())original.recycle();editorDialog=null;info(tr("Impossibile aprire l’anteprima."));}
                });
            }).setNegativeButton(tr("Annulla"),null));
    }

    private void readQr(Doc d,Sheet s){
        run(tr("Ricerca codici QR…"),()->{
            Bitmap b=bitmap(d,s,2300);
            try{return CartaQr.read(b);}finally{b.recycle();}
        },results->{
            if(!mayShow())return;
            if(results.isEmpty()){info(tr("Nessun QR con testo trovato in questa pagina."));return;}
            showQrPayload(String.join("\n\n",results));
        });
    }

    private void showQrPayload(String payload){
        if(!mayShow())return;
        ScrollView view=new ScrollView(this);
        TextView detail=text(payload,16,INK,false);
        detail.setPadding(dp(18),dp(10),dp(18),dp(10));
        detail.setTextIsSelectable(true);
        view.addView(detail);
        showDialog(new AlertDialog.Builder(this).setTitle(tr("QR rilevato · nessun link aperto")).setView(view)
            .setNegativeButton(tr("Chiudi"),null).setPositiveButton(tr("Copia"),(a,b)->copySensitive("QR",payload)));
    }
    private void copySensitive(String label,CharSequence value){
        if(!mayShow())return;
        ClipData clip=ClipData.newPlainText(label,value);
        android.os.PersistableBundle metadata=new android.os.PersistableBundle();
        metadata.putBoolean("android.content.extra.IS_SENSITIVE",true);
        clip.getDescription().setExtras(metadata);
        ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(clip);
    }
    private View officeHome(){
        LinearLayout box=surface();
        add(box,text(tr("Esporta in Office"),17,INK,true),0);
        add(box,text(tr("Scegli il formato, poi una scansione."),13,MUTED,false),3);
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);row.setBaselineAligned(false);
        addOfficeTile(row,R.drawable.cartoon_word,"Word",OfficeExport.Format.DOCX);
        addOfficeTile(row,R.drawable.cartoon_excel,"Excel",OfficeExport.Format.XLSX);
        addOfficeTile(row,R.drawable.cartoon_powerpoint,"PowerPoint",OfficeExport.Format.PPTX);
        add(box,row,8);return box;
    }
    private void addOfficeTile(LinearLayout row,int icon,String label,OfficeExport.Format format){
        LinearLayout tile=new LinearLayout(this);tile.setOrientation(LinearLayout.VERTICAL);tile.setGravity(Gravity.CENTER);
        tile.setMinimumHeight(dp(74));tile.setPadding(dp(3),dp(5),dp(3),dp(5));
        tile.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x30798b9c),round(0xfff0f3f6,11),null));
        ImageView picture=new ImageView(this);picture.setImageResource(icon);
        picture.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        tile.addView(picture,new LinearLayout.LayoutParams(dp(42),dp(42)));
        TextView caption=text(label,13,INK,true);caption.setGravity(Gravity.CENTER);
        caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        add(tile,caption,3);
        tile.setContentDescription(officeLabel(format));tile.setFocusable(true);
        tile.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo node){
                super.onInitializeAccessibilityNodeInfo(host,node);node.setClassName(Button.class.getName());
            }
        });
        tile.setOnClickListener(v->{if(!busy&&mayShow())selectOfficeDocument(format);});
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,-1,1);
        if(row.getChildCount()>0)size.leftMargin=dp(6);
        row.addView(tile,size);
    }
    private void selectOfficeDocument(OfficeExport.Format format){
        File[] dirs=library.listFiles(f->f.isDirectory()&&ID.matcher(f.getName()).matches());
        ArrayList<Doc> options=new ArrayList<>();
        if(dirs!=null)for(File folder:dirs)try{options.add(read(folder.getName()));}catch(Exception ignored){}
        options.sort(Comparator.comparingLong((Doc d)->new File(d.dir,"index.json").lastModified()).reversed());
        if(options.isEmpty()){
            showDialog(new AlertDialog.Builder(this).setTitle(officeLabel(format))
                .setMessage(tr("Prima serve una scansione. Acquisisci un documento o importalo, poi torna a questa icona."))
                .setNegativeButton(tr("Chiudi"),null).setNeutralButton(tr("Importa file"),(d,w)->pickFileMenu())
                .setPositiveButton(tr("Scansiona"),(d,w)->scan(null,LIMIT)));
            return;
        }
        String[] names=new String[options.size()];
        for(int i=0;i<names.length;i++){
            Doc d=options.get(i);
            names[i]=d.name+" · "+d.sheets.size()+(d.sheets.size()==1?tr(" pagina"):tr(" pagine"))+(d.folder.isEmpty()?"":" · "+d.folder);
        }
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Scegli una scansione · ")+officeLabel(format))
            .setItems(names,(d,which)->prepareOffice(options.get(which),format)).setNegativeButton(tr("Annulla"),null));
    }

    private String officeLabel(OfficeExport.Format format){
        switch(format){
            case DOCX:return "Word · DOCX";
            case XLSX:return "Excel · XLSX";
            default:return "PowerPoint · PPTX";
        }
    }
    private void office(Doc d){
        OfficeExport.Format[] choices=OfficeExport.Format.values();
        String[] labels=new String[choices.length];
        for(int i=0;i<labels.length;i++)labels[i]=officeLabel(choices[i]);
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Esporta testo OCR in Office"))
            .setItems(labels,(a,which)->prepareOffice(d,choices[which])).setNegativeButton(tr("Annulla"),null));
    }
    private void prepareOffice(Doc d,OfficeExport.Format format){
        final int script=activeScript;
        run(tr("Riconoscimento OCR e creazione file…"),()->{
            ArrayList<String> contents=new ArrayList<>();boolean any=false;
            try(var recognizer=recognizerFor(script)){
                for(Sheet sheet:d.sheets){
                    Bitmap b=bitmap(d,sheet,2240);
                    try {
                        String value=Tasks.await(recognizer.process(InputImage.fromBitmap(b,0)),25,TimeUnit.SECONDS).getText();
                        if(!value.trim().isEmpty())any=true;
                        contents.add(value);
                    }finally{b.recycle();}
                }
            }
            if(!any)throw new IOException(tr("Nessun testo rilevato da esportare."));
            File output=output(d,safeName(d.name)+"."+format.extension);
            File draft=File.createTempFile("office-",".tmp",output.getParentFile());
            try{
                try(OutputStream stream=new BufferedOutputStream(new FileOutputStream(draft))){OfficeExport.write(stream,format,contents);}
                Files.move(draft.toPath(),output.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return output;
            }finally{draft.delete();}
        },file->choosePrepared(d,file,format.mimeType));
    }
    private void choosePrepared(Doc d,File file,String type){
        if(!mayShow())return;
        searchableDraft=d.dir.getName()+"/export/"+file.getName();
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(type).addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_TITLE,file.getName());
        try{startActivityForResult(intent,EXPORT_SEARCHABLE);}catch(ActivityNotFoundException e){
            searchableDraft=null;info(tr("Il selettore File non è disponibile."));
        }
    }

    private char[] backupPassword;
    private void clearBackupPassword(){
        if(backupPassword!=null){Arrays.fill(backupPassword,'\0');backupPassword=null;}
    }
    private void archiveSettings(){
        showDialog(new AlertDialog.Builder(this).setTitle(tr("Protezione e backup"))
            .setItems(new String[]{tr("Blocco con PIN o biometria Android"),tr("Esporta backup cifrato"),tr("Ripristina da backup cifrato")},(dialog,which)->{
                if(which==0)gate.showSettings();else backupPrompt(which==2);
            }).setNegativeButton(tr("Chiudi"),null));
    }
    private void backupPrompt(boolean restore){
        EditText pass=new EditText(this);
        pass.setSingleLine(true);pass.setHint(tr("Minimo 12 caratteri"));
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(128)});
        LinearLayout form=col();form.setPadding(dp(20),dp(8),dp(20),dp(8));
        add(form,text(restore?tr("I documenti già nell’archivio non verranno sovrascritti."):tr("Scegli una frase da custodire: senza quella frase il backup non si apre."),14,MUTED,false),0);
        add(form,pass,8);
        AlertDialog dialog=showDialog(new AlertDialog.Builder(this).setTitle(restore?tr("Ripristino backup"):tr("Backup cifrato")).setView(form)
            .setNegativeButton(tr("Annulla"),null).setPositiveButton(tr("Continua"),null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(pass.length()<12){pass.setError(tr("Almeno 12 caratteri"));return;}
            clearBackupPassword();
            backupPassword=new char[pass.length()];pass.getText().getChars(0,pass.length(),backupPassword,0);
            pass.getText().clear();dialog.dismiss();
            Intent i=new Intent(restore?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT)
                .setType(restore?"*/*":"application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE);
            if(!restore)i.putExtra(Intent.EXTRA_TITLE,"CartaScan-backup.cscan");
            try{startActivityForResult(i,restore?BACKUP_IN:BACKUP_OUT);}
            catch(ActivityNotFoundException e){clearBackupPassword();info(tr("Il selettore File non è disponibile."));}
        });
    }
    private void backupResult(boolean restore,Uri uri){
        char[] pass=backupPassword;backupPassword=null;
        if(pass==null){if(uri!=null)info(tr("Riapri la funzione di backup e riprova."));return;}
        if(uri==null||busy){Arrays.fill(pass,'\0');return;}
        run(restore?tr("Verifica del backup…"):tr("Creazione backup cifrato…"),()->{
            try{
                if(restore){
                    try(InputStream in=getContentResolver().openInputStream(uri)){
                        if(in==null)throw new IOException(tr("Backup non leggibile."));
                        ArchiveBackup.RestoreResult r=ArchiveBackup.restoreArchive(library,in,pass);
                        return tr("Ripristinati: ")+r.restored+tr(". Già presenti: ")+r.skipped+".";
                    }
                }
                File draft=File.createTempFile("archive-backup-",".tmp",getCacheDir());
                try{
                    int n;
                    try(OutputStream staging=new BufferedOutputStream(new FileOutputStream(draft))){
                        n=ArchiveBackup.exportArchive(library,staging,pass);
                    }
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException(tr("Destinazione non disponibile."));
                        Files.copy(draft.toPath(),out);
                    }
                    return tr("Backup cifrato salvato. Documenti: ")+n+".";
                }finally{draft.delete();}
            }finally{Arrays.fill(pass,'\0');}
        },result->{render();Toast.makeText(this,result,Toast.LENGTH_LONG).show();});
    }

    private void passwordPdf(Doc d,boolean sharing){
        EditText pass=new EditText(this);
        pass.setSingleLine(true);pass.setHint(tr("Almeno 12 caratteri"));
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(127)});
        LinearLayout form=col();form.setPadding(dp(18),dp(10),dp(18),dp(10));
        add(form,text(tr("Crea una copia PDF immagine protetta da una password di apertura. Conserva la password: non è recuperabile."),14,MUTED,false),0);
        add(form,pass,8);
        AlertDialog dialog=showDialog(new AlertDialog.Builder(this).setTitle(tr("PDF con password")).setView(form)
            .setNegativeButton(tr("Annulla"),null).setPositiveButton(tr("Proteggi"),null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            char[] key=new char[pass.length()];pass.getText().getChars(0,pass.length(),key,0);
            if(!PasswordPdf.goodPassword(key)){Arrays.fill(key,'\0');pass.setError(tr("Minimo 12 caratteri e niente spazi alle estremità."));return;}
            pass.getText().clear();dialog.dismiss();
            if(busy){Arrays.fill(key,'\0');return;}
            run(tr("Protezione PDF…"),()->{
                File temporary=null;
                try{
                    File target=output(d,safeName(d.name)+tr(" - protetto.pdf"));
                    temporary=File.createTempFile("plain-",".tmp",target.getParentFile());
                    imagePdf(d,temporary);
                    com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());
                    return PasswordPdf.encryptGenerated(temporary,target,key);
                }finally{
                    Arrays.fill(key,'\0');
                    if(temporary!=null)temporary.delete();
                }
            },file->{if(sharing)share(file,"application/pdf");else choosePrepared(d,file,"application/pdf");});
        });
    }

    private <T> void run(String label,Callable<T> action,java.util.function.Consumer<T> done){
        if(busy)return;
        busy=true;progress=ProgressDialog.show(this,"CartaScan",label,true,false);
        queue.execute(()->{
            T value=null;String error=null;
            try{value=action.call();}catch(Exception e){
                error=e instanceof IOException&&e.getMessage()!=null&&!e.getMessage().contains("/")&&!e.getMessage().contains("\\")?e.getMessage():tr("Operazione non riuscita. Riprova con un altro file.");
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
