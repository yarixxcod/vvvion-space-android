package space.vvvion.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

/**
 * Native app settings: notifications, update check, cache, diagnostics. Opened from the launcher shortcut, the system
 * «App settings» entry (APPLICATION_PREFERENCES) and VvvionApp.openAppSettings(). Nothing here changes the account or the site.
 */
final class AppSettings {
    private AppSettings() {}

    static void show(MainActivity a) {
        if (a == null || a.isFinishing() || a.isDestroyed() || VvDialog.showing()) return;
        VvDialog d = new VvDialog(a).title(a.getString(R.string.settings_title)).chip(a.updater.currentName()).cancelable(true);
        d.row(new VvDialog.Row(a.getString(R.string.settings_desktop_signin), a.getString(R.string.settings_desktop_signin_description), () -> {
            VvDialog.dismissActive();
            a.startActivity(new Intent(a, DesktopQrActivity.class));
        }));
        d.row(new VvDialog.Row("VVVion Connect", a.getString(R.string.vpn_settings_state,
                a.getString(space.vvvion.app.vpn.VpnScreen.stateText(space.vvvion.app.vpn.VvVpnService.state()))), () -> {
            VvDialog.dismissActive();
            a.vpnScreen.show();
        }));
        d.row(new VvDialog.Row(a.getString(R.string.vpn_licenses), a.getString(R.string.vpn_source_description), () -> {
            VvDialog.dismissActive();
            a.vpnScreen.showLicenses();
        }));
        d.row(new VvDialog.Row(a.getString(R.string.settings_version), a.getString(R.string.settings_version_description, a.updater.currentLabel()), () -> {
            VvDialog.dismissActive();
            a.updater.checkNow();
        }));
        if (a.nativeShell != null) {
            final VvDialog.Row[] nativeInterface = new VvDialog.Row[1];
            nativeInterface[0] = new VvDialog.Row(a.getString(R.string.ns_setting_interface),
                    a.getString(a.nativeShell.enabled() ? R.string.ns_setting_interface_on : R.string.ns_setting_interface_off), () -> {
                a.nativeShell.setEnabled(!a.nativeShell.enabled());
                nativeInterface[0].sub(a.getString(a.nativeShell.enabled()
                        ? R.string.ns_setting_interface_on : R.string.ns_setting_interface_off));
            });
            d.row(nativeInterface[0]);
            final VvDialog.Row[] nativeCalendar = new VvDialog.Row[1];
            nativeCalendar[0] = new VvDialog.Row(a.getString(R.string.ns_setting_calendar),
                    a.getString(a.nativeShell.calendarEnabled() ? R.string.ns_setting_calendar_on : R.string.ns_setting_calendar_off), () -> {
                a.nativeShell.setCalendarEnabled(!a.nativeShell.calendarEnabled());
                nativeCalendar[0].sub(a.getString(a.nativeShell.calendarEnabled()
                        ? R.string.ns_setting_calendar_on : R.string.ns_setting_calendar_off));
            });
            d.row(nativeCalendar[0]);
            d.row(new VvDialog.Row(a.getString(R.string.native_cal_title), a.getString(R.string.ns_setting_calendar_open), () -> {
                VvDialog.dismissActive();
                a.nativeShell.openCalendar();
            }));
        }
        if (a.nativeChats != null) {
            final VvDialog.Row[] chats = new VvDialog.Row[1];
            chats[0] = new VvDialog.Row(a.getString(R.string.ns_setting_chats),
                    a.getString(a.nativeChats.enabled() ? R.string.ns_setting_chats_on : R.string.ns_setting_chats_off), () -> {
                a.nativeChats.setEnabled(!a.nativeChats.enabled());
                chats[0].sub(a.getString(a.nativeChats.enabled() ? R.string.ns_setting_chats_on : R.string.ns_setting_chats_off));
            });
            d.row(chats[0]);
        }
        if (a.nativeShell != null && NativeChatSpike.available(a)) {
            d.row(new VvDialog.Row(a.getString(R.string.native_chat_title), a.getString(R.string.native_chat_local), () -> {
                VvDialog.dismissActive();
                NativeChatSpike.show(a, a.nativeShell::openWebChat);
            }));
        }
        final VvDialog.Row[] responseHaptics = new VvDialog.Row[1];
        responseHaptics[0] = new VvDialog.Row(a.getString(R.string.settings_response_haptics),
                responseHapticsState(a), () -> {
            a.setAssistantHapticsEnabled(!a.assistantHapticsEnabled());
            responseHaptics[0].sub(responseHapticsState(a));
        });
        d.row(responseHaptics[0]);
        d.row(new VvDialog.Row(a.getString(R.string.settings_notifications), notifState(a), () -> onNotifications(a)));
        if (a.nativeChats != null) d.row(new VvDialog.Row(a.getString(R.string.settings_sounds), a.getString(R.string.settings_sounds_description), () -> {
            VvDialog.dismissActive();
            a.nativeChats.sounds();
        }));
        final VvDialog.Row[] line = new VvDialog.Row[1];
        line[0] = new VvDialog.Row(ChatKitKt.tr("Уведомления, когда приложение закрыто", "Notifications while the app is closed", "Қолданба жабық кездегі хабарландырулар"), lineState(a), () -> {
            NoticeLine.INSTANCE.wish(a, !NoticeLine.needed(a));
            line[0].sub(lineState(a));
        });
        d.row(line[0]);
        d.row(new VvDialog.Row(a.getString(R.string.settings_notification_channels), a.getString(R.string.settings_notification_channels_description), () -> openChannels(a)));
        d.row(new VvDialog.Row(a.getString(R.string.settings_background), a.getString(R.string.settings_background_description), () -> openBattery(a)));
        final VvDialog.Row[] cache = new VvDialog.Row[1];
        cache[0] = new VvDialog.Row(a.getString(R.string.settings_cache), cacheText(a), () -> {
            if (a.cache != null) a.cache.clear();
            cache[0].sub(a.getString(R.string.settings_cache_cleared));
        });
        d.row(cache[0]);
        d.row(new VvDialog.Row(a.getString(R.string.settings_copy_diagnostics), a.getString(R.string.settings_copy_diagnostics_description), () -> {
            a.copyText("VVVion Space " + a.updater.currentLabel() + "\n" + Diag.json(a));
            android.widget.Toast.makeText(a.getApplicationContext(), a.getString(R.string.settings_diagnostics_copied), android.widget.Toast.LENGTH_SHORT).show();
        }));
        d.primary(a.getString(R.string.settings_close), null);
        d.show();
    }

