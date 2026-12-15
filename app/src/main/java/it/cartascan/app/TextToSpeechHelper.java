package it.cartascan.app;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Helper for device TextToSpeech engine integration.
 * Lazy initialization, offline-only, with proper lifecycle management.
 * No network, no custom models - uses system TTS engine.
 */
public final class TextToSpeechHelper {

    private static final String TAG = "TextToSpeechHelper";
    private static final String UTTERANCE_ID = "cartascan_tts";

    private TextToSpeechHelper() {}

    /**
     * Callback for TTS initialization and speech events.
     */
    public interface Listener {
        void onReady();
        void onError(String message);
        void onStart();
        void onDone();
    }

    /**
     * Manages a TTS instance with lazy initialization.
     */
    public static final class TtsManager {
        private final Context context;
        private TextToSpeech tts;
        private Listener listener;
        private Locale currentLocale;
        private boolean initializing;
        private final ExecutorService initExecutor = Executors.newSingleThreadExecutor();

        public TtsManager(Context context) {
            this.context = context.getApplicationContext();
        }

        /**
         * Initializes TTS lazily. Calls listener.onReady() when ready.
         */
        public void init(Listener listener) {
            this.listener = listener;
            if (tts != null) {
                if (listener != null) listener.onReady();
                return;
            }
            if (initializing) return;
            initializing = true;

            initExecutor.execute(() -> {
                try {
                    tts = new TextToSpeech(context, status -> {
                        initializing = false;
                        if (status == TextToSpeech.SUCCESS) {
                            // Set default locale to system locale
                            currentLocale = Locale.getDefault();
                            int result = tts.setLanguage(currentLocale);
                            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                                Log.w(TAG, "Default locale not supported, trying US English");
                                currentLocale = Locale.US;
                                tts.setLanguage(currentLocale);
                            }
                            if (listener != null) listener.onReady();
                        } else {
                            Log.e(TAG, "TTS initialization failed: " + status);
                            tts = null;
                            if (listener != null) listener.onError("Motore TTS non disponibile");
                        }
                    }, "com.google.android.tts"); // Prefer Google TTS if available
                } catch (Exception e) {
                    initializing = false;
                    Log.e(TAG, "TTS init exception", e);
                    if (listener != null) listener.onError("Errore inizializzazione TTS: " + e.getMessage());
                }
            });
        }

        /**
         * Speaks the given text. Queues if already speaking.
         */
        public void speak(String text) {
            if (text == null || text.trim().isEmpty()) return;
            if (tts == null) {
                init(new Listener() {
                    @Override public void onReady() { speak(text); }
                    @Override public void onError(String msg) { if (listener != null) listener.onError(msg); }
                    @Override public void onStart() {}
                    @Override public void onDone() {}
                });
                return;
            }

            // Stop any current speech
            tts.stop();

            // Set utterance listener for callbacks
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String utteranceId) {
                    if (UTTERANCE_ID.equals(utteranceId) && listener != null) listener.onStart();
                }
                @Override public void onDone(String utteranceId) {
                    if (UTTERANCE_ID.equals(utteranceId) && listener != null) listener.onDone();
                }
                @Override public void onError(String utteranceId) {
                    if (UTTERANCE_ID.equals(utteranceId) && listener != null) listener.onError("Errore durante la lettura");
                }
            });

            // Speak with utterance ID for tracking
            android.os.Bundle params = new android.os.Bundle();
            params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, UTTERANCE_ID);
            int result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, UTTERANCE_ID);
            if (result != TextToSpeech.SUCCESS) {
                Log.w(TAG, "TTS speak failed: " + result);
                if (listener != null) listener.onError("Impossibile avviare la lettura");
            }
        }

        /**
         * Stops current speech immediately.
         */
        public void stop() {
            if (tts != null) {
                tts.stop();
            }
        }

        /**
         * Checks if TTS is currently speaking.
         */
        public boolean isSpeaking() {
            return tts != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP
                    ? tts.isSpeaking()
                    : false; // Best effort on older APIs
        }

        /**
         * Sets the language for TTS.
         * @param locale Locale to use (e.g., Locale.ITALIAN, Locale.ENGLISH)
         * @return true if language is supported
         */
        public boolean setLanguage(Locale locale) {
            if (tts == null) {
                currentLocale = locale;
                return true; // Will apply on init
            }
            int result = tts.setLanguage(locale);
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                return false;
            }
            currentLocale = locale;
            return true;
        }

        /**
         * Gets available system TTS languages.
         */
        public List<Locale> getAvailableLanguages() {
            List<Locale> locales = new ArrayList<>();
            if (tts == null) {
                // Return common locales as fallback
                locales.add(Locale.ITALIAN);
                locales.add(Locale.ENGLISH);
                locales.add(Locale.FRENCH);
                locales.add(Locale.GERMAN);
                locales.add(new Locale("es"));
                return locales;
            }

            // Check common locales
            Locale[] candidates = {
                Locale.ITALIAN, Locale.ENGLISH, Locale.FRENCH, Locale.GERMAN,
                new Locale("es"), Locale.CHINESE, Locale.JAPANESE, Locale.KOREAN,
                new Locale("pt", "BR"), new Locale("ru"), new Locale("ar"),
                new Locale("hi"), new Locale("nl"), new Locale("pl"),
                new Locale("tr"), new Locale("sv"), new Locale("da"),
                new Locale("no"), new Locale("fi"), new Locale("cs"),
                new Locale("hu"), new Locale("ro"), new Locale("el")
            };

            for (Locale loc : candidates) {
                if (tts.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) {
                    locales.add(loc);
                }
            }
            return locales;
        }

        /**
         * Gets the display name for a locale in the current UI language.
         */
        public String getLanguageDisplayName(Locale locale) {
            return locale.getDisplayName(locale); // Native name
        }

        /**
         * Releases TTS resources. Call in onDestroy/onStop.
         */
        public void shutdown() {
            initExecutor.shutdown();
            if (tts != null) {
                tts.stop();
                tts.shutdown();
                tts = null;
            }
            listener = null;
        }
    }

    /**
     * Shows a language picker dialog for TTS voice selection.
     */
    public static void showLanguagePicker(Activity activity, TtsManager ttsManager, Runnable onLanguageSelected) {
        List<Locale> languages = ttsManager.getAvailableLanguages();
        String[] items = new String[languages.size()];
        for (int i = 0; i < languages.size(); i++) {
            Locale loc = languages.get(i);
            items[i] = loc.getDisplayName(loc) + " (" + loc.getLanguage() + ")";
        }

        int selectedIndex = 0;
        if (ttsManager.currentLocale != null) {
            for (int i = 0; i < languages.size(); i++) {
                if (languages.get(i).equals(ttsManager.currentLocale)) {
                    selectedIndex = i;
                    break;
                }
            }
        }

        new android.app.AlertDialog.Builder(activity)
                .setTitle("Voce TTS / Lingua")
                .setSingleChoiceItems(items, selectedIndex, (dialog, which) -> {
                    Locale selected = languages.get(which);
                    if (ttsManager.setLanguage(selected)) {
                        dialog.dismiss();
                        if (onLanguageSelected != null) onLanguageSelected.run();
                    }
                })
                .setNegativeButton("Annulla", null)
                .show();
    }
}