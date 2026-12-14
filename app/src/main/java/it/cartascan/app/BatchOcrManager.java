package it.cartascan.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;

import com.google.android.gms.tasks.Tasks;
import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Manager for batch OCR operations using WorkManager.
 * Provides UI for selecting multiple documents and running OCR on them sequentially.
 * All operations are offline, no network access.
 */
final class BatchOcrManager {

    private static final String TAG = "BatchOcrManager";
    private static final int MAX_BATCH_DOCS = 20;

    /** Simple document info for batch operations. */
    static final class DocInfo {
        final String id;
        final String name;
        final int pageCount;
        DocInfo(String id, String name, int pageCount) {
            this.id = id; this.name = name; this.pageCount = pageCount;
        }
    }

    private BatchOcrManager() {}

    /**
     * Shows a dialog to select documents for batch OCR and starts the process.
     */
    static void showBatchOcrDialog(Activity activity, List<DocInfo> allDocs, int activeScript, Runnable onComplete) {
        if (allDocs == null || allDocs.isEmpty()) {
            Toast.makeText(activity, "Nessun documento nell'archivio.", Toast.LENGTH_SHORT).show();
            return;
        }

        // Filter docs that don't have OCR done yet
        List<DocInfo> pendingDocs = new ArrayList<>();
        File library = new File(activity.getFilesDir(), "documents");
        for (DocInfo doc : allDocs) {
            File indexFile = new File(library, doc.id + "/index.json");
            if (indexFile.exists()) {
                try {
                    String json = new String(java.nio.file.Files.readAllBytes(indexFile.toPath()), StandardCharsets.UTF_8);
                    org.json.JSONObject index = new org.json.JSONObject(json);
                    if (!index.optBoolean("ocrDone", false)) {
                        pendingDocs.add(doc);
                    }
                } catch (Exception ignored) {
                    pendingDocs.add(doc);
                }
            } else {
                pendingDocs.add(doc);
            }
        }

        if (pendingDocs.isEmpty()) {
            new AlertDialog.Builder(activity)
                    .setTitle("OCR Batch")
                    .setMessage("Tutti i documenti hanno già l'OCR completato.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }

        // Limit to MAX_BATCH_DOCS
        if (pendingDocs.size() > MAX_BATCH_DOCS) {
            pendingDocs = pendingDocs.subList(0, MAX_BATCH_DOCS);
        }

        final List<DocInfo> finalPendingDocs = pendingDocs;
        String[] docNames = new String[finalPendingDocs.size()];
        boolean[] checked = new boolean[finalPendingDocs.size()];
        for (int i = 0; i < finalPendingDocs.size(); i++) {
            docNames[i] = finalPendingDocs.get(i).name + " (" + finalPendingDocs.get(i).pageCount + " pagg.)";
            checked[i] = true; // All selected by default
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("OCR Batch - Seleziona documenti")
                .setMessage(finalPendingDocs.size() + " documenti senza OCR. Seleziona quelli da processare:")
                .setMultiChoiceItems(docNames, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Avvia OCR (" + activeScriptName(activity, activeScript) + ")", (dialog, which) -> {
                    List<DocInfo> selected = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) selected.add(finalPendingDocs.get(i));
                    }
                    if (selected.isEmpty()) return;
                    startBatchOcr(activity, selected, activeScript, onComplete);
                })
                .setNegativeButton("Annulla", null)
                .setNeutralButton("Seleziona tutto", (d, w) -> {
                    for (int i = 0; i < checked.length; i++) checked[i] = true;
                    ((AlertDialog) d).getListView().setItemChecked(w, true);
                });
        builder.show();
    }

    private static String activeScriptName(Context ctx, int script) {
        String[] names = {"Latino", "Cinese", "Giapponese", "Coreano", "Devanagari"};
        return names[Math.max(0, Math.min(script, names.length - 1))];
    }

