package it.cartascan.app;
import android.os.ParcelFileDescriptor;
interface IPdfImport {
    int pages(in ParcelFileDescriptor source);
    boolean render(in ParcelFileDescriptor source, int index, in ParcelFileDescriptor target);
}
