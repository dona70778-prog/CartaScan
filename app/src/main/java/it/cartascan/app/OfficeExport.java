package it.cartascan.app;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Independent, offline Office export for OCR text. No external dependencies. */
final class OfficeExport {
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PKG_REL = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String TYPES = "http://schemas.openxmlformats.org/package/2006/content-types";
    private static final String DOC = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String XLS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String PRES = "http://schemas.openxmlformats.org/presentationml/2006/main";
    private static final String DRAW = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    private static final int MAX_PAGES = 20;
    private static final int MAX_PAGE_TEXT = 100_000;
    private static final int MAX_TOTAL_TEXT = 350_000;
    private static final int MAX_SLIDES = 500;
    private static final int MAX_TOTAL_LINES = 8000;

    enum Format {
        DOCX("docx", "wordprocessingml.document"),
        XLSX("xlsx", "spreadsheetml.sheet"),
        PPTX("pptx", "presentationml.presentation");

        final String extension;
        final String mimeType;
        Format(String extension, String subtype) {
            this.extension = extension;
            this.mimeType = "application/vnd.openxmlformats-officedocument." + subtype;
        }
    }

    private OfficeExport() {}

    /**
     * Takes one recognized text string for each scanned page, in order.
     * Blank text produces empty content for that page. Writes ZIP/OOXML and leaves output open.
     */
    static void write(OutputStream output, Format format, List<String> pages) throws IOException {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(pages, "pages");
        if (pages.isEmpty() || pages.size() > MAX_PAGES)
            throw new IOException("Impossibile esportare: numero di pagine non valido.");
        ArrayList<String> contents = new ArrayList<>();
        int total = 0, lines = 0;
        for (String page : pages) {
            String text = page == null ? "" : page.replace("\r\n", "\n").replace('\r', '\n');
            total += text.length();
            lines++;
            for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') lines++;
            if (text.length() > MAX_PAGE_TEXT || total > MAX_TOTAL_TEXT || lines > MAX_TOTAL_LINES)
                throw new IOException("Troppo testo per un unico file Office. Esporta meno pagine.");
            contents.add(text);
        }
        List<Slide> slides = format == Format.PPTX ? slides(contents) : null;
        FilterOutputStream stream = new FilterOutputStream(output) {
            @Override public void close() throws IOException { flush(); }
            @Override public void write(byte[] bytes, int off, int len) throws IOException {
                out.write(bytes, off, len);
            }
        };
        try (ZipOutputStream zip = new ZipOutputStream(stream)) {
            switch (format) {
                case DOCX: word(zip, contents); break;
                case XLSX: excel(zip, contents); break;
                case PPTX: presentation(zip, slides); break;
            }
        }
    }

