package it.cartascan.app;

import android.os.ParcelFileDescriptor;

interface IOfficeImport {
    /**
     * Estrae il testo da un file Office (DOCX, XLSX, PPTX).
     * Restituisce il testo estratto o stringa vuota se non leggibile.
     */
    String extractText(in ParcelFileDescriptor source);

    /**
     * Verifica se il file è un formato Office supportato.
     */
    boolean isSupportedFormat(in ParcelFileDescriptor source);
}