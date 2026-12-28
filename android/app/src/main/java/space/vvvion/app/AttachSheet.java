package space.vvvion.app;

import android.Manifest;
import android.app.Dialog;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The attachment panel of the composer: camera, photo picker, files, and the latest photos right here.
 * Exactly one of the host's answers is called for every panel. Access to photos is optional and asked only by a tap.
 */
final class AttachSheet {
    interface Host {
        void picked(Uri[] uris);
        void cancelled();
        void camera();
        void gallery();
        void files();
        void allowMedia();
    }

    static final int MAX = 10, RECENT = 120;
    private static final PathInterpolator EASE = new PathInterpolator(.2f, 0f, 0f, 1f);

    private static final class Media { long id; Uri uri; boolean video; long duration; }

    private final MainActivity a;
    private final VvDialog p;
    private final boolean multiple, images, videos;
    private final Host host;
    private final ExecutorService io = Executors.newFixedThreadPool(3, r -> { Thread t = new Thread(r, "vv-thumbs"); t.setDaemon(true); return t; });
    private final LruCache<Long, Bitmap> thumbs = new LruCache<Long, Bitmap>(24 * 1024) {
        @Override protected int sizeOf(@NonNull Long k, @NonNull Bitmap b) { return b.getByteCount() / 1024; }
    };
    private final List<Media> media = new ArrayList<>();
    private final List<Media> chosen = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private Dialog dialog;
    private Panel sheet;
    private View scrim, allow, more;
    private TextView recentTitle;
    private RecyclerView grid;
    private TextView send;
    private int cell, room;
    private boolean closing;
    private boolean answered;

    AttachSheet(MainActivity a, boolean multiple, boolean images, boolean videos, Host host) {
        this.a = a;
        this.multiple = multiple;
        this.images = images;
        this.videos = videos;
        this.host = host;
        p = new VvDialog(a);
    }

    boolean showing() { return dialog != null && dialog.isShowing() && !closing; }

