package it.cartascan.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.util.Log;
import java.io.*;
import java.util.*;

public final class MultiImageToPdf {

    private static final String TAG = "MultiImageToPdf";
    private static final int MAX_DIMENSION = 2560; // Stesso limite della scansione
    private static final int JPEG_QUALITY = 92;

    private MultiImageToPdf() {}

    /**
     * Converte una lista di URI immagini in un PDF multi-pagina.
     *
     * @param context    Context per ContentResolver
     * @param uris       Lista di URI content:// validi
     * @param outputFile File di destinazione (verrà sovrascritto)
     * @return true se successo, false altrimenti
     */
    public static boolean convert(Context context, List<Uri> uris, File outputFile) {
        if (uris == null || uris.isEmpty() || outputFile == null) return false;

        PdfDocument document = new PdfDocument();
        List<File> tempFiles = new ArrayList<>();

        try {
            for (Uri uri : uris) {
                Bitmap bitmap = decodeUri(context, uri);
                if (bitmap == null) {
                    Log.w(TAG, "Impossibile decodificare: " + uri);
                    continue;
                }

                // Crea pagina PDF con dimensioni del bitmap
                PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(
                        bitmap.getWidth(), bitmap.getHeight(), document.getPages().size() + 1).create();
                PdfDocument.Page page = document.startPage(pageInfo);

                // Disegna bitmap centrato
                page.getCanvas().drawBitmap(bitmap, 0, 0, null);
                document.finishPage(page);
                bitmap.recycle();
            }

            if (document.getPages().isEmpty()) {
                Log.w(TAG, "Nessuna pagina valida creata");
                return false;
            }

            // Scrive su file
            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                document.writeTo(fos);
            }
            return true;

        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Errore creazione PDF", e);
            return false;
        } finally {
            document.close();
            // Cleanup temp files se usati
            for (File f : tempFiles) {
                try { f.delete(); } catch (Exception ignored) {}
            }
        }
    }

    /**
     * Decodifica un URI immagine con downsampling per limitare la memoria.
     */
    private static Bitmap decodeUri(Context context, Uri uri) {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) return null;

            // Prima leggi solo le dimensioni
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(input, null, bounds);

            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            // Calcola inSampleSize per downsampling
            int sampleSize = 1;
            while (bounds.outWidth / sampleSize > MAX_DIMENSION ||
                   bounds.outHeight / sampleSize > MAX_DIMENSION) {
                sampleSize <<= 1;
            }

            // Riapri stream per decodifica reale
            try (InputStream input2 = context.getContentResolver().openInputStream(uri)) {
                if (input2 == null) return null;
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = sampleSize;
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bitmap = BitmapFactory.decodeStream(input2, null, opts);

                // Ruota se necessario basandosi su EXIF (semplificato: assume orientamento corretto)
                // In produzione si userebbe ExifInterface per leggere l'orientamento

                return bitmap;
            }
        } catch (IOException | RuntimeException e) {
            Log.w(TAG, "Errore decodifica " + uri, e);
            return null;
        }
    }

    /**
     * Crea un PDF da immagini multiple con opzioni di layout.
     */
    public static class Builder {
        private final Context context;
        private final List<Uri> uris = new ArrayList<>();
        private boolean fitToPage = true;      // Adatta immagine alla pagina (mantiene aspect ratio)
        private int pageColor = 0xFFFFFFFF;    // Bianco
        private float marginPercent = 0f;      // Margine % pagina

        public Builder(Context context) {
            this.context = context;
        }

        public Builder addUri(Uri uri) {
            if (uri != null) uris.add(uri);
            return this;
        }

        public Builder addUris(Collection<Uri> more) {
            if (more != null) uris.addAll(more);
            return this;
        }

        public Builder fitToPage(boolean fit) {
            this.fitToPage = fit;
            return this;
        }

        public Builder pageColor(int color) {
            this.pageColor = color;
            return this;
        }

        public Builder marginPercent(float percent) {
            this.marginPercent = Math.max(0, Math.min(50, percent));
            return this;
        }

        public boolean build(File outputFile) {
            if (uris.isEmpty() || outputFile == null) return false;

            PdfDocument document = new PdfDocument();
            try {
                for (int i = 0; i < uris.size(); i++) {
                    Bitmap bitmap = decodeUri(context, uris.get(i));
                    if (bitmap == null) continue;

                    int pageWidth, pageHeight;
                    if (fitToPage) {
                        // Usa dimensioni standard A4 in punti (72 DPI): 595 x 842
                        // Ma scala per mantenere aspect ratio dell'immagine
                        pageWidth = 595;
                        pageHeight = 842;
                    } else {
                        pageWidth = bitmap.getWidth();
                        pageHeight = bitmap.getHeight();
                    }

                    PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(
                            pageWidth, pageHeight, i + 1).create();
                    PdfDocument.Page page = document.startPage(pageInfo);

                    // Sfondo
                    page.getCanvas().drawColor(pageColor);

                    // Calcola rect di destinazione
                    Rect src = new Rect(0, 0, bitmap.getWidth(), bitmap.getHeight());
                    Rect dst = new Rect(0, 0, pageWidth, pageHeight);

                    if (fitToPage) {
                        // Mantieni aspect ratio, centra
                        float scale = Math.min(
                                (pageWidth * (1 - marginPercent * 2)) / bitmap.getWidth(),
                                (pageHeight * (1 - marginPercent * 2)) / bitmap.getHeight());
                        float w = bitmap.getWidth() * scale;
                        float h = bitmap.getHeight() * scale;
                        dst = new Rect(
                                Math.round((pageWidth - w) / 2f),
                                Math.round((pageHeight - h) / 2f),
                                Math.round((pageWidth + w) / 2f),
                                Math.round((pageHeight + h) / 2f));
                    }

                    page.getCanvas().drawBitmap(bitmap, src, dst, null);
                    document.finishPage(page);
                    bitmap.recycle();
                }

                if (document.getPages().isEmpty()) return false;

                try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                    document.writeTo(fos);
                }
                return true;

            } catch (IOException | RuntimeException e) {
                Log.e(TAG, "Errore build PDF", e);
                return false;
            } finally {
                document.close();
            }
        }
    }
}