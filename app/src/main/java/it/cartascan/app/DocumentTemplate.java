package it.cartascan.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputFilter;
import android.util.Log;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.work.Data;

import com.google.android.gms.tasks.Tasks;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Document templates for generating structured documents from OCR text.
 * Supports: Business Cards (Biglietti da visita), Receipts (Ricevute), Contracts (Contratti).
 * All operations are offline, no network access.
 */
final class DocumentTemplate {

    private static final String TAG = "DocumentTemplate";

    private DocumentTemplate() {}

    /** Template types available. */
    enum Type {
        BUSINESS_CARD("Biglietto da visita", "business_card", "Crea un biglietto da visita dai dati OCR"),
        RECEIPT("Ricevuta", "receipt", "Crea una ricevuta/fattura semplice dai dati OCR"),
        CONTRACT("Contratto", "contract", "Crea una bozza di contratto dai dati OCR");

        final String displayName;
        final String filePrefix;
        final String description;
        Type(String displayName, String filePrefix, String description) {
            this.displayName = displayName;
            this.filePrefix = filePrefix;
            this.description = description;
        }
    }

    /**
     * Shows a dialog to select a template type and generates the document.
     */
    static void showTemplateDialog(Activity activity, List<DocInfo> docs, int activeScript, Runnable onComplete) {
        if (docs == null || docs.isEmpty()) {
            android.widget.Toast.makeText(activity, "Nessun documento nell'archivio.", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }

        // Filter docs that have OCR text
        List<DocInfo> ocrDocs = new java.util.ArrayList<>();
        File library = new File(activity.getFilesDir(), "documents");
        for (DocInfo doc : docs) {
            File textFile = new File(library, doc.id + "/content.txt");
            if (textFile.exists()) {
                ocrDocs.add(doc);
            }
        }

        if (ocrDocs.isEmpty()) {
            new AlertDialog.Builder(activity)
                    .setTitle("Template Documenti")
                    .setMessage("Nessun documento con testo OCR disponibile. Esegui prima l'OCR sui documenti.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }

        String[] docNames = new String[ocrDocs.size()];
        for (int i = 0; i < ocrDocs.size(); i++) {
            docNames[i] = ocrDocs.get(i).name + " (" + ocrDocs.get(i).pageCount + " pagg.)";
        }

        AlertDialog.Builder docBuilder = new AlertDialog.Builder(activity)
                .setTitle("Template - Seleziona documento sorgente")
                .setItems(docNames, (docDialog, docWhich) -> {
                    DocInfo sourceDoc = ocrDocs.get(docWhich);
                    showTemplateTypeDialog(activity, sourceDoc, activeScript, onComplete);
                })
                .setNegativeButton("Annulla", null);
        docBuilder.show();
    }

    private static void showTemplateTypeDialog(Activity activity, DocInfo sourceDoc, int activeScript, Runnable onComplete) {
        String[] templateNames = {Type.BUSINESS_CARD.displayName, Type.RECEIPT.displayName, Type.CONTRACT.displayName};
        String[] templateDescs = {Type.BUSINESS_CARD.description, Type.RECEIPT.description, Type.CONTRACT.description};

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("Scegli template per: " + sourceDoc.name)
                .setSingleChoiceItems(templateNames, 0, (dialog, which) -> {
                    Type type = Type.values()[which];
                    dialog.dismiss();
                    generateDocument(activity, sourceDoc, type, activeScript, onComplete);
                })
                .setNegativeButton("Annulla", null);
        AlertDialog dialog = builder.create();
        dialog.show();

        // Add descriptions
        android.widget.ListView listView = dialog.getListView();
        if (listView != null) {
            listView.setOnItemClickListener((parent, view, position, id) -> {
                android.widget.TextView desc = new android.widget.TextView(activity);
                desc.setText(templateDescs[position]);
                desc.setTextSize(12);
                desc.setPadding(20, 5, 20, 5);
            });
        }
    }

    /**
     * Generates a document from OCR text using the selected template.
     */
    static void generateDocument(Activity activity, DocInfo sourceDoc, Type type, int activeScript, Runnable onComplete) {
        File library = new File(activity.getFilesDir(), "documents");
        File textFile = new File(library, sourceDoc.id + "/content.txt");

        if (!textFile.exists()) {
            android.widget.Toast.makeText(activity, "Testo OCR non trovato per questo documento.", android.widget.Toast.LENGTH_LONG).show();
            return;
        }

        String ocrText;
        try {
            ocrText = new String(java.nio.file.Files.readAllBytes(textFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Log.e(TAG, "Failed to read OCR text", e);
            android.widget.Toast.makeText(activity, "Errore lettura testo OCR.", android.widget.Toast.LENGTH_LONG).show();
            return;
        }

        // Parse OCR text into structured fields
        Map<String, String> fields = parseOcrText(ocrText);

        // Generate document based on template type
        File outputDir = new File(library, "templates");
        outputDir.mkdirs();
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ITALY).format(new Date());
        String fileName = type.filePrefix + "_" + sourceDoc.id.substring(0, 8) + "_" + timestamp + ".docx";
        File outputFile = new File(outputDir, fileName);

        try (XWPFDocument doc = new XWPFDocument()) {
            switch (type) {
                case BUSINESS_CARD:
                    generateBusinessCard(doc, fields);
                    break;
                case RECEIPT:
                    generateReceipt(doc, fields);
                    break;
                case CONTRACT:
                    generateContract(doc, fields);
                    break;
            }

            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                doc.write(fos);
            }

            // Also save as plain text for reference
            File txtFile = new File(outputDir, fileName.replace(".docx", ".txt"));
            try (FileOutputStream fos = new FileOutputStream(txtFile)) {
                fos.write(("Template: " + type.displayName + "\nFonte: " + sourceDoc.name + "\n\n" + ocrText).getBytes(StandardCharsets.UTF_8));
            }

            android.widget.Toast.makeText(activity, type.displayName + " creato: " + fileName, android.widget.Toast.LENGTH_LONG).show();
            if (onComplete != null) onComplete.run();

        } catch (Exception e) {
            Log.e(TAG, "Failed to generate " + type.displayName, e);
            android.widget.Toast.makeText(activity, "Errore generazione " + type.displayName + ": " + e.getMessage(), android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private static Map<String, String> parseOcrText(String text) {
        Map<String, String> fields = new HashMap<>();
        if (text == null || text.trim().isEmpty()) return fields;

        String[] lines = text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;

            // Try to detect key-value pairs
            if (line.contains(":") || line.contains("=")) {
                String[] parts = line.split("[:=]", 2);
                if (parts.length == 2) {
                    fields.put(parts[0].trim(), parts[1].trim());
                }
            } else if (i == 0) {
                fields.put("title", line);
            } else if (i == 1) {
                fields.put("subtitle", line);
            } else {
                fields.put("line" + i, line);
            }
        }

        // Default fields if not found
        if (!fields.containsKey("name")) fields.put("name", fields.getOrDefault("title", "Nome"));
        if (!fields.containsKey("company")) fields.put("company", fields.getOrDefault("subtitle", "Azienda"));
        if (!fields.containsKey("email")) fields.put("email", "email@example.com");
        if (!fields.containsKey("phone")) fields.put("phone", "+39 XXX XXXXXXX");
        if (!fields.containsKey("address")) fields.put("address", "Via Roma 1, 00100 Roma");
        if (!fields.containsKey("vat")) fields.put("vat", "IT12345678901");
        if (!fields.containsKey("date")) fields.put("date", new SimpleDateFormat("dd/MM/yyyy", Locale.ITALY).format(new Date()));
        if (!fields.containsKey("amount")) fields.put("amount", "0,00 €");
        if (!fields.containsKey("description")) fields.put("description", "Prestazione professionale");

        return fields;
    }

    private static void generateBusinessCard(XWPFDocument doc, Map<String, String> fields) {
        // Title
        addCenteredText(doc, fields.get("name"), 24, true);
        addCenteredText(doc, fields.get("company"), 16, false);
        doc.createParagraph(); // spacer

        // Contact info
        addField(doc, "Email:", fields.get("email"));
        addField(doc, "Telefono:", fields.get("phone"));
        addField(doc, "Indirizzo:", fields.get("address"));
        doc.createParagraph(); // spacer

        // QR code placeholder
        XWPFParagraph qrPara = doc.createParagraph();
        qrPara.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment.CENTER);
        XWPFRun qrRun = qrPara.createRun();
        qrRun.setText("[QR Code - Aggiungi manualmente]");
        qrRun.setFontSize(10);
        qrRun.setItalic(true);
    }

    private static void generateReceipt(XWPFDocument doc, Map<String, String> fields) {
        // Header
        addCenteredText(doc, "RICEVUTA", 22, true);
        addCenteredText(doc, fields.get("company"), 16, false);
        addCenteredText(doc, fields.get("address"), 10, false);
        addCenteredText(doc, "P.IVA: " + fields.get("vat"), 10, false);
        doc.createParagraph();

        // Receipt details
        addField(doc, "Numero:", fields.getOrDefault("number", "001/" + new SimpleDateFormat("yyyy", Locale.ITALY).format(new Date())));
        addField(doc, "Data:", fields.get("date"));
        doc.createParagraph();

        // Items table
        XWPFTable table = doc.createTable(2, 4);
        table.setWidth("100%");
        setTableHeader(table, new String[]{"Descrizione", "Quantità", "Prezzo Unit.", "Totale"});

        // Data row
        XWPFTableRow row = table.getRow(1);
        row.getCell(0).setText(fields.get("description"));
        row.getCell(1).setText("1");
        row.getCell(2).setText(fields.get("amount"));
        row.getCell(3).setText(fields.get("amount"));

        doc.createParagraph();

        // Total
        XWPFParagraph totalPara = doc.createParagraph();
        totalPara.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment.RIGHT);
        XWPFRun totalRun = totalPara.createRun();
        totalRun.setText("TOTALE: " + fields.get("amount"));
        totalRun.setBold(true);
        totalRun.setFontSize(14);

        doc.createParagraph();
        addCenteredText(doc, "Grazie per la preferenza!", 10, true);
    }

    private static void generateContract(XWPFDocument doc, Map<String, String> fields) {
        // Title
        addCenteredText(doc, "CONTRATTO DI PRESTAZIONE D'OPERA", 18, true);
        doc.createParagraph();

        // Parties
        addField(doc, "TRA", fields.get("company") + " (di seguito \"Committente\"), con sede in " + fields.get("address") + ", P.IVA " + fields.get("vat"));
        doc.createParagraph();
        addField(doc, "E", fields.get("name") + " (di seguito \"Prestatore\"), residente in " + fields.get("address"));
        doc.createParagraph();

        // Preamble
        XWPFParagraph p = doc.createParagraph();
        XWPFRun r = p.createRun();
        r.setText("PREMESSO CHE:\n" +
                "1) Il Committente intende conferire al Prestatore l'incarico di svolgere l'attività di seguito descritta;\n" +
                "2) Il Prestatore dichiara di possedere i requisiti professionali e l'esperienza necessaria per l'espletamento dell'incarico;\n" +
                "3) Le parti convengono quanto segue:");
        r.setFontSize(11);

        doc.createParagraph();

        // Article 1
        addHeading(doc, "ART. 1 - OGGETTO DELL'INCARICO");
        p = doc.createParagraph();
        r = p.createRun();
        r.setText("Il Committente conferisce al Prestatore l'incarico di: " + fields.get("description") + ".");
        r.setFontSize(11);

        // Article 2
        addHeading(doc, "ART. 2 - COMPENSO");
        p = doc.createParagraph();
        r = p.createRun();
        r.setText("Per l'attività svolta, il Committente corrisponderà al Prestatore il compenso complessivo di " + fields.get("amount") + ", da pagarsi entro 30 giorni dal ricevimento della fattura.");
        r.setFontSize(11);

        // Article 3
        addHeading(doc, "ART. 3 - DURATA E RECESSO");
        p = doc.createParagraph();
        r = p.createRun();
        r.setText("Il presente contratto ha decorrenza dalla data di sottoscrizione e durata fino al completamento dell'incarico. Ciascuna parte potrà recedere con preavviso di 15 giorni.");
        r.setFontSize(11);

        // Signatures
        doc.createParagraph();
        addField(doc, "Luogo e data:", fields.get("date"));
        doc.createParagraph();
        XWPFParagraph sigPara = doc.createParagraph();
        sigPara.setSpacingBetween(200);
        XWPFRun sigRun = sigPara.createRun();
        sigRun.setText("Il Committente\n\n\n_________________________\n(Firma)\n\n\nIl Prestatore\n\n\n_________________________\n(Firma)");
        sigRun.setFontSize(11);
    }

    private static void addCenteredText(XWPFDocument doc, String text, int fontSize, boolean bold) {
        XWPFParagraph p = doc.createParagraph();
        p.setAlignment(org.apache.poi.xwpf.usermodel.ParagraphAlignment.CENTER);
        XWPFRun r = p.createRun();
        r.setText(text);
        r.setFontSize(fontSize);
        r.setBold(bold);
    }

    private static void addField(XWPFDocument doc, String label, String value) {
        XWPFParagraph p = doc.createParagraph();
        XWPFRun r1 = p.createRun();
        r1.setText(label + " ");
        r1.setBold(true);
        r1.setFontSize(11);
        XWPFRun r2 = p.createRun();
        r2.setText(value);
        r2.setFontSize(11);
    }

    private static void addHeading(XWPFDocument doc, String text) {
        XWPFParagraph p = doc.createParagraph();
        XWPFRun r = p.createRun();
        r.setText(text);
        r.setBold(true);
        r.setFontSize(12);
    }

    private static void setTableHeader(XWPFTable table, String[] headers) {
        XWPFTableRow headerRow = table.getRow(0);
        for (int i = 0; i < headers.length; i++) {
            headerRow.getCell(i).setText(headers[i]);
            for (XWPFParagraph p : headerRow.getCell(i).getParagraphs()) {
                for (XWPFRun r : p.getRuns()) {
                    r.setBold(true);
                    r.setFontSize(10);
                }
            }
        }
    }

    /** Simple document info for template operations. */
    static final class DocInfo {
        final String id;
        final String name;
        final int pageCount;
        DocInfo(String id, String name, int pageCount) {
            this.id = id; this.name = name; this.pageCount = pageCount;
        }
    }
}