    /**
     * Starts batch OCR for selected documents using WorkManager chaining.
     */
    private static void startBatchOcr(Activity activity, List<DocInfo> docs, int scriptIndex, Runnable onComplete) {
        if (docs.isEmpty()) return;

        ProgressDialog progress = new ProgressDialog(activity);
        progress.setTitle("OCR Batch in corso");
        progress.setMessage("Elaborazione " + docs.size() + " documenti...");
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(docs.size());
        progress.setProgress(0);
        progress.setCancelable(false);
        progress.show();

        WorkManager workManager = WorkManager.getInstance(activity);
        List<OneTimeWorkRequest> requests = new ArrayList<>();

        for (DocInfo doc : docs) {
            androidx.work.Data inputData = new androidx.work.Data.Builder()
                    .putString(OcrWorker.KEY_DOC_ID, doc.id)
                    .putInt(OcrWorker.KEY_SCRIPT, scriptIndex)
                    .build();
            OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(OcrWorker.class)
                    .setInputData(inputData)
                    .addTag("ocr_" + doc.id)
                    .build();
            requests.add(request);
        }

        // Chain requests to run sequentially
        workManager.beginWith(requests.get(0))
                .then(requests.subList(1, requests.size()))
                .enqueue();

        // Monitor progress using a background executor to block on ListenableFuture
        ExecutorService monitorExecutor = Executors.newSingleThreadExecutor();
        Handler uiHandler = new Handler(Looper.getMainLooper());

        monitorExecutor.execute(() -> {
            try {
                int lastCompleted = 0;
                while (true) {
                    int completed = 0;
                    for (DocInfo doc : docs) {
                        try {
                            ListenableFuture<List<WorkInfo>> future = workManager.getWorkInfosByTag("ocr_" + doc.id);
                            List<WorkInfo> infos = future.get(2, TimeUnit.SECONDS);
                            if (!infos.isEmpty() && infos.get(0).getState().isFinished()) {
                                completed++;
                            }
                        } catch (Exception ignored) {}
                    }

                    final int currentCompleted = completed;
                    uiHandler.post(() -> {
                        if (progress.isShowing()) {
                            progress.setProgress(currentCompleted);
                        }
                    });

                    if (currentCompleted >= docs.size()) {
                        break;
                    }
                    if (currentCompleted == lastCompleted) {
                        Thread.sleep(1000);
                    }
                    lastCompleted = currentCompleted;
                }

                uiHandler.post(() -> {
                    progress.dismiss();
                    Toast.makeText(activity, "OCR Batch completato: " + docs.size() + "/" + docs.size(), Toast.LENGTH_LONG).show();
                    if (onComplete != null) onComplete.run();
                });
            } catch (Exception e) {
                Log.e(TAG, "Batch OCR monitor error", e);
                uiHandler.post(() -> {
                    progress.dismiss();
                    Toast.makeText(activity, "Errore durante OCR batch: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            } finally {
                monitorExecutor.shutdown();
            }
        });
    }

    /**
     * Shows a simple progress dialog for a single document OCR.
     */
    static void showSingleOcrProgress(Activity activity, DocInfo doc, int scriptIndex, Runnable onComplete) {
        ProgressDialog progress = new ProgressDialog(activity);
        progress.setTitle("OCR in corso");
        progress.setMessage(doc.name + " (" + doc.pageCount + " pagine)");
        progress.setIndeterminate(true);
        progress.setCancelable(false);
        progress.show();

        OcrWorker.enqueue(activity, doc.id, scriptIndex);

        ExecutorService monitorExecutor = Executors.newSingleThreadExecutor();
        Handler uiHandler = new Handler(Looper.getMainLooper());

        monitorExecutor.execute(() -> {
            try {
                WorkManager workManager = WorkManager.getInstance(activity);
                while (true) {
                    try {
                        ListenableFuture<List<WorkInfo>> future = workManager.getWorkInfosByTag("ocr_" + doc.id);
                        List<WorkInfo> infos = future.get(2, TimeUnit.SECONDS);
                        if (!infos.isEmpty() && infos.get(0).getState().isFinished()) {
                            WorkInfo info = infos.get(0);
                            uiHandler.post(() -> {
                                progress.dismiss();
                                if (info.getState() == WorkInfo.State.SUCCEEDED) {
                                    Toast.makeText(activity, "OCR completato per " + doc.name, Toast.LENGTH_SHORT).show();
                                } else {
                                    String error = info.getOutputData().getString(OcrWorker.KEY_ERROR);
                                    Toast.makeText(activity, "OCR fallito: " + (error != null ? error : "sconosciuto"), Toast.LENGTH_LONG).show();
                                }
                                if (onComplete != null) onComplete.run();
                            });
                            break;
                        }
                    } catch (Exception ignored) {}
                    Thread.sleep(500);
                }
            } catch (Exception e) {
                Log.e(TAG, "Single OCR monitor error", e);
                uiHandler.post(() -> {
                    progress.dismiss();
                    Toast.makeText(activity, "Errore durante OCR: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            } finally {
                monitorExecutor.shutdown();
            }
        });
    }
}