package it.cartascan.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import androidx.core.content.FileProvider;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** Fixed-origin, explicit user-approved GitHub updates. */
final class CartaUpdate {
    private static final String REPO = "/dona70778-prog/CartaScan";
    private static final String APK_MIME = "application/vnd.android.package-archive";
    private static final String API = "https://api.github.com/repos" + REPO + "/releases/latest";
    private static final String VERSION = "[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}(?:-[A-Za-z0-9]+(?:[.-][A-Za-z0-9]+)*)?";
    private static final Pattern TAG = Pattern.compile("v(" + VERSION + ")");
    private static final Pattern APK = Pattern.compile("CartaScan-v(" + VERSION + ")-([1-9][0-9]{0,9})\\.apk");
    private static final Pattern HASH = Pattern.compile("sha256:[0-9a-f]{64}");
    private static final Pattern BLOB_PATH = Pattern.compile("/github-production-release-asset(?:-[0-9a-z]+)?/[0-9]{1,20}/[0-9a-fA-F-]{36}");
    static final long MAX_APK = 160L * 1024 * 1024;
    private static final int MAX_METADATA = 1024 * 1024;
    private static final AtomicBoolean ACTIVE = new AtomicBoolean();

    private CartaUpdate() {}

    private static String tr(Activity activity, String italian) { return L10n.t(activity, italian); }

