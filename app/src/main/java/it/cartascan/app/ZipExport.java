package it.cartascan.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.work.Data;

import com.google.android.gms.tasks.Tasks;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Multi-format ZIP export for multiple documents.
 * Exports selected documents in multiple formats (PDF, JPG, TXT, DOCX, XLSX, PPTX) into a single ZIP archive.
 * All operations are offline, no network access.
 */
final class ZipExport {

    private static final String TAG = "ZipExport";
    private static final int MAX_DOCS = 20;

    // Static fields to hold export state between startActivityForResult and onActivityResult
    private static List<DocInfo> pendingExportDocs;
    private static List<Format> pendingExportFormats;
    private static Runnable pendingExportCallback;

    /** Export format options. */
    enum Format {
        PDF("PDF", "pdf", "Documento PDF"),
        JPG("JPG", "jpg", "Immagini JPG"),
        TXT("TXT", "txt", "Testo OCR"),
        DOCX("DOCX", "docx", "Documento Word"),
        XLSX("XLSX", "xlsx", "Foglio Excel"),
        PPTX("PPTX", "pptx", "Presentazione PowerPoint");

        final String label;
        final String extension;
        final String description;
        Format(String label, String extension, String description) {
            this.label = label;
            this.extension = extension;
            this.description = description;
        }
    }

    private ZipExport() {}

