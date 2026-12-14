package it.cartascan.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.WorkInfo;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.android.gms.tasks.Tasks;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions;
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions;
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Worker for processing OCR on a single document in background.
 * Processes one document at a time, saves extracted text as content.txt in the document directory.
 * All operations are offline, no network access.
 */
public final class OcrWorker extends Worker {

    private static final String TAG = "OcrWorker";
    public static final String KEY_DOC_ID = "doc_id";
    public static final String KEY_SCRIPT = "ocr_script";
    public static final String KEY_PROGRESS = "progress";
    public static final String KEY_RESULT = "result";
    public static final String KEY_ERROR = "error";

    public OcrWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        String docId = getInputData().getString(KEY_DOC_ID);
        int scriptIndex = getInputData().getInt(KEY_SCRIPT, 0);

        if (docId == null) {
            return Result.failure(new Data.Builder().putString(KEY_ERROR, "ID documento mancante").build());
        }

        try {
            // Get document directory
            File library = new File(getApplicationContext().getFilesDir(), "documents");
            File docDir = new File(library, docId);
            if (!docDir.exists() || !docDir.isDirectory()) {
                return Result.failure(new Data.Builder().putString(KEY_ERROR, "Documento non trovato: " + docId).build());
            }

            // Read index.json to get page list
            File indexFile = new File(docDir, "index.json");
            if (!indexFile.exists()) {
                return Result.failure(new Data.Builder().putString(KEY_ERROR, "Index non trovato").build());
            }

            String indexJson = new String(java.nio.file.Files.readAllBytes(indexFile.toPath()), StandardCharsets.UTF_8);
            org.json.JSONObject index = new org.json.JSONObject(indexJson);
            org.json.JSONArray pages = index.getJSONArray("pages");

            // Get text recognizer for the script
            var recognizer = getRecognizerForScript(scriptIndex);

            StringBuilder allText = new StringBuilder();
            int totalPages = pages.length();

            for (int i = 0; i < totalPages; i++) {
                org.json.JSONObject page = pages.getJSONObject(i);
                String fileName = page.getString("file");
                File imageFile = new File(docDir, fileName);

                if (!imageFile.exists()) {
                    Log.w(TAG, "Page image not found: " + fileName);
                    continue;
                }

                // Decode bitmap
                Bitmap bitmap = BitmapFactory.decodeFile(imageFile.getAbsolutePath());
                if (bitmap == null) {
                    Log.w(TAG, "Failed to decode: " + fileName);
                    continue;
                }

                try {
                    // Process OCR
                    InputImage image = InputImage.fromBitmap(bitmap, 0);
                    Text result = Tasks.await(recognizer.process(image));
                    if (result != null && result.getText() != null && !result.getText().isEmpty()) {
                        allText.append(result.getText()).append("\n\n");
                    }
                } finally {
                    bitmap.recycle();
                }

                // Report progress
                int progress = (int) (((i + 1) * 100) / totalPages);
                setProgressAsync(new Data.Builder().putInt(KEY_PROGRESS, progress).build());
            }

            recognizer.close();

            // Save extracted text
            File textFile = new File(docDir, "content.txt");
            try (FileOutputStream fos = new FileOutputStream(textFile)) {
                fos.write(allText.toString().getBytes(StandardCharsets.UTF_8));
            }

            // Update index.json with OCR completion flag
            index.put("ocrDone", true);
            index.put("ocrScript", scriptIndex);
            java.nio.file.Files.write(indexFile.toPath(), index.toString().getBytes(StandardCharsets.UTF_8));

            return Result.success(new Data.Builder()
                    .putString(KEY_RESULT, "OCR completato per " + docId)
                    .putString(KEY_DOC_ID, docId)
                    .build());

        } catch (Exception e) {
            Log.e(TAG, "OCR failed for " + docId, e);
            return Result.failure(new Data.Builder().putString(KEY_ERROR, e.getMessage()).build());
        }
    }

    private com.google.mlkit.vision.text.TextRecognizer getRecognizerForScript(int script) {
        switch (script) {
            case 1: return TextRecognition.getClient(new ChineseTextRecognizerOptions.Builder().build());
            case 2: return TextRecognition.getClient(new JapaneseTextRecognizerOptions.Builder().build());
            case 3: return TextRecognition.getClient(new KoreanTextRecognizerOptions.Builder().build());
            case 4: return TextRecognition.getClient(new DevanagariTextRecognizerOptions.Builder().build());
            default: return TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        }
    }

    /**
     * Enqueues an OCR job for a document.
     */
    public static void enqueue(Context context, String docId, int scriptIndex) {
        androidx.work.WorkManager workManager = androidx.work.WorkManager.getInstance(context);
        Data inputData = new Data.Builder()
                .putString(KEY_DOC_ID, docId)
                .putInt(KEY_SCRIPT, scriptIndex)
                .build();
        androidx.work.OneTimeWorkRequest request = new androidx.work.OneTimeWorkRequest.Builder(OcrWorker.class)
                .setInputData(inputData)
                .addTag("ocr_" + docId)
                .build();
        workManager.enqueue(request);
    }

    /**
     * Enqueues multiple OCR jobs sequentially (chained).
     */
    public static void enqueueBatch(Context context, java.util.List<String> docIds, int scriptIndex) {
        androidx.work.WorkManager workManager = androidx.work.WorkManager.getInstance(context);
        java.util.List<androidx.work.OneTimeWorkRequest> requests = new java.util.ArrayList<>();
        for (String docId : docIds) {
            Data inputData = new Data.Builder()
                    .putString(KEY_DOC_ID, docId)
                    .putInt(KEY_SCRIPT, scriptIndex)
                    .build();
            androidx.work.OneTimeWorkRequest request = new androidx.work.OneTimeWorkRequest.Builder(OcrWorker.class)
                    .setInputData(inputData)
                    .addTag("ocr_" + docId)
                    .build();
            requests.add(request);
        }
        // Chain them to run sequentially
        workManager.beginWith(requests.get(0)).then(requests.subList(1, requests.size())).enqueue();
    }

    /**
     * Gets the current progress of an OCR job.
     */
    public static androidx.work.WorkInfo getWorkInfo(Context context, String docId) {
        androidx.work.WorkManager workManager = androidx.work.WorkManager.getInstance(context);
        try {
            ListenableFuture<List<WorkInfo>> future = workManager.getWorkInfosByTag("ocr_" + docId);
            List<WorkInfo> infos = future.get(2, TimeUnit.SECONDS);
            if (!infos.isEmpty()) return infos.get(0);
            return null;
        } catch (Exception e) {
            return null;
        }
    }
}