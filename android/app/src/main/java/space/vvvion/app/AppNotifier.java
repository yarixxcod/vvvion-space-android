package space.vvvion.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.graphics.Color;

/** Notification channels + "show a notification that opens vvvion.space/<url>" (used by the JS bridge and by FCM). */
final class AppNotifier {
    static final String CH_MESSAGES = "messages", CH_AI = "ai", CH_SUBS = "subs", CH_PLAYER = "player", CH_DOWNLOADS = "downloads",
        CH_MONEY = "money", CH_CALENDAR = "calendar", CH_SECURITY = "security", CH_SYSTEM = "system", CH_BADGE = "badge";
    private AppNotifier() {}

    static void ensureChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(channel(c, CH_MESSAGES, R.string.ch_messages, NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(channel(c, CH_AI, R.string.ch_ai, NotificationManager.IMPORTANCE_DEFAULT));
        nm.createNotificationChannel(channel(c, CH_SUBS, R.string.ch_subs, NotificationManager.IMPORTANCE_DEFAULT));
        NotificationChannel calendar = channel(c, CH_CALENDAR, R.string.ch_calendar, NotificationManager.IMPORTANCE_HIGH);
        calendar.setDescription(c.getString(R.string.ch_calendar_description));
        nm.createNotificationChannel(calendar);
        NotificationChannel p = channel(c, CH_PLAYER, R.string.ch_player, NotificationManager.IMPORTANCE_LOW);
        p.setShowBadge(false);
        nm.createNotificationChannel(p);
        nm.createNotificationChannel(channel(c, CH_MONEY, R.string.ch_money, NotificationManager.IMPORTANCE_DEFAULT));
        nm.createNotificationChannel(channel(c, CH_SECURITY, R.string.ch_security, NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(channel(c, CH_SYSTEM, R.string.ch_system, NotificationManager.IMPORTANCE_LOW));
        NotificationChannel bg = channel(c, CH_BADGE, R.string.ch_badge, NotificationManager.IMPORTANCE_LOW);
        bg.setShowBadge(true); bg.setSound(null, null); bg.enableVibration(false); bg.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        nm.createNotificationChannel(bg);
        NotificationChannel d = channel(c, CH_DOWNLOADS, R.string.ch_downloads, NotificationManager.IMPORTANCE_LOW);
        d.setShowBadge(false);
        nm.createNotificationChannel(d);
    }

    @androidx.annotation.RequiresApi(26)
    private static NotificationChannel channel(Context c, String id, int name, int importance) {
        NotificationChannel ch = new NotificationChannel(id, c.getString(name), importance);
        ch.setLightColor(Color.parseColor("#c4b5e8"));
        int description = describe(id);
        if (description != 0) ch.setDescription(c.getString(description));
        return ch;
    }

    private static int describe(String id) {
        switch (id) {
            case CH_AI: return R.string.ch_ai_description;
            case CH_MESSAGES: return R.string.ch_messages_description;
            case CH_SYSTEM: return R.string.ch_system_description;
            case CH_MONEY: return R.string.ch_money_description;
            case CH_SECURITY: return R.string.ch_security_description;
            default: return 0;
        }
    }

    static String normalizeChannel(String ch) { return NotifySpec.normalizeChannel(ch); }

    static boolean canNotify(Context c) {
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        return nm != null && nm.areNotificationsEnabled();
    }

    static final int ACCENT = Color.parseColor("#c4b5e8");
    private static final int ID_CHILD = 2001, ID_SUMMARY = 2003;

    /** Legacy entry (bridge/FCM payloads without the 3.0.5 fields). @return true if the notification was posted. */
    static boolean show(Context c, String id, String channel, String title, String body, String url, boolean onlyWhenBackground) {
        NotifySpec s = new NotifySpec();
        s.id = id == null ? "" : id; s.channel = channel == null ? "messages" : channel; s.title = title == null ? "" : title;
        s.body = body == null ? "" : body; s.url = url == null ? "" : url; s.onlyWhenBackground = onlyWhenBackground;
        return show(c, s.normalize());
    }

    /** @return true if the notification was posted. */
    static boolean show(Context c, NotifySpec s) {
        if (displayTitle(c, s).isEmpty() || (s.title.isEmpty() && s.model.isEmpty())) return false;
        if (s.onlyWhenBackground && MainActivity.isForeground()) return false;
        if (!canNotify(c)) return false;
        if (!PushDedupe.INSTANCE.shouldShow(PushDedupe.key(s.id, s.title, s.body + "\u0002" + s.preview, s.url), System.currentTimeMillis())) { Diag.count("pushDuplicate"); return false; }
        ensureChannels(c);
        if (s.id.isEmpty()) s.id = String.valueOf(System.nanoTime());
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return false;
        try {
            nm.notify("vv:" + s.id, ID_CHILD, build(c, s, null, false));
            updateSummary(c, nm, s);
            Diag.count("pushShown");
        } catch (Exception e) { return false; }
        if (NotifySpec.iconAllowed(s.icon)) NotifyIcon.loadAsync(s.icon, bmp -> {
            if (bmp == null) return;
            try {   // only replace what is still on screen (never bring back a notification the user swiped away)
                if (!isActive(nm, "vv:" + s.id)) return;
                nm.notify("vv:" + s.id, ID_CHILD, build(c, s, bmp, true));
            } catch (Exception ignored) {}
        });
        return true;
    }

    private static Notification.Builder builder(Context c, String channel) {
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channel) : new Notification.Builder(c);
    }

    private static Intent openIntent(Context c, String url) {
        Uri target = MainActivity.safeUrl(url == null || url.isEmpty() ? null : Uri.parse(url));
        return new Intent(Intent.ACTION_VIEW, target).setClass(c, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    private static PendingIntent open(Context c, String key, String url) {
        return PendingIntent.getActivity(c, key.hashCode(), openIntent(c, url), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Action action(Context c, String title, PendingIntent pi) {
        return new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(c, R.drawable.ic_stat_logo), title, pi).build();
    }

    static Notification build(Context c, NotifySpec s, android.graphics.Bitmap avatar, boolean quiet) {
        String title = displayTitle(c, s), text = displayText(c, s, false), big = displayText(c, s, true);
        Notification.Builder b = builder(c, s.channel);
        b.setSmallIcon(R.drawable.ic_stat_logo).setColor(ACCENT)
            .setLargeIcon(avatar != null ? avatar : NotifyIcon.logo(c))
            .setContentTitle(title).setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(big).setBigContentTitle(title))
            .setContentIntent(open(c, s.id + "|o", s.url)).setAutoCancel(true)
            .setWhen(s.whenMs > 0 ? s.whenMs : System.currentTimeMillis()).setShowWhen(true)
            .setGroup(s.groupKey()).setOnlyAlertOnce(quiet)
            .setCategory((CH_SUBS.equals(s.channel) || CH_CALENDAR.equals(s.channel)) ? Notification.CATEGORY_REMINDER
                : (CH_MONEY.equals(s.channel) || CH_SECURITY.equals(s.channel) || CH_SYSTEM.equals(s.channel)) ? Notification.CATEGORY_STATUS : Notification.CATEGORY_MESSAGE)
            .setVisibility(Notification.VISIBILITY_PRIVATE);
        if (!s.subText().isEmpty()) b.setSubText(s.subText());
        // lock screen: no answer / message text, only the fact
        Notification.Builder pub = builder(c, s.channel).setSmallIcon(R.drawable.ic_stat_logo).setColor(ACCENT)
            .setContentTitle(c.getString(R.string.app_name)).setContentText(publicText(c, s)).setWhen(s.whenMs > 0 ? s.whenMs : System.currentTimeMillis());
        b.setPublicVersion(pub.build());
        // buttons: Open (exact chat), Copy (only when there is real text), then the site's own (max 3 in total)
        int n = 0;
        if (!s.url.isEmpty() || "ai_ready".equals(s.kind) || "ai_fail".equals(s.kind) || "message".equals(s.kind)) { b.addAction(action(c, c.getString(R.string.notify_open), open(c, s.id + "|a0", s.url))); n++; }
        String copy = s.copyText();
        if (!copy.isEmpty() && n < 3) {
            Intent i = new Intent(NotifyActionReceiver.ACTION_COPY).setClass(c, NotifyActionReceiver.class).putExtra("text", copy);
            b.addAction(action(c, c.getString(R.string.notify_copy), PendingIntent.getBroadcast(c, (s.id + "|copy").hashCode(), i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))); n++;
        }
        for (int k = 0; k < s.actions.size() && n < 3; k++, n++) b.addAction(action(c, s.actions.get(k)[0], open(c, s.id + "|x" + k, s.actions.get(k)[1])));
        if (Build.VERSION.SDK_INT < 26) b.setPriority(CH_MESSAGES.equals(s.channel) || CH_SECURITY.equals(s.channel) || CH_CALENDAR.equals(s.channel) ? Notification.PRIORITY_HIGH : Notification.PRIORITY_DEFAULT);
        return b.build();
    }

    private static String publicText(Context c, NotifySpec s) {
        return c.getString("ai_ready".equals(s.kind) ? R.string.notify_ready
            : "ai_fail".equals(s.kind) ? R.string.notify_reply_failed
            : "message".equals(s.kind) ? R.string.notify_new_message : R.string.notify_new);
    }

    private static String displayTitle(Context c, NotifySpec s) {
        if (!"ai_ready".equals(s.kind)) return s.title;
        String who = s.model.isEmpty() ? s.title : s.model;
        if (s.model.isEmpty() && who.toLowerCase(java.util.Locale.ROOT).startsWith(NotifySpec.GENERIC_READY)) {
            who = who.substring(NotifySpec.GENERIC_READY.length()).replaceFirst("^\\s*·?\\s*", "");
        }
        return who.isEmpty() ? c.getString(R.string.notify_ready)
            : NotifySpec.clip(c.getString(R.string.notify_ready_from, who), NotifySpec.MAX_TITLE);
    }

    private static String displayText(Context c, NotifySpec s, boolean big) {
        if ("ai_ready".equals(s.kind)) {
            if (s.preview.isEmpty() && s.genericBody()) return c.getString(R.string.notify_read_reply);
        } else if ("ai_fail".equals(s.kind) && s.body.isEmpty() && (!big || s.preview.isEmpty())) {
            return c.getString(R.string.notify_try_another);
        }
        return big ? s.displayBig() : s.displayText();
    }

    private static boolean isActive(NotificationManager nm, String tag) {
        for (android.service.notification.StatusBarNotification sbn : nm.getActiveNotifications()) if (tag.equals(sbn.getTag()) && sbn.getId() == ID_CHILD) return true;
        return false;
    }

    /** From the 2nd notification of a channel on: one expandable group with a localized count and the latest lines (the system shows it only for 2+ children). */
    private static void updateSummary(Context c, NotificationManager nm, NotifySpec s) {
        try {
            String group = s.groupKey(), self = "vv:" + s.id;
            java.util.ArrayList<String> lines = new java.util.ArrayList<>();
            lines.add(displayTitle(c, s) + ": " + displayText(c, s, false));
            for (android.service.notification.StatusBarNotification sbn : nm.getActiveNotifications()) {
                Notification n = sbn.getNotification();
                if (sbn.getId() != ID_CHILD || self.equals(sbn.getTag()) || n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || !group.equals(n.getGroup())) continue;
                CharSequence t = n.extras.getCharSequence(Notification.EXTRA_TITLE), x = n.extras.getCharSequence(Notification.EXTRA_TEXT);
                lines.add((t == null ? "" : t) + (x == null ? "" : ": " + x));
            }
            if (lines.size() < 2) return;
            Notification.InboxStyle st = new Notification.InboxStyle();
            for (int i = 0; i < lines.size() && i < 6; i++) st.addLine(NotifySpec.clip(lines.get(i), 120));
            String name = c.getString(channelName(s.channel)), cnt = c.getResources().getQuantityString(R.plurals.notify_count, lines.size(), lines.size());
            st.setBigContentTitle(name).setSummaryText(cnt);
            Notification.Builder b = builder(c, s.channel).setSmallIcon(R.drawable.ic_stat_logo).setColor(ACCENT).setLargeIcon(NotifyIcon.logo(c))
                .setContentTitle(name).setContentText(cnt).setStyle(st).setGroup(group).setGroupSummary(true).setAutoCancel(true)
                .setContentIntent(open(c, group + "|sum", MainActivity.HOME)).setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(true).setWhen(System.currentTimeMillis());
            if (Build.VERSION.SDK_INT >= 26) b.setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN);
            b.setPublicVersion(builder(c, s.channel).setSmallIcon(R.drawable.ic_stat_logo).setColor(ACCENT).setContentTitle(c.getString(R.string.app_name)).setContentText(cnt).build());
            nm.notify("vv:sum:" + s.channel, ID_SUMMARY, b.build());
        } catch (Exception ignored) {}
    }

    static int channelName(String ch) {
        return CH_CALENDAR.equals(ch) ? R.string.ch_calendar : CH_AI.equals(ch) ? R.string.ch_ai : CH_SUBS.equals(ch) ? R.string.ch_subs : CH_PLAYER.equals(ch) ? R.string.ch_player : CH_MONEY.equals(ch) ? R.string.ch_money
            : CH_SECURITY.equals(ch) ? R.string.ch_security : CH_SYSTEM.equals(ch) ? R.string.ch_system : R.string.ch_messages;
    }

    private static int lastBadge = -1;

    /** Launcher badges on Android are notification-driven: one silent LOW notification carrying setNumber(n). n <= 0 removes it. */
    static boolean badge(Context c, int n) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return false;
        n = Math.max(0, Math.min(n, 999));
        if (n == 0) { nm.cancel("vv:badge", 2002); lastBadge = 0; return true; }
        if (!canNotify(c)) return false;
        if (n == lastBadge) return true;
        ensureChannels(c);
        Intent open = new Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.HOME)).setClass(c, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 2002, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CH_BADGE) : new Notification.Builder(c);
        b.setSmallIcon(R.drawable.ic_stat_logo).setColor(ACCENT)
            .setContentTitle(c.getString(R.string.app_name)).setContentText(c.getString(R.string.badge_text, n))
            .setNumber(n).setContentIntent(pi).setAutoCancel(true).setShowWhen(false).setOnlyAlertOnce(true).setLocalOnly(true)
            .setCategory(Notification.CATEGORY_STATUS).setVisibility(Notification.VISIBILITY_SECRET);
        if (Build.VERSION.SDK_INT >= 26) b.setBadgeIconType(Notification.BADGE_ICON_SMALL);
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_LOW);
        try { nm.notify("vv:badge", 2002, b.build()); lastBadge = n; return true; } catch (Exception e) { return false; }
    }

    static void cancel(Context c, String id) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null && id != null) nm.cancel("vv:" + id, ID_CHILD);
    }

    static String clip(String s, int n) { return s.length() <= n ? s : s.substring(0, n - 1) + "…"; }
}

