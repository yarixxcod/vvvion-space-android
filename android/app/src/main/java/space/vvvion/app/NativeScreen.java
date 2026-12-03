package space.vvvion.app;

import android.view.View;

/** All callbacks run on the UI thread; async requests must be cancelled/ignored in onHide. */
interface NativeScreen {
    String id();
    CharSequence title();
    View view();
    void onShow(String route);
    void onHide();
    boolean canHandle(String route);
}
