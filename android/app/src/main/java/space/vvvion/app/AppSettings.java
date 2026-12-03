package space.vvvion.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;
import java.util.Locale;

/**
 * Native «Настройки приложения»: notifications, update check, cache, diagnostics. Opened from the launcher shortcut, the system
 * «App settings» entry (APPLICATION_PREFERENCES) and VvvionApp.openAppSettings(). Nothing here changes the account or the site.
 */
final class AppSettings {
    private AppSettings() {}

    static void show(MainActivity a) {
        if (a == null || a.isFinishing() || a.isDestroyed() || VvDialog.showing()) return;
        VvDialog d = new VvDialog(a).title("Настройки").chip(a.updater.currentName()).cancelable(true);
        d.row(new VvDialog.Row("Вход на компьютере", "Подтвердите вход в свой аккаунт по QR-коду", () -> {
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
        d.row(new VvDialog.Row("Версия приложения", a.updater.currentLabel() + "\nНажмите, чтобы проверить обновления", () -> {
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
        if (a.nativeShell != null && NativeChatSpike.available(a)) {
            d.row(new VvDialog.Row(a.getString(R.string.native_chat_title), a.getString(R.string.native_chat_local), () -> {
                VvDialog.dismissActive();
                NativeChatSpike.show(a, a.nativeShell::openWebChat);
            }));
        }
        d.row(new VvDialog.Row("Уведомления", notifState(a), () -> onNotifications(a)));
        d.row(new VvDialog.Row("Каналы уведомлений", "Сообщения, платежи, плеер, загрузки: звук и важность для каждого — в настройках Android", () -> openChannels(a)));
        d.row(new VvDialog.Row("Фон и батарея", "Если музыка замолкает в фоне, в списке Android отключите оптимизацию батареи для VVVion Space", () -> openBattery(a)));
        final VvDialog.Row[] cache = new VvDialog.Row[1];
        cache[0] = new VvDialog.Row("Кэш приложения", cacheText(a), () -> {
            if (a.cache != null) a.cache.clear();
            cache[0].sub("Кэш очищен. Файлы сайта загрузятся заново при необходимости");
        });
        d.row(cache[0]);
        d.row(new VvDialog.Row("Скопировать диагностику", "Счётчики сбоев, время запуска, память. Без паролей, ссылок и сообщений", () -> {
            a.copyText("VVVion Space " + a.updater.currentLabel() + "\n" + Diag.json(a));
            android.widget.Toast.makeText(a.getApplicationContext(), "Диагностика скопирована", android.widget.Toast.LENGTH_SHORT).show();
        }));
        d.primary("Закрыть", null);
        d.show();
    }

    static String notifState(MainActivity a) {
        if (AppNotifier.canNotify(a)) return "Включены. Нажмите, чтобы изменить в настройках Android";
        if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            return "Выключены: нужно разрешение. Нажмите, чтобы разрешить";
        return "Выключены в настройках Android. Нажмите, чтобы включить";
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
        try { a.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
        catch (Exception e) {
            try { a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.getPackageName()))); } catch (Exception ignored) {}
        }
    }

    static String cacheText(MainActivity a) {
        long b = a.cache == null ? 0 : a.cache.sizeBytes();
        return String.format(Locale.forLanguageTag("ru"), "Файлы сайта на устройстве: %s. Нажмите, чтобы очистить", DownloadNotes.size(b));
    }
}

