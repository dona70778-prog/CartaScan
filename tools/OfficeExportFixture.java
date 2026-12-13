package it.cartascan.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class OfficeExportFixture {
    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        String sample = "Caff\u00e8 \u2013 citt\u00e0 e 25 \u20ac <a>& \" \ud83d\udcf7";
        String longLine = "x".repeat(1200);
        List<String> pages = Arrays.asList(sample + "\r\n=SUM(1,2)\r\n" + longLine + "\r\nUltima riga pagina 1", "Pagina due\tColonna\nFine\u0001");
        for (OfficeExport.Format format : OfficeExport.Format.values()) {
            try (OutputStream out = Files.newOutputStream(dir.resolve("ocr." + format.extension))) {
                OfficeExport.write(out, format, pages);
            }
        }
        try {
            OfficeExport.write(new ByteArrayOutputStream(), OfficeExport.Format.DOCX, Collections.emptyList());
            throw new AssertionError("Zero pages not rejected");
        } catch (IOException expected) {}
        final class TrackingStream extends ByteArrayOutputStream {
            boolean closed = false;
            @Override public void close() { closed = true; }
        }
        TrackingStream track = new TrackingStream();
        OfficeExport.write(track, OfficeExport.Format.DOCX, Collections.singletonList(""));
        if (track.closed || track.size() == 0) throw new AssertionError("Bad output ownership");
    }
}
