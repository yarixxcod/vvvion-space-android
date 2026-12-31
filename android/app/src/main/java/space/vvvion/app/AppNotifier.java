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
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.SystemClock;
import java.util.concurrent.atomic.AtomicLong;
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
        for (String kind : NotifySound.KINDS) NotifySound.ensure(c, nm, kind, channelName(kind), describe(kind));
        NotificationChannel p = channel(c, CH_PLAYER, R.string.ch_player, NotificationManager.IMPORTANCE_LOW);
        p.setShowBadge(false);
        nm.createNotificationChannel(p);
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
            case CH_CALENDAR: return R.string.ch_calendar_description;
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
    private static final Object POSTS = new Object();
    /** Only messages of the very same moment share one sound. */
    private static final long BURST_MS = 1_200;
    private static final java.util.HashMap<String, Long> HEARD = new java.util.HashMap<>();
    private static final AtomicLong REVISION = new AtomicLong();
    private static final String EXTRA_REVISION = "space.vvvion.app.notice_revision";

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
        ensureChannels(c);
        String requestedId = s.id;
        if (s.id.isEmpty()) s.id = String.valueOf(System.nanoTime());
        String tag = "vv:" + s.id;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return false;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = nm.getNotificationChannel(NotifySound.wire(c, s.channel));
            if (channel == null || channel.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        }
        final long revision = REVISION.incrementAndGet();
        synchronized (POSTS) {
            String key = PushDedupe.key(requestedId, s.title, s.body + "\u0002" + s.preview, s.url);
            long now = SystemClock.elapsedRealtime();
            if (!s.marked && PushDedupe.INSTANCE.isDuplicate(key, now)) { Diag.count("pushDuplicate"); return false; }
            try {
                // A reminder repeats quietly, and several messages of one chat in a row sound once.
                Long heard = HEARD.get(tag);
                boolean quiet = activeChild(nm, tag) != null && (CH_CALENDAR.equals(s.channel) || heard != null && now - heard < BURST_MS);
                nm.notify(tag, ID_CHILD, build(c, s, null, quiet, revision));
                if (!quiet) { if (HEARD.size() > 200) HEARD.clear(); HEARD.put(tag, now); }
                PushDedupe.INSTANCE.remember(key, now);
                updateSummary(c, nm, s);
                Diag.count("pushShown");
            } catch (RuntimeException e) { return false; }
        }
        if (NotifySpec.iconAllowed(s.icon)) NotifyIcon.loadAsync(s.icon, bmp -> {
            if (bmp == null) return;
            synchronized (POSTS) {
                try {
                    Notification active = activeChild(nm, tag);
                    // Never resurrect a dismissed notice or overwrite a newer message in the same conversation.
                    if (active == null || active.extras.getLong(EXTRA_REVISION, -1L) != revision) return;
                    nm.notify(tag, ID_CHILD, build(c, s, bmp, true, revision));
                } catch (RuntimeException ignored) {}
            }
        });
        return true;
    }

    /** After an answer from the shade: the same notification, quietly, with the answer under the message. An empty answer only stops the spinner. */
    static void replied(Context c, NotifySpec s, String mine, String status) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        String tag = "vv:" + s.id;
        long revision = REVISION.incrementAndGet();
        synchronized (POSTS) {
            try {
                nm.notify(tag, ID_CHILD, build(c, s, null, true, revision, mine, status));
            } catch (RuntimeException e) { nm.cancel(tag, ID_CHILD); }
        }
    }

    private static Notification.Builder builder(Context c, String channel) {
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, NotifySound.wire(c, channel)) : new Notification.Builder(c);
    }

    private static Intent openIntent(Context c, String url) {
        Uri target = MainActivity.safeUrl(url == null || url.isEmpty() ? null : Uri.parse(url));
        return new Intent(Intent.ACTION_VIEW, target).setClass(c, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    private static PendingIntent open(Context c, String key, String url) {
        return PendingIntent.getActivity(c, key.hashCode(), openIntent(c, url), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static Notification.Action action(Context c, int icon, String title, PendingIntent pi) {
        return new Notification.Action.Builder(Icon.createWithResource(c, icon), title, pi).build();
    }

    private static int tint(String channel) {
        switch (channel) {
            case CH_MESSAGES: return Color.rgb(112, 193, 208);
            case CH_CALENDAR: return Color.rgb(113, 195, 161);
            case CH_SECURITY: return Color.rgb(228, 160, 111);
            case CH_MONEY: return Color.rgb(211, 184, 120);
            default: return ACCENT;
        }
    }

    private static String category(NotifySpec s) {
        switch (s.channel) {
            case CH_CALENDAR: return Notification.CATEGORY_EVENT;
            case CH_SUBS: return Notification.CATEGORY_REMINDER;
            case CH_MESSAGES: return Notification.CATEGORY_MESSAGE;
            case CH_SECURITY: return Notification.CATEGORY_STATUS;
            case CH_DOWNLOADS: return Notification.CATEGORY_PROGRESS;
            default: return Notification.CATEGORY_STATUS;
        }
    }

    /** What this chat already shows in the shade: several messages in a row stay readable one under another. */
    @androidx.annotation.RequiresApi(28)
    private static java.util.List<Notification.MessagingStyle.Message> past(Context c, NotifySpec s) {
        // Android 9 and 10 cannot read them back: there the newest message stands alone, as before.
        if (Build.VERSION.SDK_INT < 30) return java.util.Collections.emptyList();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        Notification now = nm == null || s.preview.isEmpty() ? null : activeChild(nm, "vv:" + s.id);
        android.os.Parcelable[] kept = now == null ? null : now.extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (kept == null) return java.util.Collections.emptyList();
        java.util.List<Notification.MessagingStyle.Message> all = Notification.MessagingStyle.Message.getMessagesFromBundleArray(kept);
        return all.subList(Math.max(0, all.size() - 7), all.size());
    }

    private static void styleMessage(Context c, Notification.Builder b, NotifySpec s, String text, long when, android.graphics.Bitmap avatar, String mine) {
        String me = c.getString(R.string.notify_me);
        Notification.MessagingStyle style;
        if (Build.VERSION.SDK_INT >= 28) {
            style = new Notification.MessagingStyle(new android.app.Person.Builder().setName(me).build());
            android.app.Person.Builder sender = new android.app.Person.Builder().setName(s.title);
            if (avatar != null) sender.setIcon(Icon.createWithBitmap(avatar));
            android.app.Person from = sender.build();
            boolean here = false;
            for (Notification.MessagingStyle.Message old : past(c, s)) {
                android.app.Person by = old.getSenderPerson();
                here |= by != null && old.getTimestamp() == when && text.contentEquals(old.getText());
                style.addMessage(by != null && avatar != null && s.title.contentEquals(String.valueOf(by.getName())) ? new Notification.MessagingStyle.Message(old.getText(), old.getTimestamp(), from) : old);
            }
            if (!here) style.addMessage(new Notification.MessagingStyle.Message(text, when, from));
            if (!mine.isEmpty()) style.addMessage(new Notification.MessagingStyle.Message(mine, System.currentTimeMillis(), (android.app.Person) null));
            style.setGroupConversation(!s.chat.isEmpty());
        } else {
            style = new Notification.MessagingStyle(me);
            style.addMessage(text, when, s.title);
            if (!mine.isEmpty()) style.addMessage(mine, System.currentTimeMillis(), (CharSequence) null);
        }
        if (!s.chat.isEmpty()) style.setConversationTitle(s.chat);
        b.setStyle(style);
    }

    private static Notification build(Context c, NotifySpec s, android.graphics.Bitmap avatar, boolean quiet, long revision) {
        return build(c, s, avatar, quiet, revision, "", null);
    }

    private static Notification build(Context c, NotifySpec s, android.graphics.Bitmap avatar, boolean quiet, long revision, String mine, String status) {
        // Under the lock of the app a notice tells only that something came: without a name, a face, words or ways to answer.
        boolean hidden = !CH_DOWNLOADS.equals(s.channel) && !CH_PLAYER.equals(s.channel) && AppLock.hidesNotices(c);
        if (hidden) return secret(c, s, quiet, revision);
        String title = displayTitle(c, s), text = displayText(c, s, false), big = displayText(c, s, true);
        long when = s.whenMs > 0 ? s.whenMs : System.currentTimeMillis();
        int color = tint(s.channel);
        boolean conversation = CH_MESSAGES.equals(s.channel) && "message".equals(s.kind);
        Notification.Builder b = builder(c, s.hush ? CH_SYSTEM : s.channel);
        Bundle extras = new Bundle();
        extras.putLong(EXTRA_REVISION, revision);
        b.addExtras(extras).setSmallIcon(R.drawable.ic_stat_logo).setColor(color)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(open(c, s.id + "|o", s.url)).setAutoCancel(true)
            .setWhen(when).setShowWhen(true).setGroup(s.groupKey()).setOnlyAlertOnce(quiet)
            .setCategory(category(s)).setVisibility(Notification.VISIBILITY_PRIVATE);
        if (Build.VERSION.SDK_INT >= 26) b.setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN);
        if (conversation) {
            if (avatar != null && Build.VERSION.SDK_INT < 28) b.setLargeIcon(avatar);
            styleMessage(c, b, s, big, when, avatar, mine);
            if (Build.VERSION.SDK_INT >= 30) Talks.name(c, b, s, avatar, openIntent(c, s.url));
        } else {
            b.setLargeIcon(avatar != null ? avatar : NotifyIcon.logo(c))
                .setStyle(new Notification.BigTextStyle().bigText(mine.isEmpty() ? big : big + "\n\n" + c.getString(R.string.notify_me) + ": " + mine).setBigContentTitle(title));
            if (!s.subText().isEmpty()) b.setSubText(s.subText());
        }
        if (status != null) {
            b.setSubText(status);
            if (!conversation) b.setContentText(status);
        }
        // Lock screen never shows a sender, title, amount, conversation name or message contents.
        b.setPublicVersion(builder(c, s.hush ? CH_SYSTEM : s.channel).setSmallIcon(R.drawable.ic_stat_logo).setColor(color)
            .setContentTitle(c.getString(R.string.app_name)).setContentText(publicText(c, s))
            .setVisibility(Notification.VISIBILITY_PUBLIC).setWhen(when).build());
        int n = 0;
        if (s.reply && NotifyReply.allowed(s.url)) { b.addAction(NotifyReply.action(c, s)); n++; }
        String room = conversation ? Talks.room(s.url) : null;
        if (room != null) {
            Intent seen = new Intent(NotifyActionReceiver.ACTION_READ).setClass(c, NotifyActionReceiver.class)
                .setData(Uri.fromParts("vv-notify-read", s.id, null)).putExtra("id", s.id).putExtra("room", room);
            Notification.Action.Builder a = new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_notify_read), c.getString(R.string.notify_read),
                PendingIntent.getBroadcast(c, 0, seen, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
            if (Build.VERSION.SDK_INT >= 28) a.setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ);
            b.addAction(a.build());
            n++;
        } else if (!s.url.isEmpty() || conversation || "ai_ready".equals(s.kind) || "ai_fail".equals(s.kind)) {
            b.addAction(action(c, R.drawable.ic_notify_open, c.getString(R.string.notify_open), open(c, s.id + "|a0", s.url)));
            n++;
        }
        String copy = s.copyText();
        if (!copy.isEmpty() && n < 3) {
            Intent i = new Intent(NotifyActionReceiver.ACTION_COPY).setClass(c, NotifyActionReceiver.class)
                .setData(Uri.fromParts("vv-notify-copy", s.id, null)).putExtra("text", copy);
            b.addAction(action(c, R.drawable.ic_notify_copy, c.getString(R.string.notify_copy),
                PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)));
            n++;
        }
        for (int k = 0; k < s.actions.size() && n < 3; k++) {
            String[] item = s.actions.get(k);
            // The API often suggests the same "Open" link. Don't show two indistinguishable controls.
            if (item[1].equals(s.url)) continue;
            b.addAction(action(c, R.drawable.ic_notify_open, item[0], open(c, s.id + "|x" + k, item[1])));
            n++;
        }
        if (Build.VERSION.SDK_INT < 26) {
            boolean urgent = CH_MESSAGES.equals(s.channel) || CH_SECURITY.equals(s.channel) || CH_CALENDAR.equals(s.channel);
            boolean silent = s.hush || CH_PLAYER.equals(s.channel) || CH_DOWNLOADS.equals(s.channel) || CH_SYSTEM.equals(s.channel);
            b.setPriority(urgent && !s.hush ? Notification.PRIORITY_HIGH : silent ? Notification.PRIORITY_LOW : Notification.PRIORITY_DEFAULT);
            if (!quiet && !silent) b.setDefaults(urgent ? Notification.DEFAULT_ALL : Notification.DEFAULT_SOUND);
        }
        return b.build();
    }

    private static Notification secret(Context c, NotifySpec s, boolean quiet, long revision) {
        Talks.clear(c);
        Bundle extras = new Bundle();
        extras.putLong(EXTRA_REVISION, revision);
        Notification.Builder b = builder(c, s.hush ? CH_SYSTEM : s.channel).addExtras(extras).setSmallIcon(R.drawable.ic_stat_logo).setColor(tint(s.channel))
            .setContentTitle(c.getString(R.string.app_name)).setContentText(publicText(c, s)).setContentIntent(open(c, s.id + "|o", s.url)).setAutoCancel(true)
            .setWhen(s.whenMs > 0 ? s.whenMs : System.currentTimeMillis()).setShowWhen(true).setGroup(s.groupKey()).setOnlyAlertOnce(quiet).setCategory(category(s));
        if (Build.VERSION.SDK_INT >= 26) b.setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN);
        else if (!quiet && !s.hush) b.setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
        return b.build();
    }

    private static String publicText(Context c, NotifySpec s) {
        if ("ai_ready".equals(s.kind)) return c.getString(R.string.notify_ready);
        if ("ai_fail".equals(s.kind)) return c.getString(R.string.notify_reply_failed);
        if ("message".equals(s.kind)) return c.getString(R.string.notify_new_message);
        if (CH_SECURITY.equals(s.channel)) return c.getString(R.string.notify_public_security);
        if (CH_CALENDAR.equals(s.channel)) return c.getString(R.string.notify_public_calendar);
        return c.getString(R.string.notify_new);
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

    private static Notification activeChild(NotificationManager nm, String tag) {
        for (android.service.notification.StatusBarNotification sbn : nm.getActiveNotifications()) {
            if (tag.equals(sbn.getTag()) && sbn.getId() == ID_CHILD) return sbn.getNotification();
        }
        return null;
    }

    /** From the 2nd notification of a channel on: one expandable group with a localized count and the latest lines (the system shows it only for 2+ children). */
    private static void updateSummary(Context c, NotificationManager nm, NotifySpec s) {
        try {
            String group = s.groupKey(), self = "vv:" + s.id;
            java.util.ArrayList<String> lines = new java.util.ArrayList<>();
            lines.add(AppLock.hidesNotices(c) ? publicText(c, s) : displayTitle(c, s) + ": " + displayText(c, s, false));
            for (android.service.notification.StatusBarNotification sbn : nm.getActiveNotifications()) {
                Notification n = sbn.getNotification();
                if (sbn.getId() != ID_CHILD || self.equals(sbn.getTag()) || n == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0 || !group.equals(n.getGroup())) continue;
                CharSequence t = n.extras.getCharSequence(Notification.EXTRA_TITLE), x = n.extras.getCharSequence(Notification.EXTRA_TEXT);
                lines.add((t == null ? "" : t) + (x == null ? "" : ": " + x));
            }
            // Some Android releases cancel the remaining child when the app cancels its summary.
            if (lines.size() < 2) return;
            Notification.InboxStyle st = new Notification.InboxStyle();
            for (int i = 0; i < lines.size() && i < 6; i++) st.addLine(NotifySpec.clip(lines.get(i), 120));
            String name = c.getString(channelName(s.channel)), cnt = c.getResources().getQuantityString(R.plurals.notify_count, lines.size(), lines.size());
            st.setBigContentTitle(name).setSummaryText(cnt);
            Notification.Builder b = builder(c, s.hush ? CH_SYSTEM : s.channel).setSmallIcon(R.drawable.ic_stat_logo).setColor(tint(s.channel))
                .setContentTitle(name).setContentText(cnt).setStyle(st).setGroup(group).setGroupSummary(true).setAutoCancel(true)
                .setContentIntent(open(c, group + "|sum", MainActivity.HOME)).setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(true).setWhen(System.currentTimeMillis());
            if (Build.VERSION.SDK_INT >= 26) b.setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN);
            b.setPublicVersion(builder(c, s.hush ? CH_SYSTEM : s.channel).setSmallIcon(R.drawable.ic_stat_logo).setColor(tint(s.channel))
                .setContentTitle(c.getString(R.string.app_name)).setContentText(cnt).setVisibility(Notification.VISIBILITY_PUBLIC).build());
            nm.notify("vv:sum:" + s.channel, ID_SUMMARY, b.build());
        } catch (Exception ignored) {}
    }

    static int channelName(String ch) {
        return CH_DOWNLOADS.equals(ch) ? R.string.ch_downloads : CH_CALENDAR.equals(ch) ? R.string.ch_calendar : CH_AI.equals(ch) ? R.string.ch_ai : CH_SUBS.equals(ch) ? R.string.ch_subs : CH_PLAYER.equals(ch) ? R.string.ch_player : CH_MONEY.equals(ch) ? R.string.ch_money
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

    /** Read elsewhere at the moment {@code at} of the server. A message that came after it stays. */
    static void cancelRead(Context c, String id, long at) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || id == null || id.isEmpty()) return;
        if (at > 0) synchronized (POSTS) {
            Notification active = activeChild(nm, "vv:" + id);
            if (active != null && active.when > at) return;
        }
        cancel(c, id);
    }
    static void cancel(Context c, String id) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || id == null || id.isEmpty()) return;
        String tag = "vv:" + id;
        synchronized (POSTS) {
            Notification gone = activeChild(nm, tag);
            nm.cancel(tag, ID_CHILD);
            if (gone == null) return;
            // The last one of a group takes the heading of the group with it.
            for (android.service.notification.StatusBarNotification sbn : nm.getActiveNotifications())
                if (sbn.getId() == ID_CHILD && !tag.equals(sbn.getTag()) && gone.getGroup() != null && gone.getGroup().equals(sbn.getNotification().getGroup())) return;
            for (android.service.notification.StatusBarNotification sbn : nm.getActiveNotifications())
                if (sbn.getId() == ID_SUMMARY && gone.getGroup() != null && gone.getGroup().equals(sbn.getNotification().getGroup())) nm.cancel(sbn.getTag(), ID_SUMMARY);
        }
    }

    static String clip(String s, int n) { return s.length() <= n ? s : s.substring(0, n - 1) + "…"; }
}