    void show() {
        dialog = new Dialog(a, android.R.style.Theme_Translucent_NoTitleBar);
        Window w = dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setWindowAnimations(0);
        w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        WindowCompat.setDecorFitsSystemWindows(w, false);
        WindowCompat.getInsetsController(w, w.getDecorView()).setAppearanceLightNavigationBars(p.light);

        FrameLayout root = new FrameLayout(a);
        scrim = new View(a);
        scrim.setBackgroundColor(0x99000000);
        scrim.setOnClickListener(v -> cancel());
        root.addView(scrim, new FrameLayout.LayoutParams(-1, -1));
        sheet = new Panel(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        GradientDrawable card = new GradientDrawable();
        card.setColor(p.card);
        float r = p.dp(28);
        card.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(card);
        int width = Math.min(a.getResources().getDisplayMetrics().widthPixels, p.dp(640));
        root.addView(sheet, new FrameLayout.LayoutParams(width, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        fill();
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, ins) -> {
            Insets s = ins.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            root.setPadding(s.left, s.top, s.right, 0);
            sheet.setPadding(0, 0, 0, s.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        dialog.setContentView(root);
        dialog.setOnCancelListener(d -> answer(host::cancelled));
        dialog.setOnDismissListener(d -> { io.shutdownNow(); answer(host::cancelled); });
        dialog.setOnKeyListener((d, code, e) -> {
            if (code != android.view.KeyEvent.KEYCODE_BACK) return false;
            if (e.getAction() == android.view.KeyEvent.ACTION_UP) cancel();
            return true;
        });
        dialog.show();
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        refresh();
        if (p.animationsOff()) return;
        scrim.setAlpha(0f);
        scrim.animate().alpha(1f).setDuration(220).start();
        sheet.setTranslationY(p.dp(420));
        sheet.animate().translationY(0).setDuration(320).setInterpolator(EASE).start();
    }

    private void fill() {
        View handle = new View(a);
        handle.setBackground(p.round(p.line, 3));
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(p.dp(40), p.dp(4));
        hp.gravity = Gravity.CENTER_HORIZONTAL;
        hp.topMargin = p.dp(10);
        hp.bottomMargin = p.dp(14);
        sheet.addView(handle, hp);

        LinearLayout tiles = new LinearLayout(a);
        tiles.setPadding(p.dp(12), 0, p.dp(12), 0);
        if (images && a.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
            tile(tiles, R.drawable.ic_at_camera, R.string.at_camera, host::camera);
        tile(tiles, R.drawable.ic_at_photo, R.string.at_photo, host::gallery);
        tile(tiles, R.drawable.ic_at_file, R.string.at_file, host::files);
        sheet.addView(tiles, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(p.dp(20), p.dp(16), p.dp(12), p.dp(8));
        recentTitle = p.text(a.getString(R.string.at_recent), 15, p.muted, true);
        head.addView(recentTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        more = p.button(a.getString(R.string.at_more), false, 13, p.acc, null);
        more.setOnClickListener(v -> host.allowMedia());
        head.addView(more);
        sheet.addView(head, new LinearLayout.LayoutParams(-1, -2));

        grid = new RecyclerView(a);
        int columns = a.isTablet() ? 6 : 4;
        grid.setLayoutManager(new GridLayoutManager(a, columns));
        grid.setAdapter(adapter);
        grid.setHasFixedSize(true);
        grid.setItemViewCacheSize(12);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setPadding(p.dp(12), 0, p.dp(12), p.dp(multiple ? 76 : 12));
        grid.setClipToPadding(false);
        cell = (Math.min(a.getResources().getDisplayMetrics().widthPixels, p.dp(640)) - p.dp(24)) / columns;
        room = Math.round(a.getResources().getDisplayMetrics().heightPixels * .42f);
        // The button lies over the list: the photos must not jump under the finger at the first choice.
        FrameLayout list = new FrameLayout(a);
        list.addView(grid, new FrameLayout.LayoutParams(-1, gridHeight(columns * 3)));
        sheet.addView(list, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout ask = new LinearLayout(a);
        ask.setOrientation(LinearLayout.VERTICAL);
        ask.setPadding(p.dp(20), p.dp(2), p.dp(20), p.dp(18));
        TextView why = p.text(a.getString(R.string.at_allow_hint), 14, p.muted, false);
        why.setLineSpacing(0, 1.2f);
        ask.addView(why, new LinearLayout.LayoutParams(-1, -2));
        View yes = p.button(a.getString(R.string.at_allow), false, 15, p.acc, null);
        yes.setOnClickListener(v -> host.allowMedia());
        LinearLayout.LayoutParams yp = new LinearLayout.LayoutParams(-2, -2);
        yp.topMargin = p.dp(4);
        yp.setMarginStart(-p.dp(12));
        ask.addView(yes, yp);
        allow = ask;
        sheet.addView(allow, new LinearLayout.LayoutParams(-1, -2));

        send = (TextView) p.button("", true, 16, p.accFg, null);
        send.setOnClickListener(v -> finish());
        send.setVisibility(View.GONE);
        send.setElevation(p.dp(6));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        sp.setMargins(p.dp(16), 0, p.dp(16), p.dp(12));
        list.addView(send, sp);
    }

    /** As tall as the photos need, about three and a half rows at most, with room for the button below a short list. */
    private int gridHeight(int count) {
        int columns = a.isTablet() ? 6 : 4, rows = (count + columns - 1) / columns;
        return Math.min(Math.min(room, Math.round(cell * 3.4f)), rows * cell + p.dp(multiple ? 76 : 12));
    }

    private void tile(LinearLayout row, int icon, int label, Runnable action) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setPadding(p.dp(8), p.dp(16), p.dp(8), p.dp(14));
        t.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(p.light ? 0x1A1C1B19 : 0x1FF4F2EE),
            p.round(p.light ? 0xFFF1EBE2 : 0xFF1E1E23, 20), p.round(Color.WHITE, 20)));
        ImageView i = new ImageView(a);
        i.setImageResource(icon);
        i.setColorFilter(p.acc);
        t.addView(i, new LinearLayout.LayoutParams(p.dp(26), p.dp(26)));
        TextView s = p.text(a.getString(label), 14, p.fg, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = p.dp(8);
        t.addView(s, lp);
        t.setContentDescription(a.getString(label));
        t.setFocusable(true);
        t.setOnClickListener(v -> close(() -> answer(action)));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1f);
        tp.setMargins(p.dp(4), 0, p.dp(4), 0);
        row.addView(t, tp);
    }

    // ---------- latest photos ----------
    private static boolean granted(Context c, String permission) { return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }

    static String[] mediaPermissions(boolean images, boolean videos) {
        List<String> list = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            if (images) list.add(Manifest.permission.READ_MEDIA_IMAGES);
            if (videos) list.add(Manifest.permission.READ_MEDIA_VIDEO);
            if (Build.VERSION.SDK_INT >= 34) list.add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED);
        } else list.add(Manifest.permission.READ_EXTERNAL_STORAGE);
        return list.toArray(new String[0]);
    }

    private boolean full() {
        if (Build.VERSION.SDK_INT >= 33) return images ? granted(a, Manifest.permission.READ_MEDIA_IMAGES) : granted(a, Manifest.permission.READ_MEDIA_VIDEO);
        return granted(a, Manifest.permission.READ_EXTERNAL_STORAGE);
    }

    /** Called on opening and after the answer about access. */
    void refresh() {
        if (closing || dialog == null) return;
        boolean all = full();
        boolean some = all || (Build.VERSION.SDK_INT >= 34 && granted(a, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED));
        grid.setVisibility(some ? View.VISIBLE : View.GONE);
        recentTitle.setVisibility(View.VISIBLE);
        more.setVisibility(some && !all ? View.VISIBLE : View.GONE);
        allow.setVisibility(some ? View.GONE : View.VISIBLE);
        if (!some) return;
        io.execute(() -> {
            List<Media> found = query();
            a.ui.post(() -> {
                if (closing) return;
                media.clear();
                media.addAll(found);
                adapter.notifyDataSetChanged();
                ViewGroup.LayoutParams size = grid.getLayoutParams();
                size.height = gridHeight(found.size());
                grid.setLayoutParams(size);
                if (found.isEmpty()) grid.setVisibility(View.GONE);
            });
        });
    }

    private List<Media> query() {
        List<Media> out = new ArrayList<>();
        Uri files = MediaStore.Files.getContentUri("external");
        String type = MediaStore.Files.FileColumns.MEDIA_TYPE;
        int image = MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE, video = MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO;
        String where = images && videos ? type + " in (" + image + "," + video + ")" : type + "=" + (images ? image : video);
        String[] cols = {MediaStore.Files.FileColumns._ID, type, MediaStore.Video.VideoColumns.DURATION};
        try (Cursor c = a.getContentResolver().query(files, cols, where, null, MediaStore.Files.FileColumns.DATE_ADDED + " desc")) {
            while (c != null && c.moveToNext() && out.size() < RECENT) {
                Media m = new Media();
                m.id = c.getLong(0);
                m.video = c.getInt(1) == video;
                m.duration = c.isNull(2) ? 0 : c.getLong(2);
                m.uri = ContentUris.withAppendedId(m.video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, m.id);
                out.add(m);
            }
        } catch (RuntimeException ignored) { /* some vendors reject the shared collection: the other tiles still work */ }
        return out;
    }

    @SuppressWarnings("deprecation")
    private Bitmap thumb(Media m) {
        try {
            if (Build.VERSION.SDK_INT >= 29) { int s = p.dp(112); return a.getContentResolver().loadThumbnail(m.uri, new Size(s, s), null); }
            return m.video
                ? MediaStore.Video.Thumbnails.getThumbnail(a.getContentResolver(), m.id, MediaStore.Video.Thumbnails.MINI_KIND, null)
                : MediaStore.Images.Thumbnails.getThumbnail(a.getContentResolver(), m.id, MediaStore.Images.Thumbnails.MINI_KIND, null);
        } catch (Exception | OutOfMemoryError e) { return null; }
    }

    static String time(long ms) {
        long s = Math.max(0, ms / 1000);
        return s >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            : String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private final class Cell extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView badge, time;
        final FrameLayout frame;
        long shown = -1;
        Cell(FrameLayout f, FrameLayout frame, ImageView image, TextView badge, TextView time) {
            super(f);
            this.frame = frame; this.image = image; this.badge = badge; this.time = time;
        }
    }

    private final class Adapter extends RecyclerView.Adapter<Cell> {
        Adapter() { setHasStableIds(true); }
        @Override public long getItemId(int i) { return media.get(i).id; }
        @Override public int getItemCount() { return media.size(); }

        @NonNull @Override public Cell onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            FrameLayout box = new FrameLayout(a) {
                @Override protected void onMeasure(int w, int h) { super.onMeasure(w, w); }
            };
            box.setPadding(p.dp(2), p.dp(2), p.dp(2), p.dp(2));
            box.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            FrameLayout frame = new FrameLayout(a);
            frame.setBackground(p.round(p.light ? 0xFFECE5DA : 0xFF232329, 12));
            frame.setClipToOutline(true);
            ImageView image = new ImageView(a);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
            TextView time = p.text("", 11, Color.WHITE, true);
            time.setPadding(p.dp(6), p.dp(3), p.dp(6), p.dp(3));
            time.setBackground(p.round(0x99000000, 8));
            FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
            tp.setMargins(p.dp(5), 0, 0, p.dp(5));
            frame.addView(time, tp);
            TextView badge = p.text("", 13, p.accFg, true);
            badge.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(p.dp(24), p.dp(24), Gravity.TOP | Gravity.END);
            bp.setMargins(0, p.dp(6), p.dp(6), 0);
            frame.addView(badge, bp);
            box.addView(frame, new FrameLayout.LayoutParams(-1, -1));
            return new Cell(box, frame, image, badge, time);
        }

        @Override public void onBindViewHolder(@NonNull Cell c, int i) {
            Media m = media.get(i);
            c.itemView.setContentDescription(a.getString(m.video ? R.string.at_item_video : R.string.at_item, i + 1));
            c.itemView.setOnClickListener(v -> toggle(m));
            c.time.setVisibility(m.video && m.duration > 0 ? View.VISIBLE : View.GONE);
            c.time.setText(time(m.duration));
            mark(c, m, false);
            if (c.shown == m.id) return;
            c.shown = m.id;
            Bitmap ready = thumbs.get(m.id);
            c.image.setImageBitmap(ready);
            if (ready != null || io.isShutdown()) return;
            io.execute(() -> {
                Bitmap b = c.shown == m.id ? thumb(m) : null;
                if (b == null) { a.ui.post(() -> { if (c.shown == m.id) c.shown = -1; }); return; }
                thumbs.put(m.id, b);
                a.ui.post(() -> {
                    if (c.shown != m.id || closing) return;
                    c.image.setImageBitmap(b);
                    if (!p.animationsOff()) { c.image.setAlpha(0f); c.image.animate().alpha(1f).setDuration(140).start(); }
                });
            });
        }

        @Override public void onBindViewHolder(@NonNull Cell c, int i, @NonNull List<Object> payloads) {
            if (payloads.isEmpty()) onBindViewHolder(c, i); else mark(c, media.get(i), true);
        }

        private void mark(Cell c, Media m, boolean animate) {
            int at = chosen.indexOf(m);
            boolean on = at >= 0;
            GradientDrawable dot = p.round(on ? p.acc : 0x40000000, 12);
            dot.setStroke(p.dp(1.6f), on ? p.acc : 0xE6FFFFFF);
            c.badge.setBackground(dot);
            c.badge.setText(on ? String.valueOf(at + 1) : "");
            c.badge.setVisibility(multiple ? View.VISIBLE : View.GONE);
            c.itemView.setSelected(on);
            float scale = on ? .9f : 1f;
            c.frame.animate().cancel();
            if (animate && !p.animationsOff()) c.frame.animate().scaleX(scale).scaleY(scale).setDuration(160).setInterpolator(EASE).start();
            else { c.frame.setScaleX(scale); c.frame.setScaleY(scale); }
        }
    }

    private void toggle(Media m) {
        if (closing) return;
        if (!multiple) { chosen.clear(); chosen.add(m); finish(); return; }
        if (!chosen.remove(m)) {
            if (chosen.size() >= MAX) {
                android.widget.Toast.makeText(a, a.getString(R.string.at_limit, MAX), android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            chosen.add(m);
        }
        a.haptic("selection");
        adapter.notifyItemRangeChanged(0, media.size(), "mark");
        boolean any = !chosen.isEmpty();
        send.setText(chosen.size() > 1 ? a.getString(R.string.at_attach_n, chosen.size()) : a.getString(R.string.at_attach));
        if (any == (send.getVisibility() == View.VISIBLE)) return;
        send.setVisibility(any ? View.VISIBLE : View.GONE);
        if (any && !p.animationsOff()) {
            send.setAlpha(0f); send.setTranslationY(p.dp(16));
            send.animate().alpha(1f).translationY(0).setDuration(180).setInterpolator(EASE).start();
        }
    }

    private void finish() {
        if (chosen.isEmpty()) return;
        Uri[] uris = new Uri[chosen.size()];
        for (int i = 0; i < uris.length; i++) uris[i] = chosen.get(i).uri;
        close(() -> answer(() -> host.picked(uris)));
    }

    // ---------- closing ----------
    private void answer(Runnable action) { if (answered) return; answered = true; action.run(); }
    private void cancel() { close(() -> answer(host::cancelled)); }

    /** The activity goes away, or the page asked for another file. */
    void dismissNow() {
        answered = true;
        closing = true;
        try { if (dialog != null) dialog.dismiss(); } catch (RuntimeException ignored) {}
        io.shutdownNow();
    }

    private void close(Runnable after) {
        if (closing) return;
        closing = true;
        final boolean[] ran = {false};
        Runnable end = () -> {
            if (ran[0]) return;
            ran[0] = true;
            after.run();
            try { dialog.dismiss(); } catch (RuntimeException ignored) {}
        };
        if (p.animationsOff()) { end.run(); return; }
        scrim.animate().alpha(0f).setDuration(170).start();
        sheet.animate().translationY(sheet.getHeight()).setDuration(190).setInterpolator(new PathInterpolator(.3f, 0f, 1f, 1f)).withEndAction(end).start();
        a.ui.postDelayed(end, 320);
    }

    /** The panel follows the finger down; the list scrolls first. */
    private final class Panel extends LinearLayout {
        private final int slop;
        private float downX, downY;
        private boolean dragging;
        private VelocityTracker speed;
        Panel(Context c) { super(c); slop = ViewConfiguration.get(c).getScaledTouchSlop(); }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = e.getRawX(); downY = e.getRawY(); dragging = false; }
            else if (e.getActionMasked() == MotionEvent.ACTION_MOVE && !closing) {
                float dy = e.getRawY() - downY;
                if (dy > slop && dy > Math.abs(e.getRawX() - downX) && !(overGrid(e) && grid.canScrollVertically(-1))) { dragging = true; downY = e.getRawY(); return true; }
            }
            return false;
        }

        private boolean overGrid(MotionEvent e) {
            View list = (View) grid.getParent();
            return grid.getVisibility() == VISIBLE && e.getY() >= list.getTop() && e.getY() <= list.getBottom();
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (closing) return true;
            if (speed == null) speed = VelocityTracker.obtain();
            MotionEvent raw = MotionEvent.obtain(e);
            raw.setLocation(e.getRawX(), e.getRawY());   // the view itself moves under the finger
            speed.addMovement(raw);
            raw.recycle();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: downY = e.getRawY(); return true;
                case MotionEvent.ACTION_MOVE:
                    if (!dragging && e.getRawY() - downY > slop) { dragging = true; downY = e.getRawY(); }
                    if (dragging) {
                        float y = Math.max(0, e.getRawY() - downY);
                        setTranslationY(y);
                        scrim.setAlpha(1f - Math.min(1f, y / Math.max(1, getHeight())) * .8f);
                    }
                    return true;
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL:
                    speed.computeCurrentVelocity(1000);
                    boolean away = dragging && e.getActionMasked() == MotionEvent.ACTION_UP
                        && (getTranslationY() > getHeight() * .3f || speed.getYVelocity() > p.dp(900));
                    speed.recycle();
                    speed = null;
                    dragging = false;
                    if (away) cancel();
                    else { animate().translationY(0).setDuration(200).setInterpolator(EASE).start(); scrim.animate().alpha(1f).setDuration(200).start(); }
                    return true;
                default: return true;
            }
        }
    }
}
