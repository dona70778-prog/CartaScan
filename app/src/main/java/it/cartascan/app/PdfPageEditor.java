package it.cartascan.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.*;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Utility for manipulating existing PDF pages: merge multiple PDFs, split a PDF,
 * reorder/remove pages. All operations are offline, no network access.
 * Reuses the existing PDF writing pipeline (PdfDocument) for consistency.
 */
public final class PdfPageEditor {

    private static final String TAG = "PdfPageEditor";
    private static final int MAX_PAGES = 20;
    private static final int MAX_DIMENSION = 2560;
    private static final int JPEG_QUALITY = 92;

    private PdfPageEditor() {}

    /**
     * Represents a page from a source PDF with its metadata.
     */
    public static final class PageInfo {
        public final String sourcePdfPath;  // Path or URI identifier for the source PDF
        public final int pageIndex;          // Page index in source PDF (0-based)
        public final int width;
        public final int height;

        public PageInfo(String sourcePdfPath, int pageIndex, int width, int height) {
            this.sourcePdfPath = sourcePdfPath;
            this.pageIndex = pageIndex;
            this.width = width;
            this.height = height;
        }
    }

    /**
     * Result of a PDF page editing operation.
     */
    public static final class Result {
        public final boolean success;
        public final String errorMessage;
        public final File outputFile;

        private Result(boolean success, String errorMessage, File outputFile) {
            this.success = success;
            this.errorMessage = errorMessage;
            this.outputFile = outputFile;
        }

        public static Result ok(File outputFile) {
            return new Result(true, null, outputFile);
        }

        public static Result error(String message) {
            return new Result(false, message, null);
        }
    }

