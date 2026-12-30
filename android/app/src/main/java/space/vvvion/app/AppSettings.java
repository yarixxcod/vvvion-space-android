package space.vvvion.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

/** The pages of the phone's own settings that concern this app. The settings of the app itself are in chat/AccountScreens.kt. */
final class AppSettings {
    private AppSettings() {}

    static void onNotifications(MainActivity a) {
        boolean needPermission = Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED;
        // Android stops showing the permission dialog after two refusals: then the only way is the system settings page.
        if (needPermission && a.canAskNotifications()) { a.askNotifications(true); return; }
        openChannels(a);
    }

    static void openChannels(MainActivity a) {
        try { a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, a.getPackageName())); }
        catch (Exception e) { openDetails(a); }
    }

    /** Opens the system list of apps; does not request an exemption and needs no extra permission. */
    static void openBattery(MainActivity a) {
        try { a.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
        catch (Exception e) { openDetails(a); }
    }

    private static void openDetails(MainActivity a) {
        try { a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + a.getPackageName()))); } catch (Exception ignored) {}
    }
}
