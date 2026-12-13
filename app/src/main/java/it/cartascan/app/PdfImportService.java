package it.cartascan.app;

import android.app.Service;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import java.io.IOException;

public final class PdfImportService extends Service {
    @Override public IBinder onBind(Intent intent) {
        return new IPdfImport.Stub() {
            @Override public int pages(ParcelFileDescriptor input) {
                try (ParcelFileDescriptor owned = input;
                     PdfRenderer pdf = new PdfRenderer(owned.dup())) {
                    return pdf.getPageCount();
                } catch (SecurityException e) {
                    return -2;
                } catch (IOException | RuntimeException e) {
                    return -1;
                }
            }

            @Override public boolean render(ParcelFileDescriptor input, int index, ParcelFileDescriptor target) {
                try (ParcelFileDescriptor owned = input;
                     ParcelFileDescriptor.AutoCloseOutputStream output = new ParcelFileDescriptor.AutoCloseOutputStream(target);
                     PdfRenderer pdf = new PdfRenderer(owned.dup());
                     PdfRenderer.Page page = pdf.openPage(index)) {
                    double scale = Math.min(3.0, 2048.0 / Math.max(page.getWidth(), page.getHeight()));
                    Bitmap bitmap = Bitmap.createBitmap(
                        Math.max(1, (int) Math.round(page.getWidth() * scale)),
                        Math.max(1, (int) Math.round(page.getHeight() * scale)), Bitmap.Config.ARGB_8888);
                    try {
                        bitmap.eraseColor(Color.WHITE);
                        Matrix matrix = new Matrix();
                        matrix.setScale((float) scale, (float) scale);
                        page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                        return bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output);
                    } finally {
                        bitmap.recycle();
                    }
                } catch (IOException | RuntimeException e) {
                    return false;
                }
            }
        };
    }
}