    /**
     * Shows a dialog to select documents and formats for ZIP export.
     */
    static void showExportDialog(Activity activity, List<DocInfo> docs, int activeScript, int requestCode, Runnable onComplete) {
        if (docs == null || docs.isEmpty()) {
            android.widget.Toast.makeText(activity, "Nessun documento nell'archivio.", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }

        String[] docNames = new String[docs.size()];
        boolean[] docChecked = new boolean[docs.size()];
        for (int i = 0; i < docs.size(); i++) {
            docNames[i] = docs.get(i).name + " (" + docs.get(i).pageCount + " pagg.)";
            docChecked[i] = true; // All selected by default
        }

        String[] formatLabels = new String[Format.values().length];
        boolean[] formatChecked = new boolean[Format.values().length];
        for (int i = 0; i < Format.values().length; i++) {
            formatLabels[i] = Format.values()[i].label + " - " + Format.values()[i].description;
            formatChecked[i] = (i == 0 || i == 2); // PDF and TXT selected by default
        }

        // Step 1: Select documents
        AlertDialog.Builder docBuilder = new AlertDialog.Builder(activity)
                .setTitle("Export ZIP - Seleziona documenti")
                .setMultiChoiceItems(docNames, docChecked, (dialog, which, isChecked) -> docChecked[which] = isChecked)
                .setPositiveButton("Avanti: Formati", (dialog, which) -> {
                    List<DocInfo> selectedDocs = new ArrayList<>();
                    for (int i = 0; i < docChecked.length; i++) {
                        if (docChecked[i]) selectedDocs.add(docs.get(i));
                    }
                    if (selectedDocs.isEmpty()) {
                        android.widget.Toast.makeText(activity, "Seleziona almeno un documento.", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    // Step 2: Select formats
                    showFormatDialog(activity, selectedDocs, formatChecked, requestCode, onComplete);
                })
                .setNegativeButton("Annulla", null)
                .setNeutralButton("Seleziona tutto", (d, w) -> {
                    for (int i = 0; i < docChecked.length; i++) docChecked[i] = true;
                    ((AlertDialog) d).getListView().setItemChecked(w, true);
                });
        docBuilder.show();
    }

    private static void showFormatDialog(Activity activity, List<DocInfo> docs, boolean[] formatChecked, int requestCode, Runnable onComplete) {
        String[] formatLabels = new String[Format.values().length];
        for (int i = 0; i < Format.values().length; i++) {
            formatLabels[i] = Format.values()[i].label + " - " + Format.values()[i].description;
        }

        AlertDialog.Builder formatBuilder = new AlertDialog.Builder(activity)
                .setTitle("Export ZIP - Seleziona formati")
                .setMultiChoiceItems(formatLabels, formatChecked, (dialog, which, isChecked) -> formatChecked[which] = isChecked)
                .setPositiveButton("Crea ZIP", (dialog, which) -> {
                    List<Format> selectedFormats = new ArrayList<>();
                    for (int i = 0; i < formatChecked.length; i++) {
                        if (formatChecked[i]) selectedFormats.add(Format.values()[i]);
                    }
                    if (selectedFormats.isEmpty()) {
                        android.widget.Toast.makeText(activity, "Seleziona almeno un formato.", android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    // Step 3: Choose destination
                    showDestinationDialog(activity, docs, selectedFormats, requestCode, onComplete);
                })
                .setNegativeButton("Indietro", null)
                .setNeutralButton("Seleziona tutto", (d, w) -> {
                    for (int i = 0; i < formatChecked.length; i++) formatChecked[i] = true;
                    ((AlertDialog) d).getListView().setItemChecked(w, true);
                });
        formatBuilder.show();
    }

    private static void showDestinationDialog(Activity activity, List<DocInfo> docs, List<Format> formats, int requestCode, Runnable onComplete) {
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_TITLE, "cartascan_export_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ITALY).format(new Date()) + ".zip");
        try {
            // Store the callback data in static fields for retrieval in onActivityResult
            pendingExportDocs = docs;
            pendingExportFormats = formats;
            pendingExportCallback = onComplete;
            activity.startActivityForResult(i, requestCode);
        } catch (android.content.ActivityNotFoundException e) {
            android.widget.Toast.makeText(activity, "Selettore file non disponibile.", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Handles the result of the destination picker and creates the ZIP export.
     * Call this from MainActivity.onActivityResult with the matching requestCode.
     */
    static void handleExportResult(Activity activity, int requestCode, int resultCode, Intent data, Runnable onComplete) {
        if (requestCode != ZipExport.REQUEST_CODE || data == null || data.getData() == null) {
            pendingExportDocs = null;
            pendingExportFormats = null;
            pendingExportCallback = null;
            return;
        }

        if (pendingExportDocs == null || pendingExportFormats == null || pendingExportCallback == null) {
            return;
        }

        Uri destination = data.getData();
        createZipExport(activity, pendingExportDocs, pendingExportFormats, destination, () -> {
            pendingExportDocs = null;
            pendingExportFormats = null;
            Runnable cb = pendingExportCallback;
            pendingExportCallback = null;
            if (cb != null) cb.run();
            if (onComplete != null) onComplete.run();
        }, () -> {
            pendingExportDocs = null;
            pendingExportFormats = null;
            pendingExportCallback = null;
        });
    }

    /**
     * Creates the ZIP export in background.
     */
    static void createZipExport(Context context, List<DocInfo> docs, List<Format> formats, Uri destination, Runnable onSuccess, Runnable onFailure) {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        Handler uiHandler = new Handler(Looper.getMainLooper());

        executor.execute(() -> {
            try {
                File tempZip = File.createTempFile("cartascan_export_", ".zip", context.getCacheDir());
                try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(tempZip))) {
                    File library = new File(context.getFilesDir(), "documents");

                    for (DocInfo doc : docs) {
                        File docDir = new File(library, doc.id);
                        if (!docDir.exists()) continue;

                        for (Format format : formats) {
                            try {
                                exportFormat(context, doc, docDir, format, zos);
                            } catch (Exception e) {
                                Log.w(TAG, "Failed to export " + doc.name + " as " + format.label, e);
                            }
                        }
                    }
                }

                // Copy temp zip to destination
                try (InputStream in = new java.io.FileInputStream(tempZip);
                     OutputStream out = context.getContentResolver().openOutputStream(destination)) {
                    if (out == null) throw new IOException("Destinazione non disponibile");
                    byte[] buffer = new byte[8192];
                    int len;
                    while ((len = in.read(buffer)) > 0) {
                        out.write(buffer, 0, len);
                    }
                }

                tempZip.delete();
                uiHandler.post(() -> {
                    if (onSuccess != null) onSuccess.run();
                });
            } catch (Exception e) {
                Log.e(TAG, "ZIP export failed", e);
                uiHandler.post(() -> {
                    if (onFailure != null) onFailure.run();
                });
            } finally {
                executor.shutdown();
            }
        });
    }

    private static void exportFormat(Context context, DocInfo doc, File docDir, Format format, ZipOutputStream zos) throws IOException {
        switch (format) {
            case PDF:
                exportPdf(doc, docDir, zos);
                break;
            case JPG:
                exportJpg(doc, docDir, zos);
                break;
            case TXT:
                exportTxt(doc, docDir, zos);
                break;
            case DOCX:
                exportDocx(doc, docDir, zos);
                break;
            case XLSX:
                exportXlsx(doc, docDir, zos);
                break;
            case PPTX:
                exportPptx(doc, docDir, zos);
                break;
        }
    }

    private static void exportPdf(DocInfo doc, File docDir, ZipOutputStream zos) throws IOException {
        android.graphics.pdf.PdfDocument pdfDoc = new android.graphics.pdf.PdfDocument();
        try {
            File[] pageFiles = docDir.listFiles((d, n) -> n.endsWith(".jpg") || n.endsWith(".jpeg"));
            if (pageFiles == null || pageFiles.length == 0) return;

            java.util.Arrays.sort(pageFiles, (a, b) -> a.getName().compareTo(b.getName()));

            for (int i = 0; i < pageFiles.length; i++) {
                android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeFile(pageFiles[i].getAbsolutePath());
                if (bitmap == null) continue;

                int w = bitmap.getWidth() > bitmap.getHeight() ? 842 : 595;
                int h = w == 842 ? 595 : 842;
                android.graphics.pdf.PdfDocument.PageInfo pageInfo = new android.graphics.pdf.PdfDocument.PageInfo.Builder(w, h, i + 1).create();
                android.graphics.pdf.PdfDocument.Page page = pdfDoc.startPage(pageInfo);

                page.getCanvas().drawColor(0xFFFFFFFF);
                float scale = Math.min((w - 30f) / bitmap.getWidth(), (h - 30f) / bitmap.getHeight());
                float bw = bitmap.getWidth() * scale, bh = bitmap.getHeight() * scale;
                page.getCanvas().drawBitmap(bitmap, null, new android.graphics.RectF((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));

                pdfDoc.finishPage(page);
                bitmap.recycle();
            }

            String entryName = doc.name.replaceAll("[^a-zA-Z0-9._-]", "_") + ".pdf";
            zos.putNextEntry(new ZipEntry(entryName));
            pdfDoc.writeTo(zos);
            zos.closeEntry();
        } finally {
            pdfDoc.close();
        }
    }

    private static void exportJpg(DocInfo doc, File docDir, ZipOutputStream zos) throws IOException {
        File[] pageFiles = docDir.listFiles((d, n) -> n.endsWith(".jpg") || n.endsWith(".jpeg"));
        if (pageFiles == null || pageFiles.length == 0) return;

        java.util.Arrays.sort(pageFiles, (a, b) -> a.getName().compareTo(b.getName()));

        for (int i = 0; i < pageFiles.length; i++) {
            String entryName = doc.name.replaceAll("[^a-zA-Z0-9._-]", "_") + "_pagina" + (i + 1) + ".jpg";
            zos.putNextEntry(new ZipEntry(entryName));
            try (InputStream in = new java.io.FileInputStream(pageFiles[i])) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = in.read(buffer)) > 0) {
                    zos.write(buffer, 0, len);
                }
            }
            zos.closeEntry();
        }
    }

    private static void exportTxt(DocInfo doc, File docDir, ZipOutputStream zos) throws IOException {
        File textFile = new File(docDir, "content.txt");
        if (!textFile.exists()) return;

        String entryName = doc.name.replaceAll("[^a-zA-Z0-9._-]", "_") + ".txt";
        zos.putNextEntry(new ZipEntry(entryName));
        try (InputStream in = new java.io.FileInputStream(textFile)) {
            byte[] buffer = new byte[8192];
            int len;
            while ((len = in.read(buffer)) > 0) {
                zos.write(buffer, 0, len);
            }
        }
        zos.closeEntry();
    }

    private static void exportDocx(DocInfo doc, File docDir, ZipOutputStream zos) throws IOException {
        File textFile = new File(docDir, "content.txt");
        String text = "";
        if (textFile.exists()) {
            text = new String(java.nio.file.Files.readAllBytes(textFile.toPath()), StandardCharsets.UTF_8);
        }

        try (XWPFDocument xdoc = new XWPFDocument()) {
            XWPFParagraph p = xdoc.createParagraph();
            XWPFRun r = p.createRun();
            r.setText(doc.name);
            r.setBold(true);
            r.setFontSize(18);

            if (!text.isEmpty()) {
                xdoc.createParagraph();
                for (String line : text.split("\\r?\\n")) {
                    if (!line.trim().isEmpty()) {
                        p = xdoc.createParagraph();
                        r = p.createRun();
                        r.setText(line);
                        r.setFontSize(11);
                    }
                }
            }

            String entryName = doc.name.replaceAll("[^a-zA-Z0-9._-]", "_") + ".docx";
            zos.putNextEntry(new ZipEntry(entryName));
            xdoc.write(zos);
            zos.closeEntry();
        }
    }

    private static void exportXlsx(DocInfo doc, File docDir, ZipOutputStream zos) throws IOException {
        File textFile = new File(docDir, "content.txt");
        String text = "";
        if (textFile.exists()) {
            text = new String(java.nio.file.Files.readAllBytes(textFile.toPath()), StandardCharsets.UTF_8);
        }

        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook()) {
            org.apache.poi.xssf.usermodel.XSSFSheet sheet = wb.createSheet(doc.name.replaceAll("[^a-zA-Z0-9]", "_").substring(0, Math.min(31, doc.name.length())));

            org.apache.poi.xssf.usermodel.XSSFRow header = sheet.createRow(0);
            header.createCell(0).setCellValue("Riga");
            header.createCell(1).setCellValue("Testo OCR");

            String[] lines = text.split("\\r?\\n");
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].trim().isEmpty()) continue;
                org.apache.poi.xssf.usermodel.XSSFRow row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue(i + 1);
                row.createCell(1).setCellValue(lines[i]);
            }

            sheet.autoSizeColumn(0);
            sheet.autoSizeColumn(1);

            String entryName = doc.name.replaceAll("[^a-zA-Z0-9._-]", "_") + ".xlsx";
            zos.putNextEntry(new ZipEntry(entryName));
            wb.write(zos);
            zos.closeEntry();
        }
    }

