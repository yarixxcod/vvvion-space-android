package space.vvvion.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import org.json.JSONObject;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** No network, JS bridge or saved account state. Only an explicit debug setting can open it. */
final class NativeChatSpike {
    static boolean available(Activity activity) {
        return (activity.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    static void show(Activity activity, Runnable openSiteChat) {
        if (!available(activity) || activity.isFinishing() || activity.isDestroyed()) return;
        new NativeChatSpike(activity, openSiteChat).present();
    }

    private static final DiffUtil.ItemCallback<Message> DIFF = new DiffUtil.ItemCallback<>() {
        @Override public boolean areItemsTheSame(@NonNull Message a, @NonNull Message b) { return a.id == b.id; }
        @Override public boolean areContentsTheSame(@NonNull Message a, @NonNull Message b) { return a.equals(b); }
    };

    private final Activity activity;
    private final Runnable openSiteChat;
    private final VvDialog colors;
    private final Dialog dialog;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Adapter adapter;
    private TextView state;
    private RecyclerView messages;
    private Future<?> current;
    private int generation;
    private boolean closed;

    private NativeChatSpike(Activity activity, Runnable openSiteChat) {
        this.activity = activity;
        this.openSiteChat = openSiteChat;
        colors = new VvDialog(activity);
        dialog = new Dialog(activity);
        adapter = new Adapter();
        adapter.setHasStableIds(true);
    }

    private void present() {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setOnDismissListener(ignored -> {
            closed = true;
            generation++;
            if (current != null) current.cancel(true);
            worker.shutdownNow();
            main.removeCallbacksAndMessages(null);
        });
        LinearLayout root = column();
        root.setBackgroundColor(colors.card);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets margin = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            int outer = colors.dp(16);
            root.setPadding(margin.left + outer, margin.top + outer, margin.right + outer, margin.bottom + outer);
            return insets;
        });
        LinearLayout header = new LinearLayout(activity);
        TextView title = label(R.string.native_chat_title, 21, colors.fg);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        ViewCompat.setAccessibilityHeading(title, true);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(button(R.string.native_chat_close, dialog::dismiss));
        root.addView(header);
        root.addView(label(R.string.native_chat_local, 14, colors.muted));
        state = label(R.string.native_chat_ready, 13, colors.fg);
        state.setMinHeight(colors.dp(28));
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(state);

        messages = new RecyclerView(activity);
        messages.setLayoutManager(new LinearLayoutManager(activity));
        messages.setAdapter(adapter);
        messages.setItemAnimator(null);
        messages.setClipToPadding(false);
        messages.setPadding(0, colors.dp(8), 0, colors.dp(8));
        root.addView(messages, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(button(R.string.native_chat_play, () -> play(false)), new LinearLayout.LayoutParams(-1, -2));
        root.addView(button(R.string.native_chat_test_fallback, () -> play(true)), new LinearLayout.LayoutParams(-1, -2));
        root.addView(button(R.string.native_chat_web, this::fallBack), new LinearLayout.LayoutParams(-1, -2));

        dialog.setContentView(root);
        Window window = dialog.getWindow();
        if (window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setBackgroundDrawable(background(colors.card, 0));
            window.setWindowAnimations(0);
            WindowCompat.setDecorFitsSystemWindows(window, false);
            WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(window, root);
            boolean light = ColorUtils.calculateLuminance(colors.card) > .5;
            bars.setAppearanceLightStatusBars(light);
            bars.setAppearanceLightNavigationBars(light);
        }
        dialog.show();
        if (window != null) window.setLayout(-1, -1);
        ViewCompat.requestApplyInsets(root);
    }

    private void play(boolean rich) {
        int run = ++generation;
        if (current != null) current.cancel(true);
        state.setText(R.string.native_chat_streaming);
        adapter.submitList(null);
        final String question = activity.getString(R.string.native_chat_question);
        final String answer = activity.getString(rich ? R.string.native_chat_table_fixture : R.string.native_chat_answer);
        current = worker.submit(() -> {
            try {
                NativeChatMarkdown.Document questionDoc = NativeChatMarkdown.parse(question, true);
                StringBuilder stream = new StringBuilder();
                NativeChatSse.Result result = NativeChatSse.consume(new StringReader(fixture(answer)), text -> {
                    Thread.sleep(90);
                    stream.append(text);
                    NativeChatMarkdown.Document partial = NativeChatMarkdown.parse(stream.toString(), false);
                    if (!partial.needsWeb()) post(run, () -> draw(question, questionDoc, "", partial, false));
                });
                if (result == NativeChatSse.Result.ERROR) {
                    post(run, () -> state.setText(R.string.native_chat_error));
                    return;
                }
                String completed = stream.toString();
                NativeChatMarkdown.Document document = NativeChatMarkdown.parse(completed, true);
                if (result == NativeChatSse.Result.NEEDS_WEB || document.needsWeb()) {
                    // Only the explicit fallback demo can switch pages immediately. If a normal
                    // fixture is unsupported, drop it and expose the manual Web control.
                    post(run, () -> {
                        adapter.submitList(null);
                        state.setText(R.string.native_chat_use_web);
                        if (rich) fallBack();
                    });
                } else {
                    post(run, () -> {
                        draw(question, questionDoc, completed, document, true);
                        state.setText(R.string.native_chat_done);
                    });
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            } catch (Exception invalid) {
                post(run, () -> state.setText(R.string.native_chat_error));
            }
        });
    }

    private void fallBack() {
        dialog.dismiss();
        if (!activity.isFinishing() && !activity.isDestroyed()) openSiteChat.run();
    }

    private void post(int run, Runnable action) {
        main.post(() -> { if (!closed && generation == run && !activity.isDestroyed()) action.run(); });
    }

    private void draw(String user, NativeChatMarkdown.Document question, String response,
                      NativeChatMarkdown.Document answer, boolean done) {
        boolean bottom = !messages.canScrollVertically(1);
        adapter.submitList(Arrays.asList(
                new Message(1, true, user, question, true),
                new Message(2, false, response, answer, done)),
                () -> {
                    if (!closed && bottom && adapter.getItemCount() > 0)
                        messages.scrollToPosition(adapter.getItemCount() - 1);
                });
    }

    // Same normalized JSON envelope as the website. No HTTP client by design.
    private static String fixture(String answer) throws org.json.JSONException {
        StringBuilder encoded = new StringBuilder();
        int start = 0;
        while (start < answer.length()) {
            int offset = answer.offsetByCodePoints(start, Math.min(42, answer.codePointCount(start, answer.length())));
            encoded.append("event: delta\ndata: ").append(new JSONObject().put("text", answer.substring(start, offset)))
                    .append("\n\n");
            start = offset;
        }
        return encoded.append("event: done\ndata: {}\n\n").toString();
    }

    private LinearLayout column() {
        LinearLayout value = new LinearLayout(activity);
        value.setOrientation(LinearLayout.VERTICAL);
        return value;
    }

    private TextView label(int resource, int sp, int color) {
        TextView text = new TextView(activity);
        if (resource != 0) text.setText(resource);
        text.setTextSize(sp);
        text.setTextColor(color);
        return text;
    }

    private Button button(int resource, Runnable action) {
        Button button = new Button(activity);
        button.setText(resource);
        button.setAllCaps(false);
        button.setTextColor(colors.acc);
        button.setMinHeight(colors.dp(48));
        button.setMinWidth(colors.dp(48));
        button.setOnClickListener(ignored -> action.run());
        return button;
    }

    private GradientDrawable background(int color, int radius) {
        GradientDrawable value = new GradientDrawable();
        value.setColor(color);
        value.setCornerRadius(colors.dp(radius));
        return value;
    }

    private void copy(Message message) {
        ClipboardManager manager = activity.getSystemService(ClipboardManager.class);
        if (manager != null) manager.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.native_chat_title), message.raw));
    }

    private void share(Message message) {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message.raw);
        try { activity.startActivity(Intent.createChooser(send, activity.getString(R.string.native_chat_share))); }
        catch (android.content.ActivityNotFoundException ignored) { state.setText(R.string.native_chat_error); }
    }

    private void link(String url) {
        if (!NativeChatMarkdown.safeHttps(url)) return;
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
        try { activity.startActivity(intent); }
        catch (android.content.ActivityNotFoundException ignored) { state.setText(R.string.native_chat_error); }
    }

    private SpannableString text(NativeChatMarkdown.Block block) {
        SpannableString value = new SpannableString(block.text());
        for (NativeChatMarkdown.Span item : block.spans()) {
            Object style = switch (item.type()) {
                case BOLD -> new StyleSpan(Typeface.BOLD);
                case EMPHASIS -> new StyleSpan(Typeface.ITALIC);
                case MONOSPACE -> new TypefaceSpan("monospace");
                case LINK -> new ClickableSpan() {
                    @Override public void onClick(@NonNull View widget) { link(item.target()); }
                    @Override public void updateDrawState(@NonNull TextPaint paint) {
                        paint.setColor(colors.acc);
                        paint.setUnderlineText(true);
                    }
                };
            };
            value.setSpan(style, item.start(), item.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return value;
    }

    private record Message(long id, boolean user, String raw, NativeChatMarkdown.Document doc, boolean finished) {}

    private final class Adapter extends ListAdapter<Message, Row> {
        Adapter() { super(DIFF); }
        @Override public long getItemId(int position) { return getItem(position).id; }
        @NonNull @Override public Row onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Row(column());
        }
        @Override public void onBindViewHolder(@NonNull Row holder, int position) { holder.bind(getItem(position)); }
        @Override public void onViewRecycled(@NonNull Row holder) { holder.bound = null; super.onViewRecycled(holder); }
    }

    private final class Row extends RecyclerView.ViewHolder {
        final TextView role;
        final LinearLayout body;
        final Button copy, share;
        final LinearLayout actions;
        final List<BlockView> views = new ArrayList<>();
        Message bound;

        Row(LinearLayout root) {
            super(root);
            root.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            root.setPadding(0, colors.dp(8), 0, colors.dp(8));
            body = column();
            role = label(0, 13, colors.muted);
            ViewCompat.setAccessibilityHeading(role, true);
            root.addView(role);
            root.addView(body);
            actions = new LinearLayout(activity);
            copy = button(R.string.native_chat_copy, () -> { if (bound != null) NativeChatSpike.this.copy(bound); });
            share = button(R.string.native_chat_share, () -> { if (bound != null) NativeChatSpike.this.share(bound); });
            actions.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
            actions.addView(share, new LinearLayout.LayoutParams(0, -2, 1));
            root.addView(actions);
        }

        void bind(Message message) {
            bound = message;
            role.setText(message.user ? R.string.native_chat_you : R.string.native_chat_assistant);
            List<NativeChatMarkdown.Block> blocks = message.doc.blocks();
            while (views.size() > blocks.size()) {
                body.removeViewAt(views.size() - 1);
                views.remove(views.size() - 1);
            }
            for (int index = 0; index < blocks.size(); index++) {
                NativeChatMarkdown.Block block = blocks.get(index);
                BlockView prev = index < views.size() ? views.get(index) : null;
                if (prev == null || prev.kind != block.kind()) {
                    BlockView next = new BlockView(block.kind());
                    if (prev != null) {
                        body.removeViewAt(index);
                        views.set(index, next);
                    } else views.add(next);
                    body.addView(next.root, index, new LinearLayout.LayoutParams(-1, -2));
                    prev = next;
                }
                prev.bind(block);
            }
            actions.setVisibility(message.finished && !message.raw.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private final class BlockView {
        final NativeChatMarkdown.Kind kind;
        final View root;
        final TextView text;
        NativeChatMarkdown.Block bound;

        BlockView(NativeChatMarkdown.Kind kind) {
            this.kind = kind;
            text = label(0, kind == NativeChatMarkdown.Kind.HEADING ? 18 : 16, colors.fg);
            text.setPadding(0, colors.dp(4), 0, colors.dp(4));
            if (kind == NativeChatMarkdown.Kind.HEADING) {
                text.setTypeface(text.getTypeface(), Typeface.BOLD);
                ViewCompat.setAccessibilityHeading(text, true);
            }
            if (kind == NativeChatMarkdown.Kind.CODE) {
                HorizontalScrollView scroll = new HorizontalScrollView(activity);
                scroll.setBackground(background(ColorUtils.blendARGB(colors.card, colors.line, .35f), 12));
                scroll.setFillViewport(true);
                text.setTypeface(Typeface.MONOSPACE);
                text.setPadding(colors.dp(12), colors.dp(8), colors.dp(12), colors.dp(8));
                text.setHorizontallyScrolling(true);
                scroll.addView(text, new ViewGroup.LayoutParams(-2, -2));
                root = scroll;
            } else {
                root = text;
                text.setMovementMethod(LinkMovementMethod.getInstance());
            }
        }

        void bind(NativeChatMarkdown.Block block) {
            if (block.equals(bound)) return;
            bound = block;
            if (root instanceof HorizontalScrollView) root.scrollTo(0, 0);
            text.setText(kind == NativeChatMarkdown.Kind.CODE ? block.text() : NativeChatSpike.this.text(block));
        }
    }
}
