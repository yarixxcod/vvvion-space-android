package space.vvvion.app.vpn;

import android.app.PendingIntent;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public final class VpnTile extends TileService {
    @Override public void onClick() {
        super.onClick();
        if (isLocked()) unlockAndRun(this::toggle);
        else toggle();
    }

    private final VpnSession.Listener listener = state -> refresh();

    @Override public void onStartListening() {
        super.onStartListening();
        VvVpnService.addListener(listener);
        refresh();
    }

    @Override public void onStopListening() {
        VvVpnService.removeListener(listener);
        super.onStopListening();
    }

    private void toggle() {
        if (VpnScreen.isActive(VvVpnService.state())) {
            VvVpnService.disconnect(this);
        } else if (!new VpnStore(this).hasProfile() || VpnService.prepare(this) != null) {
            open();
        } else {
            try { VvVpnService.connect(this); }
            catch (RuntimeException unavailable) { open(); }
        }
        refresh();
    }

    /** One tap is enough: there is something to connect to, and Android has already allowed it. */
    public static boolean ready(android.content.Context context) {
        try { return new VpnStore(context).hasProfile() && VpnService.prepare(context) == null; } catch (RuntimeException unavailable) { return false; }
    }

    // PendingIntent is required on Android 14+ and the Intent overload is needed on older APIs.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    private void open() {
        Intent intent = new Intent(VvVpnService.OPEN).setClassName(getPackageName(), getPackageName() + ".MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE));
        } else startActivityAndCollapse(intent);
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        var state = VvVpnService.state();
        // Set every time: a tile restored by the system after an update may have lost its picture and its name.
        tile.setIcon(android.graphics.drawable.Icon.createWithResource(this, space.vvvion.app.R.drawable.ic_vpn));
        tile.setLabel("VVVion Connect");
        tile.setState(VpnScreen.isActive(state) ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(getString(VpnScreen.stateText(state)));
        tile.updateTile();
    }
}