    private static void exportPptx(DocInfo doc, File docDir, ZipOutputStream zos) throws IOException {
        File textFile = new File(docDir, "content.txt");
        String text = "";
        if (textFile.exists()) {
            text = new String(java.nio.file.Files.readAllBytes(textFile.toPath()), StandardCharsets.UTF_8);
        }

        try (org.apache.poi.xslf.usermodel.XMLSlideShow ppt = new org.apache.poi.xslf.usermodel.XMLSlideShow()) {
            org.apache.poi.xslf.usermodel.XSLFSlide slide = ppt.createSlide();

            org.apache.poi.xslf.usermodel.XSLFTextBox titleBox = slide.createTextBox();
            titleBox.addNewTextParagraph().addNewTextRun().setText(doc.name);
            titleBox.getTextParagraphs().get(0).getTextRuns().get(0).setFontSize(28.0);
            titleBox.getTextParagraphs().get(0).getTextRuns().get(0).setBold(true);

            org.apache.poi.xslf.usermodel.XSLFTextBox contentBox = slide.createTextBox();
            String[] lines = text.split("\\r?\\n");
            for (String line : lines) {
                if (line.trim().isEmpty()) continue;
                contentBox.addNewTextParagraph().addNewTextRun().setText(line);
                contentBox.getTextParagraphs().get(contentBox.getTextParagraphs().size() - 1).getTextRuns().get(0).setFontSize(14.0);
            }

            String entryName = doc.name.replaceAll("[^a-zA-Z0-9._-]", "_") + ".pptx";
            zos.putNextEntry(new ZipEntry(entryName));
            ppt.write(zos);
            zos.closeEntry();
        }
    }

    /** Request code for ZIP export destination picker. */
    static final int REQUEST_CODE = 100;

    /** Simple document info for export operations. */
    static final class DocInfo {
        final String id;
        final String name;
        final int pageCount;
        DocInfo(String id, String name, int pageCount) {
            this.id = id; this.name = name; this.pageCount = pageCount;
        }
    }
}