    private static String responseHapticsState(MainActivity a) {
        return a.getString(a.assistantHapticsEnabled()
                ? R.string.settings_response_haptics_on : R.string.settings_response_haptics_off);
    }

    static String lineState(MainActivity a) {
        return NoticeLine.needed(a) ? ChatKitKt.tr("Своя линия связи включена", "The own line is on", "Өз байланыс желісі қосулы")
            : ChatKitKt.tr("Приходят через Google, своя линия выключена", "They come through Google, the own line is off", "Google арқылы келеді, өз желісі өшірулі");
    }
    static String notifState(MainActivity a) {
        if (AppNotifier.canNotify(a)) return a.getString(R.string.settings_notifications_enabled);
        if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return a.getString(R.string.settings_notifications_permission);
        return a.getString(R.string.settings_notifications_disabled);
    }

    static void onNotifications(MainActivity a) {
        boolean needPermission = Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
        // Android stops showing the permission dialog after two refusals: then the only way is the system settings page.
        if (needPermission && a.canAskNotifications()) { VvDialog.dismissActive(); a.askNotifications(true); return; }
        openChannels(a);
    }

    static void openChannels(MainActivity a) {
        try { a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())); }
        catch (Exception e) {
            try { a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.getPackageName()))); } catch (Exception ignored) {}
        }
    }

    /** Opens the system list of apps; does not request an exemption and needs no extra permission. */
    static void openBattery(MainActivity a) {
        try { if (!Battery.INSTANCE.free(a)) { Battery.INSTANCE.ask(a); return; } a.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
        catch (Exception e) {
            try { a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.getPackageName()))); } catch (Exception ignored) {}
        }
    }

    static String cacheText(MainActivity a) {
        long b = a.cache == null ? 0 : a.cache.sizeBytes();
        return a.getString(R.string.settings_cache_description, DownloadNotes.size(a, b));
    }
}

