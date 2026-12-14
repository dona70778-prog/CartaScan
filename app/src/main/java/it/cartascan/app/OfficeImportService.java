package it.cartascan.app;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import java.io.*;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Cell;

import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFShape;

public final class OfficeImportService extends Service {

    @Override public IBinder onBind(Intent intent) {
        return new IOfficeImport.Stub() {
            @Override public String extractText(ParcelFileDescriptor source) {
                try (ParcelFileDescriptor owned = source;
                     InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(owned.dup())) {
                    return extractTextFromStream(input);
                } catch (IOException | RuntimeException e) {
                    return "";
                }
            }

            @Override public boolean isSupportedFormat(ParcelFileDescriptor source) {
                try (ParcelFileDescriptor owned = source;
                     InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(owned.dup())) {
                    return detectFormat(input) != null;
                } catch (IOException | RuntimeException e) {
                    return false;
                }
            }
        };
    }

    private String detectFormat(InputStream input) throws IOException {
        // Legge i primi byte per identificare il formato (ZIP-based: DOCX/XLSX/PPTX)
        input.mark(4);
        byte[] header = new byte[4];
        int read = input.read(header);
        input.reset();
        if (read < 4) return null;
        // PK\x03\x04 = ZIP (Office Open XML)
        if (header[0] == 0x50 && header[1] == 0x4B && header[2] == 0x03 && header[3] == 0x04) {
            return "ooxml";
        }
        return null;
    }

    private String extractTextFromStream(InputStream input) throws IOException {
        String format = detectFormat(input);
        if (format == null) return "";

        // Riavvolge lo stream per la lettura completa
        // Nota: POI ha bisogno di un File o seekable stream, copiamo in un temp file
        File temp = File.createTempFile("office-import-", ".tmp");
        temp.deleteOnExit();
        try (FileOutputStream out = new FileOutputStream(temp)) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = input.read(buffer)) != -1) out.write(buffer, 0, n);
        }

        try {
            return extractFromFile(temp);
        } finally {
            temp.delete();
        }
    }

    private String extractFromFile(File file) throws IOException {
        StringBuilder text = new StringBuilder();

        try (FileInputStream fis = new FileInputStream(file)) {
            // Prova DOCX
            try (XWPFDocument doc = new XWPFDocument(fis)) {
                for (XWPFParagraph p : doc.getParagraphs()) {
                    String pt = p.getText();
                    if (pt != null && !pt.isEmpty()) {
                        text.append(pt).append('\n');
                    }
                }
                // Tabelle
                for (XWPFTable table : doc.getTables()) {
                    for (XWPFTableRow row : table.getRows()) {
                        StringBuilder rowText = new StringBuilder();
                        for (XWPFTableCell cell : row.getTableCells()) {
                            String ct = cell.getText();
                            if (ct != null && !ct.isEmpty()) {
                                rowText.append(ct).append('\t');
                            }
                        }
                        if (rowText.length() > 0) text.append(rowText).append('\n');
                    }
                }
                String result = text.toString().trim();
                if (!result.isEmpty()) return result;
            } catch (Exception ignored) {
                // Non è DOCX, riprova come XLSX
            }

            // Prova XLSX
            try (XSSFWorkbook wb = new XSSFWorkbook(new FileInputStream(file))) {
                for (int i = 0; i < wb.getNumberOfSheets(); i++) {
                    XSSFSheet sheet = wb.getSheetAt(i);
                    if (sheet == null) continue;
                    text.append("=== ").append(sheet.getSheetName()).append(" ===\n");
                    for (Row row : sheet) {
                        StringBuilder rowText = new StringBuilder();
                        for (Cell cell : row) {
                            String ct = getCellText((XSSFCell) cell);
                            if (ct != null && !ct.isEmpty()) {
                                rowText.append(ct).append('\t');
                            }
                        }
                        if (rowText.length() > 0) text.append(rowText).append('\n');
                    }
                    text.append('\n');
                }
                String result = text.toString().trim();
                if (!result.isEmpty()) return result;
            } catch (Exception ignored) {
                // Non è XLSX, riprova come PPTX
            }

            // Prova PPTX
            try (XMLSlideShow ppt = new XMLSlideShow(new FileInputStream(file))) {
                int slideNum = 0;
                for (XSLFSlide slide : ppt.getSlides()) {
                    slideNum++;
                    text.append("--- Slide ").append(slideNum).append(" ---\n");
                    for (XSLFShape shape : slide.getShapes()) {
                        if (shape instanceof XSLFTextShape) {
                            XSLFTextShape textShape = (XSLFTextShape) shape;
                            for (XSLFTextParagraph para : textShape.getTextParagraphs()) {
                                String pt = para.getText();
                                if (pt != null && !pt.isEmpty()) {
                                    text.append(pt).append('\n');
                                }
                            }
                        }
                    }
                    text.append('\n');
                }
                String result = text.toString().trim();
                if (!result.isEmpty()) return result;
            } catch (Exception ignored) {
                // Nessun formato riconosciuto
            }
        }
        return "";
    }

    private String getCellText(XSSFCell cell) {
        if (cell == null) return "";
        switch (cell.getCellType()) {
            case STRING: return cell.getStringCellValue();
            case NUMERIC:
                if (org.apache.poi.ss.usermodel.DateUtil.isCellDateFormatted(cell)) {
                    return cell.getDateCellValue().toString();
                }
                // Evita notazione scientifica per numeri interi
                double val = cell.getNumericCellValue();
                if (val == (long) val) return String.format(java.util.Locale.ITALY, "%.0f", val);
                return String.format(java.util.Locale.ITALY, "%.2f", val);
            case BOOLEAN: return cell.getBooleanCellValue() ? "VERO" : "FALSO";
            case FORMULA: return cell.getCellFormula();
            default: return "";
        }
    }
}