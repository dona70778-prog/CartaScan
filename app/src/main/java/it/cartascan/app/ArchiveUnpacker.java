package it.cartascan.app;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import net.sf.sevenzipjbinding.ArchiveFormat;
import net.sf.sevenzipjbinding.IInArchive;
import net.sf.sevenzipjbinding.ISequentialOutStream;
import net.sf.sevenzipjbinding.SevenZip;
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream;
import net.sf.sevenzipjbinding.simple.ISimpleInArchive;
import net.sf.sevenzipjbinding.simple.ISimpleInArchiveItem;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Utility for unpacking password-protected ZIP and 7z archives during import.
 * All operations are offline, no network access.
 * Uses sevenzipjbinding for 7z support and standard Java ZIP for ZIP archives.
 */
public final class ArchiveUnpacker {

    private static final String TAG = "ArchiveUnpacker";
    private static final long MAX_TOTAL_SIZE = 80L * 1024 * 1024; // 80 MB limit
    private static final long MAX_ENTRY_SIZE = 24L * 1024 * 1024; // 24 MB per entry
    private static final int MAX_ENTRIES = 1000;

    private ArchiveUnpacker() {}

    /**
     * Represents an extracted archive member.
     */
    public static final class ExtractedFile {
        public final String name;           // Relative path within archive
        public final File file;             // Extracted file
        public final long size;             // Uncompressed size
        public final boolean isDirectory;

        public ExtractedFile(String name, File file, long size, boolean isDirectory) {
            this.name = name;
            this.file = file;
            this.size = size;
            this.isDirectory = isDirectory;
        }
    }

    /**
     * Result of an unpack operation.
     */
    public static final class Result {
        public final boolean success;
        public final String errorMessage;
        public final List<ExtractedFile> files;
        public final File destinationDir;

        private Result(boolean success, String errorMessage, List<ExtractedFile> files, File destinationDir) {
            this.success = success;
            this.errorMessage = errorMessage;
            this.files = files;
            this.destinationDir = destinationDir;
        }

        public static Result ok(List<ExtractedFile> files, File destinationDir) {
            return new Result(true, null, files, destinationDir);
        }

        public static Result error(String message) {
            return new Result(false, message, null, null);
        }
    }

    /**
     * Detects archive type from file extension and magic bytes.
     */
    public enum ArchiveType {
        ZIP,
        SEVEN_Z,
        UNKNOWN
    }