    private static void entry(ZipOutputStream zip, String path, String xml) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(HEADER.getBytes(StandardCharsets.UTF_8));
        zip.write(xml.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String defaults() {
        return "<Types xmlns=\"" + TYPES + "\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>";
    }

    private static String override(String path, String kind) {
        return "<Override PartName=\"/" + path + "\" ContentType=\"application/vnd.openxmlformats-officedocument." + kind + "+xml\"/>";
    }

    private static String relation(String id, String type, String target) {
        return "<Relationship Id=\"" + id + "\" Type=\"" + REL + "/" + type + "\" Target=\"" + target + "\"/>";
    }

    private static String rels(String content) { return "<Relationships xmlns=\"" + PKG_REL + "\">" + content + "</Relationships>"; }

    private static void rootRels(ZipOutputStream zip, String officeDoc) throws IOException {
        entry(zip, "_rels/.rels", rels(relation("rId1", "officeDocument", officeDoc)));
    }

    /** Escape source input; remove represented XML-forbidden characters and lone surrogates. */
    private static String xml(String input) {
        StringBuilder out = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length();) {
            int cp = input.codePointAt(i); i += Character.charCount(cp);
            switch (cp) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                case '\'': out.append("&apos;"); break;
                default:
                    if (cp == 9 || cp == 10 || cp == 13 || (cp >= 32 && cp <= 0xD7FF)
                        || (cp >= 0xE000 && cp <= 0xFFFD) || cp >= 0x10000) out.appendCodePoint(cp);
                    else out.append('\uFFFD');
            }
        }
        return out.toString();
    }

    private static void word(ZipOutputStream zip, List<String> pages) throws IOException {
        entry(zip, "[Content_Types].xml", defaults() + override("word/document.xml", "wordprocessingml.document.main") + "</Types>");
        rootRels(zip, "word/document.xml");
        StringBuilder body = new StringBuilder("<w:document xmlns:w=\"" + DOC + "\"><w:body>");
        for (int page = 0; page < pages.size(); page++) {
            if (page > 0) body.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>");
            for (String line : pages.get(page).split("\n", -1)) {
                body.append("<w:p><w:pPr><w:spacing w:after=\"100\"/></w:pPr><w:r>");
                String[] blocks = line.split("\t", -1);
                for (int i = 0; i < blocks.length; i++) {
                    if (i > 0) body.append("<w:tab/>");
                    body.append("<w:t xml:space=\"preserve\">").append(xml(blocks[i])).append("</w:t>");
                }
                body.append("</w:r></w:p>");
            }
        }
        body.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
            .append("<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" w:header=\"567\" w:footer=\"567\" w:gutter=\"0\"/>")
            .append("</w:sectPr></w:body></w:document>");
        entry(zip, "word/document.xml", body.toString());
    }

    private static void xCell(StringBuilder out, String col, int row, String value, int style) {
        out.append("<c r=\"").append(col).append(row).append("\" t=\"inlineStr\" s=\"").append(style)
            .append("\"><is><t xml:space=\"preserve\">").append(xml(value)).append("</t></is></c>");
    }

    private static void xNumber(StringBuilder out, String col, int row, int n) {
        out.append("<c r=\"").append(col).append(row).append("\"><v>").append(n).append("</v></c>");
    }

    private static void excel(ZipOutputStream zip, List<String> pages) throws IOException {
        entry(zip, "[Content_Types].xml", defaults() + override("xl/workbook.xml", "spreadsheetml.sheet.main")
            + override("xl/worksheets/sheet1.xml", "spreadsheetml.worksheet") + override("xl/styles.xml", "spreadsheetml.styles") + "</Types>");
        rootRels(zip, "xl/workbook.xml");
        entry(zip, "xl/workbook.xml", "<workbook xmlns=\"" + XLS + "\" xmlns:r=\"" + REL
            + "\"><bookViews><workbookView/></bookViews><sheets><sheet name=\"Testo OCR\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        entry(zip, "xl/_rels/workbook.xml.rels", rels(relation("rId1", "worksheet", "worksheets/sheet1.xml") + relation("rId2", "styles", "styles.xml")));
        entry(zip, "xl/styles.xml", "<styleSheet xmlns=\"" + XLS + "\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill>"
            + "<fill><patternFill patternType=\"gray125\"/></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
            + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
            + "<cellXfs count=\"3\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
            + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>"
            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyAlignment=\"1\"><alignment vertical=\"top\" wrapText=\"1\"/></xf></cellXfs>"
            + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>");
        StringBuilder sheet = new StringBuilder("<worksheet xmlns=\"" + XLS + "\"><sheetViews><sheetView workbookViewId=\"0\">"
            + "<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>"
            + "<sheetFormatPr defaultRowHeight=\"15\"/><cols><col min=\"1\" max=\"3\" width=\"10\" customWidth=\"1\"/>"
            + "<col min=\"4\" max=\"4\" width=\"72\" customWidth=\"1\"/></cols><sheetData><row r=\"1\">");
        xCell(sheet, "A", 1, "Pagina", 1); xCell(sheet, "B", 1, "Riga", 1);
        xCell(sheet, "C", 1, "Parte", 1); xCell(sheet, "D", 1, "Testo OCR", 1);
        sheet.append("</row>");
        int row = 1;
        for (int p = 0; p < pages.size(); p++) {
            String[] lines = pages.get(p).split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                List<String> chunks = fixedChunks(lines[i], 1000);
                for (int k = 0; k < chunks.size(); k++) {
                    String chunk = chunks.get(k);
                    row++;
                    int estimatedRows = Math.max(1, (chunk.codePointCount(0, chunk.length()) + 59) / 60);
                    sheet.append("<row r=\"").append(row).append("\" ht=\"").append(16 * estimatedRows).append("\" customHeight=\"1\">");
                    xNumber(sheet, "A", row, p + 1); xNumber(sheet, "B", row, i + 1);
                    xNumber(sheet, "C", row, k + 1); xCell(sheet, "D", row, chunk, 2);
                    sheet.append("</row>");
                }
            }
        }
        sheet.append("</sheetData><autoFilter ref=\"A1:D").append(row).append("\"/></worksheet>");
        entry(zip, "xl/worksheets/sheet1.xml", sheet.toString());
    }

    private static List<String> fixedChunks(String text, int limit) {
        ArrayList<String> chunks = new ArrayList<>();
        int at = 0;
        while (at < text.length()) {
            int next = Math.min(text.length(), at + limit);
            if (next < text.length() && Character.isHighSurrogate(text.charAt(next - 1)) && Character.isLowSurrogate(text.charAt(next))) next--;
            chunks.add(text.substring(at, next)); at = next;
        }
        if (chunks.isEmpty()) chunks.add("");
        return chunks;
    }

    private static final class Slide {
        final String title;
        final List<String> rows;
        Slide(String title, List<String> rows) { this.title = title; this.rows = rows; }
    }

    private static void slideLines(List<String> rows, String line) {
        String text = line.replace("\t", "    ");
        if (text.isEmpty()) { rows.add(""); return; }
        int start = 0;
        while (start < text.length()) {
            int limit = start;
            for (int n = 0; n < 60 && limit < text.length(); n++) {
                limit += Character.charCount(text.codePointAt(limit));
            }
            if (limit == text.length()) { rows.add(text.substring(start)); return; }
            int space = text.lastIndexOf(' ', limit);
            int next = space > start + 25 ? space : limit;
            rows.add(text.substring(start, next));
            start = text.charAt(next) == ' ' ? next + 1 : next;
        }
    }

    private static List<Slide> slides(List<String> pages) throws IOException {
        ArrayList<Slide> slides = new ArrayList<>();
        for (int p = 0; p < pages.size(); p++) {
            ArrayList<String> rows = new ArrayList<>();
            for (String line : pages.get(p).split("\n", -1)) slideLines(rows, line);
            for (int i = 0; i < rows.size(); i += 9) {
                String title = "Pagina " + (p + 1) + (i == 0 ? "" : " (continua " + (i / 9 + 1) + ")");
                slides.add(new Slide(title, new ArrayList<>(rows.subList(i, Math.min(i + 9, rows.size())))));
                if (slides.size() > MAX_SLIDES) throw new IOException("Troppe diapositive per un solo file PowerPoint. Esporta meno pagine.");
            }
        }
        return slides;
    }
    private static String pptNs() { return " xmlns:p=\"" + PRES + "\" xmlns:a=\"" + DRAW + "\" xmlns:r=\"" + REL + "\""; }

    private static final String GROUP = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>"
        + "<p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/>"
        + "<a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>";

    private static final String MASTER_COLORS = "<p:clrMap bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" "
        + "accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" "
        + "accent6=\"accent6\" hlink=\"hlink\" folHlink=\"folHlink\"/>";

    private static final String MAP_INHERIT = "<p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr>";

    private static String box(int id, String name, int y, int h, int font, boolean bold, String color, List<String> rows) {
        StringBuilder out = new StringBuilder("<p:sp><p:nvSpPr><p:cNvPr id=\"" + id + "\" name=\"" + name + "\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr>"
            + "<p:spPr><a:xfrm><a:off x=\"548640\" y=\"" + y + "\"/><a:ext cx=\"11094720\" cy=\"" + h + "\"/></a:xfrm>"
            + "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/><a:ln><a:noFill/></a:ln></p:spPr>"
            + "<p:txBody><a:bodyPr wrap=\"square\" lIns=\"0\" tIns=\"0\" rIns=\"0\" bIns=\"0\"><a:normAutofit/></a:bodyPr><a:lstStyle/>");
        for (String line : rows) {
            out.append("<a:p><a:pPr><a:spcAft><a:spcPts val=\"300\"/></a:spcAft></a:pPr><a:r><a:rPr lang=\"it-IT\" sz=\"")
                .append(font).append("\" b=\"").append(bold ? 1 : 0)
                .append("\"><a:solidFill><a:srgbClr val=\"").append(color).append("\"/></a:solidFill><a:latin typeface=\"Arial\"/></a:rPr><a:t>")
                .append(xml(line)).append("</a:t></a:r><a:endParaRPr lang=\"it-IT\" sz=\"").append(font).append("\"/></a:p>");
        }
        return out.append("</p:txBody></p:sp>").toString();
    }

    private static void presentation(ZipOutputStream zip, List<Slide> slides) throws IOException {
        StringBuilder types = new StringBuilder(defaults()).append(override("ppt/presentation.xml", "presentationml.presentation.main"))
            .append(override("ppt/slideMasters/slideMaster1.xml", "presentationml.slideMaster"))
            .append(override("ppt/slideLayouts/slideLayout1.xml", "presentationml.slideLayout"))
            .append(override("ppt/theme/theme1.xml", "theme"));
        StringBuilder presentation = new StringBuilder("<p:presentation" + pptNs() + "><p:sldMasterIdLst>"
            + "<p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:sldIdLst>");
        StringBuilder pRels = new StringBuilder(relation("rId1", "slideMaster", "slideMasters/slideMaster1.xml"));
        for (int i = 1; i <= slides.size(); i++) {
            types.append(override("ppt/slides/slide" + i + ".xml", "presentationml.slide"));
            presentation.append("<p:sldId id=\"").append(255 + i).append("\" r:id=\"rId").append(i + 1).append("\"/>");
            pRels.append(relation("rId" + (i + 1), "slide", "slides/slide" + i + ".xml"));
        }
        entry(zip, "[Content_Types].xml", types.append("</Types>").toString());
        rootRels(zip, "ppt/presentation.xml");
        entry(zip, "ppt/presentation.xml", presentation
            .append("</p:sldIdLst><p:sldSz cx=\"12192000\" cy=\"6858000\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>").toString());
        entry(zip, "ppt/_rels/presentation.xml.rels", rels(pRels.toString()));
        entry(zip, "ppt/slideMasters/slideMaster1.xml", "<p:sldMaster" + pptNs() + "><p:cSld name=\"CartaScan\"><p:spTree>" + GROUP
            + "</p:spTree></p:cSld>" + MASTER_COLORS + "<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/>"
            + "</p:sldLayoutIdLst><p:txStyles><p:titleStyle/><p:bodyStyle/><p:otherStyle/></p:txStyles></p:sldMaster>");
        entry(zip, "ppt/slideMasters/_rels/slideMaster1.xml.rels", rels(relation("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml")
            + relation("rId2", "theme", "../theme/theme1.xml")));
        entry(zip, "ppt/slideLayouts/slideLayout1.xml", "<p:sldLayout" + pptNs() + " type=\"blank\" preserve=\"1\"><p:cSld name=\"CartaScan\"><p:spTree>"
            + GROUP + "</p:spTree></p:cSld>" + MAP_INHERIT + "</p:sldLayout>");
        entry(zip, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", rels(relation("rId1", "slideMaster", "../slideMasters/slideMaster1.xml")));
        entry(zip, "ppt/theme/theme1.xml", theme());
        int n = 0;
        for (Slide slide : slides) {
            n++;
            entry(zip, "ppt/slides/slide" + n + ".xml", "<p:sld" + pptNs() + "><p:cSld><p:spTree>" + GROUP
                + box(2, "Pagina", 360000, 850000, 3200, true, "133C43", java.util.Collections.singletonList(slide.title))
                + box(3, "Testo OCR", 1390000, 4950000, 1800, false, "173338", slide.rows)
                + "</p:spTree></p:cSld>" + MAP_INHERIT + "</p:sld>");
            entry(zip, "ppt/slides/_rels/slide" + n + ".xml.rels", rels(relation("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml")));
        }
    }

    private static String theme() {
        String[] names = {"dk1", "lt1", "dk2", "lt2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink"};
        String[] values = {"173338", "FFFFFF", "133C43", "F1F6F4", "176760", "E99850", "88A6A1", "386575", "6A573E", "B0C7BF", "165A7D", "723F69"};
        StringBuilder scheme = new StringBuilder();
        for (int i = 0; i < names.length; i++) scheme.append("<a:").append(names[i]).append("><a:srgbClr val=\"")
            .append(values[i]).append("\"/></a:").append(names[i]).append(">");
        String fill = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>";
        String font = "<a:latin typeface=\"Arial\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/>";
        StringBuilder strokes = new StringBuilder();
        for (int width : new int[]{9525, 25400, 38100}) strokes.append("<a:ln w=\"").append(width).append("\">")
            .append(fill).append("<a:prstDash val=\"solid\"/></a:ln>");
        String effects = "<a:effectStyle><a:effectLst/></a:effectStyle>";
        return "<a:theme xmlns:a=\"" + DRAW + "\" name=\"CartaScan\"><a:themeElements><a:clrScheme name=\"CartaScan\">" + scheme
            + "</a:clrScheme><a:fontScheme name=\"CartaScan\"><a:majorFont>" + font + "</a:majorFont><a:minorFont>" + font + "</a:minorFont></a:fontScheme>"
            + "<a:fmtScheme name=\"CartaScan\"><a:fillStyleLst>" + fill + fill + fill + "</a:fillStyleLst><a:lnStyleLst>" + strokes + "</a:lnStyleLst>"
            + "<a:effectStyleLst>" + effects + effects + effects + "</a:effectStyleLst><a:bgFillStyleLst>" + fill + fill + fill
            + "</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>";
    }
}
