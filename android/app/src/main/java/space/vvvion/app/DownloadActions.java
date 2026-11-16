package space.vvvion.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** "Отмена" button of a download notification. Not exported: only our own PendingIntent reaches it. */
public class DownloadActions extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !DownloadNotes.ACT_CANCEL.equals(i.getAction())) return;
        HttpDownload.cancel(i.getIntExtra("id", -1));
        Downloads.cancelBlob(i.getIntExtra("id", -1));
    }
}