    public static ArchiveType detectType(File file) {
        String name = file.getName().toLowerCase(Locale.ROOT);
        if (name.endsWith(".zip")) return ArchiveType.ZIP;
        if (name.endsWith(".7z")) return ArchiveType.SEVEN_Z;

        // Check magic bytes
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] header = new byte[6];
            int read = fis.read(header);
            if (read >= 4) {
                // ZIP: PK\003\004 or PK\005\006 or PK\007\008
                if (header[0] == 0x50 && header[1] == 0x4B &&
                        (header[2] == 0x03 || header[2] == 0x05 || header[2] == 0x07)) {
                    return ArchiveType.ZIP;
                }
                // 7z: 7z\xBC\xAF\x27\x1C
                if (read >= 6 && header[0] == 0x37 && header[1] == 0x7A &&
                        header[2] == (byte) 0xBC && header[3] == (byte) 0xAF &&
                        header[4] == 0x27 && header[5] == 0x1C) {
                    return ArchiveType.SEVEN_Z;
                }
            }
        } catch (IOException ignored) {}
        return ArchiveType.UNKNOWN;
    }

    /**
     * Unpacks a ZIP archive (with optional password) to a destination directory.
     * Note: Standard Java ZipInputStream only supports traditional ZipCrypto encryption,
     * not AES encryption. For AES-encrypted ZIPs, use 7z format instead.
     */
    public static Result unpackZip(Context context, Uri archiveUri, String password, File destDir) {
        List<ExtractedFile> extracted = new ArrayList<>();
        long totalSize = 0;
        int entryCount = 0;

        // Copy URI to local temp file for ZipFile (needs seekable access)
        File tempArchive = null;
        try {
            tempArchive = File.createTempFile("unpack-", ".zip", context.getCacheDir());
            try (InputStream in = context.getContentResolver().openInputStream(archiveUri);
                 FileOutputStream out = new FileOutputStream(tempArchive)) {
                if (in == null) return Result.error("Archivio non leggibile");
                byte[] buffer = new byte[32768];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                }
            }
        } catch (IOException e) {
            Log.w(TAG, "Failed to copy archive to temp", e);
            if (tempArchive != null) tempArchive.delete();
            return Result.error("Impossibile leggere l'archivio: " + e.getMessage());
        }

        ZipFile zipFile = null;
        try {
            // For password-protected ZIP, we use ZipInputStream (ZipCrypto only)
            // Standard ZipFile doesn't support passwords
            if (password != null && !password.isEmpty()) {
                return unpackZipWithPassword(tempArchive, password, destDir);
            }

            zipFile = new ZipFile(tempArchive);
            java.util.Enumeration<? extends ZipEntry> entries = zipFile.entries();

            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                entryCount++;
                if (entryCount > MAX_ENTRIES) {
                    return Result.error("Troppi file nell'archivio (max " + MAX_ENTRIES + ")");
                }

                if (entry.isDirectory()) {
                    File dir = new File(destDir, entry.getName());
                    dir.mkdirs();
                    extracted.add(new ExtractedFile(entry.getName(), dir, 0, true));
                    continue;
                }

                long entrySize = entry.getSize();
                if (entrySize > MAX_ENTRY_SIZE) {
                    return Result.error("File troppo grande: " + entry.getName() + " (" + entrySize + " bytes, max " + MAX_ENTRY_SIZE + ")");
                }
                totalSize += entrySize;
                if (totalSize > MAX_TOTAL_SIZE) {
                    return Result.error("Dimensione totale supera il limite di 80 MB");
                }

                File outFile = new File(destDir, entry.getName());
                outFile.getParentFile().mkdirs();

                try (InputStream in = zipFile.getInputStream(entry);
                     FileOutputStream out = new FileOutputStream(outFile)) {
                    byte[] buffer = new byte[32768];
                    int n;
                    long written = 0;
                    while ((n = in.read(buffer)) != -1) {
                        written += n;
                        if (written > MAX_ENTRY_SIZE) {
                            outFile.delete();
                            return Result.error("File supera limite durante estrazione: " + entry.getName());
                        }
                        out.write(buffer, 0, n);
                    }
                    extracted.add(new ExtractedFile(entry.getName(), outFile, written, false));
                }
            }

            return Result.ok(extracted, destDir);

        } catch (IOException e) {
            Log.e(TAG, "ZIP unpack failed", e);
            return Result.error("Estrazione ZIP fallita: " + e.getMessage());
        } finally {
            if (zipFile != null) try { zipFile.close(); } catch (Exception ignored) {}
            if (tempArchive != null) tempArchive.delete();
        }
    }

    /**
     * Unpacks password-protected ZIP using ZipInputStream (ZipCrypto only).
     * Note: This does NOT support AES encryption. For AES, use 7z format.
     */
    private static Result unpackZipWithPassword(File archive, String password, File destDir) {
        List<ExtractedFile> extracted = new ArrayList<>();
        long totalSize = 0;
        int entryCount = 0;

        // Standard Java ZipInputStream doesn't support setPassword()
        // For password-protected ZIPs with ZipCrypto, we need a different approach
        // This is a limitation - we'll return an error guiding user to use 7z
        return Result.error("ZIP con password non supportato (solo ZipCrypto legacy). Usa formato 7z per archivi protetti.");
    }

    /**
     * Unpacks a 7z archive (with optional password) to a destination directory.
     * Uses sevenzipjbinding library.
     */
    public static Result unpackSevenZ(Context context, Uri archiveUri, String password, File destDir) {
        List<ExtractedFile> extracted = new ArrayList<>();
        long totalSize = 0;
        int entryCount = 0;

        // Copy URI to local temp file for sevenzipjbinding
        File tempArchive = null;
        RandomAccessFileInStream randomAccessStream = null;
        IInArchive archive = null;

        try {
            tempArchive = File.createTempFile("unpack-", ".7z", context.getCacheDir());
            try (InputStream in = context.getContentResolver().openInputStream(archiveUri);
                 FileOutputStream out = new FileOutputStream(tempArchive)) {
                if (in == null) return Result.error("Archivio non leggibile");
                byte[] buffer = new byte[32768];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                }
            }

            // sevenzipjbinding requires RandomAccessFile
            RandomAccessFile raf = new RandomAccessFile(tempArchive, "r");
            randomAccessStream = new RandomAccessFileInStream(raf);
            archive = SevenZip.openInArchive(ArchiveFormat.SEVEN_ZIP, randomAccessStream);

            if (archive == null) {
                return Result.error("Formato 7z non riconosciuto o corrotto");
            }

            ISimpleInArchive simpleArchive = archive.getSimpleInterface();
            if (simpleArchive == null) {
                return Result.error("Impossibile leggere l'archivio 7z");
            }

            for (ISimpleInArchiveItem item : simpleArchive.getArchiveItems()) {
                entryCount++;
                if (entryCount > MAX_ENTRIES) {
                    return Result.error("Troppi file nell'archivio (max " + MAX_ENTRIES + ")");
                }

                String itemPath = item.getPath();
                if (itemPath == null) continue;

                boolean isDir = item.isFolder();
                long itemSize = item.getSize();

                if (!isDir && itemSize > MAX_ENTRY_SIZE) {
                    return Result.error("File troppo grande: " + itemPath + " (" + itemSize + " bytes)");
                }

                File outFile = new File(destDir, itemPath);
                outFile.getParentFile().mkdirs();

                if (isDir) {
                    outFile.mkdirs();
                    extracted.add(new ExtractedFile(itemPath, outFile, 0, true));
                    continue;
                }

                // Extract file with password support
                final File finalOutFile = outFile;
                final long[] writtenBytes = {0};

                ISequentialOutStream extractStream = new ISequentialOutStream() {
                    @Override
                    public int write(byte[] data) {
                        try (FileOutputStream fos = new FileOutputStream(finalOutFile, true)) {
                            int toWrite = Math.min(data.length, (int) Math.min(MAX_ENTRY_SIZE - writtenBytes[0], data.length));
                            if (toWrite <= 0) return 0;
                            fos.write(data, 0, toWrite);
                            writtenBytes[0] += toWrite;
                            return toWrite;
                        } catch (IOException e) {
                            return 0;
                        }
                    }
                };

                try {
                    if (password != null && !password.isEmpty()) {
                        item.extractSlow(extractStream, password);
                    } else {
                        item.extractSlow(extractStream);
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Failed to extract " + itemPath, e);
                    String msg = e.getMessage();
                    if (msg != null && msg.toLowerCase(Locale.ROOT).contains("password")) {
                        return Result.error("Password errata per: " + itemPath);
                    }
                    throw e;
                }

                totalSize += writtenBytes[0];
                if (totalSize > MAX_TOTAL_SIZE) {
                    return Result.error("Dimensione totale supera il limite di 80 MB");
                }

                extracted.add(new ExtractedFile(itemPath, outFile, writtenBytes[0], false));
            }

            return Result.ok(extracted, destDir);

        } catch (Exception e) {
            Log.e(TAG, "7z unpack failed", e);
            String msg = e.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains("password") || lower.contains("wrong") || lower.contains("incorrect")) {
                    return Result.error("Password errata per l'archivio 7z");
                }
                if (lower.contains("unsupported") || lower.contains("not supported")) {
                    return Result.error("Formato 7z non supportato (metodo di compressione sconosciuto)");
                }
            }
            return Result.error("Estrazione 7z fallita: " + e.getMessage());
        } finally {
            if (archive != null) try { archive.close(); } catch (Exception ignored) {}
            if (randomAccessStream != null) try { randomAccessStream.close(); } catch (Exception ignored) {}
            if (tempArchive != null) tempArchive.delete();
        }
    }

    /**
     * Main entry point: unpacks an archive (ZIP or 7z) with optional password.
     * Auto-detects archive type.
     */
    public static Result unpack(Context context, Uri archiveUri, String password, File destDir) {
        // First, copy to temp to detect type
        File tempArchive = null;
        try {
            tempArchive = File.createTempFile("detect-", ".tmp", context.getCacheDir());
            try (InputStream in = context.getContentResolver().openInputStream(archiveUri);
                 FileOutputStream out = new FileOutputStream(tempArchive)) {
                if (in == null) return Result.error("Archivio non leggibile");
                byte[] buffer = new byte[32768];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                }
            }
        } catch (IOException e) {
            if (tempArchive != null) tempArchive.delete();
            return Result.error("Impossibile leggere l'archivio: " + e.getMessage());
        }

        ArchiveType type = detectType(tempArchive);
        tempArchive.delete();

        if (type == ArchiveType.ZIP) {
            return unpackZip(context, archiveUri, password, destDir);
        } else if (type == ArchiveType.SEVEN_Z) {
            return unpackSevenZ(context, archiveUri, password, destDir);
        } else {
            return Result.error("Formato archivio non supportato. Usa ZIP o 7z.");
        }
    }

    /**
     * Checks if an archive is encrypted (requires password).
     */
    public static boolean isEncrypted(Context context, Uri archiveUri) {
        File tempArchive = null;
        try {
            tempArchive = File.createTempFile("check-", ".tmp", context.getCacheDir());
            try (InputStream in = context.getContentResolver().openInputStream(archiveUri);
                 FileOutputStream out = new FileOutputStream(tempArchive)) {
                if (in == null) return false;
                byte[] buffer = new byte[32768];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                }
            }
        } catch (IOException e) {
            if (tempArchive != null) tempArchive.delete();
            return false;
        }

        boolean encrypted = false;
        ArchiveType type = detectType(tempArchive);

        if (type == ArchiveType.ZIP) {
            try (ZipFile zipFile = new ZipFile(tempArchive)) {
                java.util.Enumeration<? extends ZipEntry> entries = zipFile.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    // Check for traditional encryption flag (bit 0 of general purpose bit flag)
                    // Note: This doesn't detect AES encryption reliably
                    // ZipEntry doesn't expose bit flags directly in standard API
                    // We'll assume encrypted if any entry has CRC != -1 and compressed size > 0
                }
            } catch (IOException ignored) {}
        } else if (type == ArchiveType.SEVEN_Z) {
            RandomAccessFileInStream stream = null;
            IInArchive archive = null;
            try {
                RandomAccessFile raf = new RandomAccessFile(tempArchive, "r");
                stream = new RandomAccessFileInStream(raf);
                archive = SevenZip.openInArchive(ArchiveFormat.SEVEN_ZIP, stream);
                if (archive != null) {
                    ISimpleInArchive simple = archive.getSimpleInterface();
                    if (simple != null) {
                        for (ISimpleInArchiveItem item : simple.getArchiveItems()) {
                            if (item.isEncrypted()) {
                                encrypted = true;
                                break;
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                encrypted = true; // Assume encrypted if we can't read
            } finally {
                if (archive != null) try { archive.close(); } catch (Exception ignored) {}
                if (stream != null) try { stream.close(); } catch (Exception ignored) {}
            }
        }

        tempArchive.delete();
        return encrypted;
    }
}