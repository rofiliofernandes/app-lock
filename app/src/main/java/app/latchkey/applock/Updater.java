package app.latchkey.applock;

import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Build;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Installs newer versions from this app's GitHub releases.
 * Android itself refuses an update that is not signed with the same key or is not newer.
 */
final class Updater {
    static final int UP_TO_DATE = 0, INSTALLING = 1, NEEDS_PERMISSION = 2, NOTHING_PUBLISHED = 3, FAILED = 4;
    private static final long MAX_BYTES = 100L * 1024 * 1024;
    private static final AtomicBoolean BUSY = new AtomicBoolean();

    private Updater() {}

    /** Checks every six hours or so, whenever there is a connection. */
    static void schedule(Context c) {
        JobScheduler jobs = c.getSystemService(JobScheduler.class);
        for (JobInfo j : jobs.getAllPendingJobs()) if (j.getId() == 1) return;
        jobs.schedule(new JobInfo.Builder(1, new ComponentName(c, UpdateJob.class))
                .setPeriodic(6 * 3600_000L)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build());
    }

    static boolean allowed(Context c) { return c.getPackageManager().canRequestPackageInstalls(); }

    /**
     * Looks for a newer version and starts installing it. Not for the main thread.
     * @param asked true when the person tapped to check, so Android's own question may open right away
     */
    static int run(Context c, boolean asked) {
        if (!BUSY.compareAndSet(false, true)) return INSTALLING;
        try {
            HttpURLConnection http = open("https://api.github.com/repos/"
                    + c.getString(R.string.update_repo) + "/releases/latest");
            http.setRequestProperty("Accept", "application/vnd.github+json");
            JSONObject release;
            try {
                if (http.getResponseCode() == 404) return NOTHING_PUBLISHED;
                if (http.getResponseCode() != 200) return FAILED;
                release = new JSONObject(readText(http.getInputStream()));
            } finally {
                http.disconnect();
            }
            int installed = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
            if (Release.code(release.optString("tag_name")) <= installed) return UP_TO_DATE;
            JSONArray files = release.getJSONArray("assets");
            for (int i = 0; i < files.length(); i++) {
                JSONObject f = files.getJSONObject(i);
                if (!f.getString("name").endsWith(".apk")) continue;
                if (!allowed(c)) return NEEDS_PERMISSION;
                install(c, f.getString("browser_download_url"), asked);
                return INSTALLING;
            }
            return UP_TO_DATE; // the release is still being put together
        } catch (IOException | JSONException | PackageManager.NameNotFoundException | RuntimeException e) {
            android.util.Log.w("AppLock", "Update check failed", e);
            return FAILED;
        } finally {
            BUSY.set(false);
        }
    }

    private static void install(Context c, String url, boolean asked) throws IOException {
        PackageInstaller installer = c.getPackageManager().getPackageInstaller();
        for (PackageInstaller.SessionInfo old : installer.getMySessions()) {
            try { installer.abandonSession(old.getSessionId()); } catch (RuntimeException ignored) { }
        }
        PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        p.setAppPackageName(c.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(2); // USER_ACTION_NOT_REQUIRED
        int id = installer.createSession(p);
        PackageInstaller.Session session = installer.openSession(id);
        boolean committed = false;
        try {
            HttpURLConnection http = open(url);
            try (InputStream in = http.getInputStream(); OutputStream out = session.openWrite("app", 0, -1)) {
                byte[] buf = new byte[65536];
                long total = 0;
                for (int n; (n = in.read(buf)) > 0; ) {
                    if ((total += n) > MAX_BYTES) throw new IOException("Update is too large");
                    out.write(buf, 0, n);
                }
                long expected = http.getContentLength();
                if (expected > 0 && expected != total) throw new IOException("Download was cut short");
                session.fsync(out);
            } finally {
                http.disconnect();
            }
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= 1 << 25; // FLAG_MUTABLE: Android adds the result
            Intent result = new Intent(c, UpdateReceiver.class).putExtra(UpdateReceiver.EXTRA_ASKED, asked);
            session.commit(PendingIntent.getBroadcast(c, 0, result, flags).getIntentSender());
            committed = true;
        } finally {
            if (!committed) session.abandon();
            session.close();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        if (!url.startsWith("https://")) throw new IOException("Not a secure address");
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15_000);
        h.setReadTimeout(30_000);
        h.setRequestProperty("User-Agent", "AppLock");
        return h;
    }

    private static String readText(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) {
            out.write(buf, 0, n);
            if (out.size() > 2_000_000) throw new IOException("Unexpected reply");
        }
        return out.toString("UTF-8");
    }
}