    static void show(Activity activity) {
        try {
            PackageInfo installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(),
                PackageManager.GET_SIGNING_CERTIFICATES);
            background(activity, "Controllo della release ufficiale…",
                () -> latest(installed.getLongVersionCode()),
                release -> {
                    if (release == null) {
                        notice(activity, "Non ci sono aggiornamenti disponibili.");
                    } else {
                        new AlertDialog.Builder(activity).setTitle("CartaScan " + release.version)
                            .setMessage(String.format(java.util.Locale.ROOT,
                                tr(activity,"È disponibile un aggiornamento ufficiale (%d MB). Vuoi scaricarlo?"),
                                (release.size + 1048575) / 1048576))
                            .setNegativeButton(tr(activity,"Annulla"), null)
                            .setPositiveButton(tr(activity,"Scarica"), (d, w) -> downloadThenOffer(activity, installed, release))
                            .show();
                    }
                });
        } catch (PackageManager.NameNotFoundException e) {
            notice(activity, "Non riesco a verificare la versione installata.");
        }
    }

    private static final class Release {
        final String version, name;
        final long code, size;
        final URI source;
        final byte[] sha;
        Release(String version, String name, long code, long size, URI source, byte[] sha) {
            this.version = version; this.name = name; this.code = code; this.size = size;
            this.source = source; this.sha = sha;
        }
    }

    private static Release latest(long current) throws Exception {
        HttpsURLConnection c = connect(URI.create(API), "application/vnd.github+json");
        try {
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            int status = c.getResponseCode();
            if (status == 404) return null;
            if (status == 403 || status == 429) throw new Friendly("GitHub ha limitato le richieste. Riprova più tardi.");
            if (status != 200) throw new Friendly("GitHub non è disponibile. Riprova più tardi.");
            byte[] data;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[16384];
                long deadline = SystemClock.elapsedRealtime() + 30000;
                int got;
                while ((got = in.read(buffer)) != -1) {
                    if (out.size() + got > MAX_METADATA || SystemClock.elapsedRealtime() > deadline)
                        throw new IOException("Invalid release metadata");
                    out.write(buffer, 0, got);
                }
                data = out.toByteArray();
            }
            return parseLatest(new JSONObject(new String(data, StandardCharsets.UTF_8)), current);
        } finally {
            c.disconnect();
        }
    }

    private static Release parseLatest(JSONObject release, long current) throws Exception {
        if (release.optBoolean("draft", true) || release.optBoolean("prerelease", true)) return null;
        String tag = release.optString("tag_name", "");
        Matcher taggedVersion = TAG.matcher(tag);
        if (tag.length() > 57 || !taggedVersion.matches())
            throw new Friendly("La release non è nel formato di aggiornamento di CartaScan.");
        String version = taggedVersion.group(1);
        JSONArray assets = release.getJSONArray("assets");
        Release selected = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject a = assets.getJSONObject(i);
            String name = a.optString("name", "");
            long code = assetVersion(name, tag);
            if (code < 0) continue;
            if (selected != null) throw new Friendly("La release contiene più APK; aggiornamento interrotto.");
            long size = a.optLong("size", -1);
            String hash = a.optString("digest", "");
            URI url = URI.create(a.optString("browser_download_url", ""));
            if (!"uploaded".equals(a.optString("state")) || size <= 0 || size > MAX_APK ||
                    !HASH.matcher(hash).matches() || !officialAsset(url, tag, name)) {
                throw new Friendly("Non riesco a verificare i dati dell’APK ufficiale.");
            }
            selected = new Release(version, name, code, size, url, hex(hash.substring(7)));
        }
        if (selected == null) throw new Friendly("L’ultima release non contiene un APK aggiornabile.");
        return selected.code > current ? selected : null;
    }

    static long assetVersion(String name, String tag) {
        if (name.length() > 85 || tag.length() > 57) return -1;
        Matcher file = APK.matcher(name);
        if (!file.matches() || !tag.equals("v" + file.group(1))) return -1;
        long code = Long.parseLong(file.group(2));
        return code <= 2100000000L ? code : -1;
    }

    static boolean officialAsset(URI u, String tag, String filename) {
        if (!safeHttps(u, "github.com") || u.getRawQuery() != null || assetVersion(filename, tag) < 0) return false;
        String prefix = REPO + "/releases/download/";
        String path = u.getRawPath();
        return path != null && path.length() > prefix.length()
            && path.regionMatches(true, 0, REPO, 0, REPO.length())
            && path.substring(REPO.length()).equals("/releases/download/" + tag + "/" + filename);
    }

    static boolean officialBlob(URI url) {
        return (safeHttps(url, "release-assets.githubusercontent.com") || safeHttps(url, "objects.githubusercontent.com"))
            && url.getRawPath() != null && BLOB_PATH.matcher(url.getRawPath()).matches()
            && (url.getRawQuery() == null || url.getRawQuery().length() < 8192);
    }

    private static boolean safeHttps(URI u, String host) {
        return "https".equalsIgnoreCase(u.getScheme()) && host.equalsIgnoreCase(u.getHost())
            && !u.isOpaque() && u.getPort() == -1 && u.getRawUserInfo() == null && u.getRawFragment() == null;
    }

    private static HttpsURLConnection connect(URI u, String accept) throws Exception {
        HttpsURLConnection c = (HttpsURLConnection)u.toURL().openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(12000);
        c.setReadTimeout(18000);
        c.setRequestProperty("Accept", accept);
        c.setRequestProperty("Accept-Encoding", "identity");
        c.setRequestProperty("User-Agent", "CartaScan/Android");
        return c;
    }

    private static void downloadThenOffer(Activity activity, PackageInfo installed, Release release) {
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity).setTitle(tr(activity,"Autorizzazione Android"))
                .setMessage(tr(activity,"Per aggiornare CartaScan, Android deve autorizzare l’installazione da questa app. " +
                    "Dopo l’autorizzazione, torna qui e tocca Aggiorna."))
                .setNegativeButton(tr(activity,"Annulla"), null)
                .setPositiveButton(tr(activity,"Apri impostazioni"), (d, w) -> {
                    try {
                        activity.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + activity.getPackageName())));
                    } catch (ActivityNotFoundException | SecurityException e) {
                        notice(activity, "Non riesco ad aprire le impostazioni di installazione.");
                    }
                }).show();
            return;
        }
        background(activity, "Download e verifica della firma…", () -> download(activity, installed, release),
            file -> new AlertDialog.Builder(activity).setTitle(tr(activity,"Aggiornamento verificato"))
                .setMessage(tr(activity,"Il pacchetto ufficiale è pronto. Android chiederà conferma prima di installarlo."))
                .setNegativeButton(tr(activity,"Non ora"), null)
                .setPositiveButton(tr(activity,"Apri installazione"), (d, w) -> install(activity, file))
                .show());
    }

    private static File download(Activity activity, PackageInfo installed, Release release) throws Exception {
        File dir = new File(activity.getCacheDir(), "cartascan-updates");
        if (!dir.isDirectory() && !dir.mkdir()) throw new IOException("Cache missing");
        File target = new File(dir, release.name);
        if (target.isFile() && target.length() == release.size) {
            try {
                verifyDigest(target, release.sha);
                verifyArchive(activity, target, installed, release);
                return target;
            } catch (Friendly | IOException invalid) {
                if (!target.delete()) throw new IOException("Invalid cache cannot be replaced");
            }
        }
        File part = File.createTempFile("update-", ".apk", dir);
        try {
            copyDownload(release, part);
            verifyArchive(activity, part, installed, release);
            if (target.exists() && !target.delete()) throw new IOException("Cannot replace cache");
            if (!part.renameTo(target)) throw new IOException("Cannot prepare APK");
            File[] old = dir.listFiles((d, n) -> !n.equals(release.name) && APK.matcher(n).matches());
            if (old != null) for (File f : old) f.delete();
            return target;
        } finally {
            part.delete();
        }
    }

    private static void copyDownload(Release release, File part) throws Exception {
        URI next = release.source;
        long deadline = SystemClock.elapsedRealtime() + 5 * 60000;
        for (int hop = 0; hop <= 3; hop++) {
            if (!(hop == 0 ? officialAsset(next, "v" + release.version, release.name) : officialBlob(next)))
                throw new Friendly("GitHub ha indicato un indirizzo di download non riconosciuto.");
            HttpsURLConnection c = connect(next, "application/octet-stream");
            try {
                int status = c.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = c.getHeaderField("Location");
                    if (location == null || location.length() > 10000) throw new IOException("Invalid redirect");
                    next = new URI(location);
                    continue;
                }
                if (status != 200) throw new Friendly("Il download della release non è disponibile.");
                long length = c.getContentLengthLong();
                if (length != -1 && length != release.size) throw new Friendly("Dimensione dell’APK non valida.");
                MessageDigest hash = MessageDigest.getInstance("SHA-256");
                long seen = 0;
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                    byte[] storage = new byte[65536];
                    int got;
                    while ((got = in.read(storage)) != -1) {
                        seen += got;
                        if (seen > release.size || SystemClock.elapsedRealtime() > deadline)
                            throw new Friendly("Download incompleto o troppo grande.");
                        hash.update(storage, 0, got);
                        out.write(storage, 0, got);
                    }
                }
                if (seen != release.size || !MessageDigest.isEqual(release.sha, hash.digest()))
                    throw new Friendly("Il controllo di integrità dell’APK non è riuscito.");
                return;
            } finally {
                c.disconnect();
            }
        }
        throw new Friendly("Troppi reindirizzamenti durante il download.");
    }

    private static void verifyDigest(File file, byte[] expected) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            int got;
            while ((got = in.read(buffer)) != -1) hash.update(buffer, 0, got);
        }
        if (!MessageDigest.isEqual(expected, hash.digest())) throw new Friendly("APK già scaricato non valido.");
    }

    private static void verifyArchive(Activity a, File f, PackageInfo installed, Release release) throws Exception {
        PackageInfo downloaded = a.getPackageManager().getPackageArchiveInfo(f.getPath(),
            PackageManager.GET_SIGNING_CERTIFICATES);
        if (downloaded == null || !a.getPackageName().equals(downloaded.packageName) ||
                downloaded.getLongVersionCode() != release.code ||
                downloaded.getLongVersionCode() <= installed.getLongVersionCode() ||
                !release.version.equals(downloaded.versionName) ||
                installed.signingInfo == null || downloaded.signingInfo == null)
            throw new Friendly("L’APK non corrisponde alla versione ufficiale prevista.");
        Signature[] first = installed.signingInfo.getApkContentsSigners();
        Signature[] second = downloaded.signingInfo.getApkContentsSigners();
        Set<Signature> expected = first == null ? java.util.Collections.emptySet() : new HashSet<>(Arrays.asList(first));
        Set<Signature> actual = second == null ? java.util.Collections.emptySet() : new HashSet<>(Arrays.asList(second));
        if (expected.isEmpty() || !expected.equals(actual))
            throw new Friendly("L’APK non ha la stessa firma dell’app installata.");
    }

    private static void install(Activity a, File file) {
        try {
            if (!a.getPackageManager().canRequestPackageInstalls()) {
                notice(a, "L’autorizzazione di Android non è più attiva. Tocca nuovamente Aggiorna.");
                return;
            }
            Uri apk = FileProvider.getUriForFile(a, a.getPackageName() + ".files", file);
            Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(apk, APK_MIME);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.setClipData(ClipData.newRawUri(tr(a,"Aggiornamento CartaScan"), apk));
            java.util.List<ResolveInfo> system = a.getPackageManager().queryIntentActivities(intent,
                PackageManager.MATCH_DEFAULT_ONLY | PackageManager.MATCH_SYSTEM_ONLY);
            if (system.size() != 1) throw new ActivityNotFoundException();
            ResolveInfo installer = system.get(0);
            if (installer.activityInfo == null || !installer.activityInfo.exported)
                throw new ActivityNotFoundException();
            intent.setComponent(new ComponentName(installer.activityInfo.packageName, installer.activityInfo.name));
            a.startActivity(intent);
        } catch (ActivityNotFoundException | IllegalArgumentException | SecurityException e) {
            notice(a, "Android non ha aperto il programma di installazione.");
        }
    }

    private interface Work<T> { T run() throws Exception; }
    private interface Done<T> { void accept(T value); }
    private static final class Friendly extends Exception {
        Friendly(String message) { super(message); }
    }
    private static <T> void background(Activity a, String status, Work<T> work, Done<T> done) {
        if (!ACTIVE.compareAndSet(false, true)) return;
        ProgressDialog wait = ProgressDialog.show(a, tr(a,"Aggiornamento CartaScan"), tr(a,status), true, false);
        new Thread(() -> {
            T result = null;
            String error = null;
            try { result = work.run(); }
            catch (Friendly e) { error = e.getMessage(); }
            catch (Exception e) { error = "Aggiornamento non riuscito. Controlla la rete e riprova."; }
            T value = result;
            String message = error;
            a.runOnUiThread(() -> {
                ACTIVE.set(false);
                boolean visible = wait.getWindow() != null && wait.getWindow().getDecorView().getWindowVisibility() == android.view.View.VISIBLE;
                if (wait.isShowing()) wait.dismiss();
                if (a.isFinishing() || a.isDestroyed() || !visible) return;
                if (message == null) done.accept(value); else notice(a, message);
            });
        }, "CartaScan-OTA").start();
    }
    private static void notice(Activity a, String s) {
        if (!a.isFinishing() && !a.isDestroyed())
            new AlertDialog.Builder(a).setTitle(tr(a,"Aggiornamenti")).setMessage(tr(a,s)).setPositiveButton("OK", null).show();
    }
    private static byte[] hex(String src) {
        byte[] out = new byte[src.length()/2];
        for (int i=0;i<out.length;i++) out[i]=(byte)Integer.parseInt(src.substring(i*2,i*2+2),16);
        return out;
    }
}