    /**
     * Extracts page information from a PDF without rendering.
     */
    public static List<PageInfo> getPageInfos(Context context, Uri pdfUri) {
        List<PageInfo> pages = new ArrayList<>();
        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;

        try {
            pfd = context.getContentResolver().openFileDescriptor(pdfUri, "r");
            if (pfd == null) {
                Log.w(TAG, "Cannot open PDF: " + pdfUri);
                return pages;
            }
            renderer = new PdfRenderer(pfd);
            int pageCount = renderer.getPageCount();

            for (int i = 0; i < pageCount; i++) {
                PdfRenderer.Page page = renderer.openPage(i);
                try {
                    pages.add(new PageInfo(pdfUri.toString(), i, page.getWidth(), page.getHeight()));
                } finally {
                    page.close();
                }
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Failed to read PDF page info", e);
        } finally {
            if (renderer != null) try { renderer.close(); } catch (Exception ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Exception ignored) {}
        }
        return pages;
    }

    /**
     * Extracts page information from a local PDF file.
     */
    public static List<PageInfo> getPageInfos(File pdfFile) {
        List<PageInfo> pages = new ArrayList<>();
        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;

        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(pfd);
            int pageCount = renderer.getPageCount();

            for (int i = 0; i < pageCount; i++) {
                PdfRenderer.Page page = renderer.openPage(i);
                try {
                    pages.add(new PageInfo(pdfFile.getAbsolutePath(), i, page.getWidth(), page.getHeight()));
                } finally {
                    page.close();
                }
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Failed to read PDF page info from file", e);
        } finally {
            if (renderer != null) try { renderer.close(); } catch (Exception ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Exception ignored) {}
        }
        return pages;
    }

    /**
     * Renders a specific page from a PDF to a bitmap.
     */
    public static Bitmap renderPage(Context context, Uri pdfUri, int pageIndex, int maxDimension) {
        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;

        try {
            pfd = context.getContentResolver().openFileDescriptor(pdfUri, "r");
            if (pfd == null) return null;
            renderer = new PdfRenderer(pfd);

            if (pageIndex < 0 || pageIndex >= renderer.getPageCount()) return null;

            PdfRenderer.Page page = renderer.openPage(pageIndex);
            try {
                return renderPageToBitmap(page, maxDimension);
            } finally {
                page.close();
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Failed to render page " + pageIndex, e);
            return null;
        } finally {
            if (renderer != null) try { renderer.close(); } catch (Exception ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Exception ignored) {}
        }
    }

    /**
     * Renders a specific page from a local PDF file to a bitmap.
     */
    public static Bitmap renderPage(File pdfFile, int pageIndex, int maxDimension) {
        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;

        try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(pfd);

            if (pageIndex < 0 || pageIndex >= renderer.getPageCount()) return null;

            PdfRenderer.Page page = renderer.openPage(pageIndex);
            try {
                return renderPageToBitmap(page, maxDimension);
            } finally {
                page.close();
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Failed to render page " + pageIndex + " from file", e);
            return null;
        } finally {
            if (renderer != null) try { renderer.close(); } catch (Exception ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Exception ignored) {}
        }
    }

    private static Bitmap renderPageToBitmap(PdfRenderer.Page page, int maxDimension) {
        int width = page.getWidth();
        int height = page.getHeight();
        if (width <= 0 || height <= 0) return null;

        float scale = 1f;
        if (width > maxDimension || height > maxDimension) {
            scale = Math.min((float) maxDimension / width, (float) maxDimension / height);
        }

        int targetWidth = Math.max(1, Math.round(width * scale));
        int targetHeight = Math.max(1, Math.round(height * scale));

        Bitmap bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888);
        try {
            bitmap.eraseColor(Color.WHITE);
            Matrix matrix = new Matrix();
            matrix.setScale(scale, scale);
            page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bitmap;
        } catch (Exception e) {
            bitmap.recycle();
            Log.w(TAG, "Page render failed", e);
            return null;
        }
    }

    /**
     * Merges multiple PDFs into a single PDF with specified page order.
     * Each entry in pageOrder specifies which page from which source PDF to include.
     *
     * @param context       Context for ContentResolver
     * @param sourcePdfs    List of source PDF URIs
     * @param pageOrder     List of (sourceIndex, pageIndex) pairs defining the output page order
     * @param outputFile    Destination file
     * @return              Result with success status and output file
     */
    public static Result mergePdfs(Context context, List<Uri> sourcePdfs,
                                    List<int[]> pageOrder, File outputFile) {
        if (sourcePdfs == null || sourcePdfs.isEmpty() || pageOrder == null || pageOrder.isEmpty()
                || outputFile == null) {
            return Result.error("Parametri non validi");
        }

        if (pageOrder.size() > MAX_PAGES) {
            return Result.error("Limite superato: massimo " + MAX_PAGES + " pagine per documento");
        }

        PdfDocument document = new PdfDocument();
        List<ParcelFileDescriptor> openFds = new ArrayList<>();
        List<PdfRenderer> renderers = new ArrayList<>();

        try {
            // Open all source PDFs
            for (Uri uri : sourcePdfs) {
                ParcelFileDescriptor pfd = context.getContentResolver().openFileDescriptor(uri, "r");
                if (pfd == null) {
                    return Result.error("Impossibile aprire PDF: " + uri);
                }
                openFds.add(pfd);
                renderers.add(new PdfRenderer(pfd));
            }

            // Process each page in the specified order
            for (int i = 0; i < pageOrder.size(); i++) {
                int[] pair = pageOrder.get(i);
                int sourceIdx = pair[0];
                int pageIdx = pair[1];

                if (sourceIdx < 0 || sourceIdx >= renderers.size()) {
                    return Result.error("Indice sorgente non valido: " + sourceIdx);
                }

                PdfRenderer renderer = renderers.get(sourceIdx);
                if (pageIdx < 0 || pageIdx >= renderer.getPageCount()) {
                    return Result.error("Indice pagina non valido: " + pageIdx + " per sorgente " + sourceIdx);
                }

                PdfRenderer.Page page = renderer.openPage(pageIdx);
                try {
                    Bitmap bitmap = renderPageToBitmap(page, MAX_DIMENSION);
                    if (bitmap == null) {
                        return Result.error("Impossibile renderizzare pagina " + pageIdx + " da sorgente " + sourceIdx);
                    }

                    // Create PDF page with standard dimensions (A4 at 72 DPI)
                    int w = bitmap.getWidth() > bitmap.getHeight() ? 842 : 595;
                    int h = w == 842 ? 595 : 842;
                    PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(w, h, i + 1).create();
                    PdfDocument.Page pdfPage = document.startPage(pageInfo);

                    // Draw white background
                    pdfPage.getCanvas().drawColor(Color.WHITE);

                    // Draw bitmap centered with margin
                    float scale = Math.min((w - 30f) / bitmap.getWidth(), (h - 30f) / bitmap.getHeight());
                    float bw = bitmap.getWidth() * scale;
                    float bh = bitmap.getHeight() * scale;
                    android.graphics.RectF dst = new android.graphics.RectF(
                            (w - bw) / 2f, (h - bh) / 2f, (w + bw) / 2f, (h + bh) / 2f);
                    pdfPage.getCanvas().drawBitmap(bitmap, null, dst, new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));

                    document.finishPage(pdfPage);
                    bitmap.recycle();
                } finally {
                    page.close();
                }
            }

            // Write output PDF
            if (document.getPages().isEmpty()) {
                return Result.error("Nessuna pagina valida creata");
            }

            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                document.writeTo(fos);
            }

            if (!outputFile.exists() || outputFile.length() == 0) {
                return Result.error("File di output vuoto o mancante");
            }

            Log.i(TAG, "PDF merged successfully: " + outputFile.length() + " bytes, " + pageOrder.size() + " pages");
            return Result.ok(outputFile);

        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Merge failed", e);
            try { outputFile.delete(); } catch (Exception ignored) {}
            return Result.error("Unione fallita: " + e.getMessage());
        } finally {
            for (PdfRenderer r : renderers) try { r.close(); } catch (Exception ignored) {}
            for (ParcelFileDescriptor fd : openFds) try { fd.close(); } catch (Exception ignored) {}
            document.close();
        }
    }

    /**
     * Splits a PDF into multiple PDFs based on page ranges.
     * Each range defines a new output PDF.
     *
     * @param context       Context for ContentResolver
     * @param sourcePdf     Source PDF URI
     * @param ranges        List of (startPage, endPage) pairs (inclusive, 0-based)
     * @param outputDir     Directory to write output PDFs
     * @param baseName      Base name for output files
     * @return              List of created output files
     */
    public static List<File> splitPdf(Context context, Uri sourcePdf,
                                       List<int[]> ranges, File outputDir, String baseName) {
        List<File> outputs = new ArrayList<>();
        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;

        try {
            pfd = context.getContentResolver().openFileDescriptor(sourcePdf, "r");
            if (pfd == null) return outputs;
            renderer = new PdfRenderer(pfd);
            int totalPages = renderer.getPageCount();

            for (int r = 0; r < ranges.size(); r++) {
                int[] range = ranges.get(r);
                int start = range[0];
                int end = range[1];

                if (start < 0 || end >= totalPages || start > end) {
                    Log.w(TAG, "Invalid range: " + start + "-" + end);
                    continue;
                }

                int pageCount = end - start + 1;
                if (pageCount > MAX_PAGES) {
                    Log.w(TAG, "Range exceeds max pages: " + pageCount);
                    continue;
                }

                File outFile = new File(outputDir, baseName + "_part" + (r + 1) + ".pdf");
                PdfDocument document = new PdfDocument();

                try {
                    for (int i = 0; i < pageCount; i++) {
                        PdfRenderer.Page page = renderer.openPage(start + i);
                        try {
                            Bitmap bitmap = renderPageToBitmap(page, MAX_DIMENSION);
                            if (bitmap == null) continue;

                            int w = bitmap.getWidth() > bitmap.getHeight() ? 842 : 595;
                            int h = w == 842 ? 595 : 842;
                            PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(w, h, i + 1).create();
                            PdfDocument.Page pdfPage = document.startPage(pageInfo);

                            pdfPage.getCanvas().drawColor(Color.WHITE);
                            float scale = Math.min((w - 30f) / bitmap.getWidth(), (h - 30f) / bitmap.getHeight());
                            float bw = bitmap.getWidth() * scale;
                            float bh = bitmap.getHeight() * scale;
                            android.graphics.RectF dst = new android.graphics.RectF(
                                    (w - bw) / 2f, (h - bh) / 2f, (w + bw) / 2f, (h + bh) / 2f);
                            pdfPage.getCanvas().drawBitmap(bitmap, null, dst, new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));

                            document.finishPage(pdfPage);
                            bitmap.recycle();
                        } finally {
                            page.close();
                        }
                    }

                    if (!document.getPages().isEmpty()) {
                        try (FileOutputStream fos = new FileOutputStream(outFile)) {
                            document.writeTo(fos);
                        }
                        if (outFile.exists() && outFile.length() > 0) {
                            outputs.add(outFile);
                        }
                    }
                } finally {
                    document.close();
                }
            }
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Split failed", e);
        } finally {
            if (renderer != null) try { renderer.close(); } catch (Exception ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Exception ignored) {}
        }
        return outputs;
    }

    /**
     * Reorders pages within a single PDF and saves as new PDF.
     *
     * @param context       Context for ContentResolver
     * @param sourcePdf     Source PDF URI
     * @param newOrder      New page order (0-based indices from source)
     * @param outputFile    Destination file
     * @return              Result with success status
     */
    public static Result reorderPdf(Context context, Uri sourcePdf,
                                     int[] newOrder, File outputFile) {
        List<Uri> sources = new ArrayList<>();
        sources.add(sourcePdf);
        List<int[]> pageOrder = new ArrayList<>();
        for (int idx : newOrder) {
            pageOrder.add(new int[]{0, idx});
        }
        return mergePdfs(context, sources, pageOrder, outputFile);
    }

    /**
     * Removes pages from a PDF and saves as new PDF.
     *
     * @param context       Context for ContentResolver
     * @param sourcePdf     Source PDF URI
     * @param pagesToRemove Set of page indices to remove (0-based)
     * @param outputFile    Destination file
     * @return              Result with success status
     */
    public static Result removePages(Context context, Uri sourcePdf,
                                      java.util.Set<Integer> pagesToRemove, File outputFile) {
        ParcelFileDescriptor pfd = null;
        PdfRenderer renderer = null;

        try {
            pfd = context.getContentResolver().openFileDescriptor(sourcePdf, "r");
            if (pfd == null) return Result.error("Impossibile aprire PDF");
            renderer = new PdfRenderer(pfd);
            int totalPages = renderer.getPageCount();

            List<int[]> pageOrder = new ArrayList<>();
            for (int i = 0; i < totalPages; i++) {
                if (!pagesToRemove.contains(i)) {
                    pageOrder.add(new int[]{0, i});
                }
            }

            if (pageOrder.isEmpty()) {
                return Result.error("Tutte le pagine verrebbero rimosse");
            }

            List<Uri> sources = new ArrayList<>();
            sources.add(sourcePdf);
            return mergePdfs(context, sources, pageOrder, outputFile);

        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Remove pages failed", e);
            return Result.error("Rimozione pagine fallita: " + e.getMessage());
        } finally {
            if (renderer != null) try { renderer.close(); } catch (Exception ignored) {}
            if (pfd != null) try { pfd.close(); } catch (Exception ignored) {}
        }
    }

    /**
     * Async version of mergePdfs for background execution.
     */
    public static void mergePdfsAsync(Context context, List<Uri> sourcePdfs,
                                       List<int[]> pageOrder, File outputFile,
                                       java.util.function.Consumer<Result> callback) {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            Result result = mergePdfs(context, sourcePdfs, pageOrder, outputFile);
            callback.accept(result);
            executor.shutdown();
        });
    }
}