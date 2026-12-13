package it.cartascan.app;

import android.graphics.Bitmap;
import android.os.Looper;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.barcode.BarcodeScanner;
import com.google.mlkit.vision.barcode.BarcodeScannerOptions;
import com.google.mlkit.vision.barcode.BarcodeScanning;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.common.InputImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutionException;

/** QR-only recognition from a caller-owned, already oriented image; no intents or persistence. */
final class CartaQr {
    private static final long MAX_IMAGE_PIXELS = 12_000_000;
    private static final int MAX_RESULTS = 20;
    private static final int MAX_TEXT_UNITS = 8_192;
    private CartaQr() {}

    /**
     * Run on a worker. Keep the software bitmap live and unchanged until this returns.
     * Results are raw untrusted text, not links or actions; null/binary-only values are omitted.
     * The app must render results as plain text with automatic link handling disabled.
     */
    static List<String> read(Bitmap bitmap) throws InterruptedException, ExecutionException {
        if (Looper.getMainLooper().getThread() == Thread.currentThread()) {
            throw new IllegalStateException("Leggi il QR fuori dal thread dell'interfaccia.");
        }
        if (bitmap == null || bitmap.isRecycled()
                || bitmap.getConfig() == Bitmap.Config.HARDWARE
                || (long) bitmap.getWidth() * bitmap.getHeight() > MAX_IMAGE_PIXELS) {
            throw new IllegalArgumentException("Immagine QR non valida o troppo grande.");
        }
        BarcodeScannerOptions options = new BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build();
        BarcodeScanner scanner = BarcodeScanning.getClient(options);
        try {
            List<Barcode> found = Tasks.await(scanner.process(InputImage.fromBitmap(bitmap, 0)));
            LinkedHashSet<String> unique = new LinkedHashSet<>();
            for (Barcode code : found) {
                if (code.getFormat() != Barcode.FORMAT_QR_CODE) continue;
                String value = code.getRawValue();
                if (value == null || value.isEmpty() || value.length() > MAX_TEXT_UNITS) continue;
                unique.add(value);
                if (unique.size() == MAX_RESULTS) break;
            }
            return Collections.unmodifiableList(new ArrayList<>(unique));
        } finally {
            scanner.close();
        }
    }
}
