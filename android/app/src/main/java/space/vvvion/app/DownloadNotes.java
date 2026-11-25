package space.vvvion.app;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;

/** Progress / result notifications for downloads (channel "downloads"). Silent no-ops while notifications are not allowed. */
final class DownloadNotes {
    private DownloadNotes() {}
    static final int BASE = 3100;
    static final String ACT_CANCEL = "space.vvvion.app.DL_CANCEL";

    private static Notification.Builder builder(Context c) {
        AppNotifier.ensureChannels(c);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, AppNotifier.CH_DOWNLOADS) : new Notification.Builder(c);
        return b.setColor(Color.parseColor("#c4b5e8")).setShowWhen(false);
    }

    private static PendingIntent openApp(Context c, int code) {
        Intent i = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void progress(Context c, int id, String name, long done, long total) {
        try {
            if (!AppNotifier.canNotify(c)) return;
            int pct = DownloadPolicy.percent(done, total);
            Notification.Builder b = builder(c).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(name)
                .setContentText(pct >= 0 ? pct + "% · " + size(done) + " из " + size(total) : size(done))
                .setProgress(100, Math.max(0, pct), pct < 0).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openApp(c, 3000));
            Intent cancel = new Intent(c, DownloadActions.class).setAction(ACT_CANCEL).putExtra("id", id);
            b.addAction(new Notification.Action.Builder(null, "Отмена", PendingIntent.getBroadcast(c, id, cancel, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
            c.getSystemService(NotificationManager.class).notify("dl", BASE + id, b.build());
        } catch (Exception ignored) {}
    }

    static void done(Context c, int id, String name, String mime, Uri uri) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (!AppNotifier.canNotify(c)) { nm.cancel("dl", BASE + id); return; }
            PendingIntent pi = uri != null
                ? PendingIntent.getActivity(c, BASE + id, new Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)
                : PendingIntent.getActivity(c, BASE + id, new Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder b = builder(c).setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle(name)
                .setContentText(mime != null && (mime.startsWith("image/") || mime.startsWith("video/")) ? "Сохранено в Галерею · нажмите, чтобы открыть" : "Загрузка завершена · нажмите, чтобы открыть")
                .setContentIntent(pi).setAutoCancel(true).setOngoing(false).setProgress(0, 0, false);
            if (uri != null) {   // 3.0.8: share the saved file straight from the notification
                Intent send = new Intent(Intent.ACTION_SEND).setType(mime == null || mime.isEmpty() ? "*/*" : mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent ch = Intent.createChooser(send, "Поделиться").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                b.addAction(new Notification.Action.Builder(null, "Поделиться", PendingIntent.getActivity(c, BASE + 500 + id, ch, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
            }
            nm.notify("dl", BASE + id, b.build());
        } catch (Exception ignored) {}
    }

    static void failed(Context c, int id, String name, String why) {
        try {
            NotificationManager nm = c.getSystemService(NotificationManager.class);
            if (!AppNotifier.canNotify(c)) { nm.cancel("dl", BASE + id); return; }
            Notification.Builder b = builder(c).setSmallIcon(android.R.drawable.stat_notify_error).setContentTitle(name)
                .setContentText(why).setStyle(new Notification.BigTextStyle().bigText(why)).setContentIntent(openApp(c, 3000)).setAutoCancel(true).setOngoing(false).setProgress(0, 0, false);
            nm.notify("dl", BASE + id, b.build());
        } catch (Exception ignored) {}
    }

    static void clear(Context c, int id) { try { c.getSystemService(NotificationManager.class).cancel("dl", BASE + id); } catch (Exception ignored) {} }

    static String size(long b) {
        if (b < 1024) return b + " Б";
        double v = b / 1024.0; String[] u = {"КБ", "МБ", "ГБ", "ТБ"}; int i = 0;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        return String.format(java.util.Locale.forLanguageTag("ru"), v >= 100 || i == 0 ? "%.0f %s" : "%.1f %s", v, u[i]);
    }
}
