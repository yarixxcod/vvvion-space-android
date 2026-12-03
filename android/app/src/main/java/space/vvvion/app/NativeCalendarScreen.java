package space.vvvion.app;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import android.webkit.CookieManager;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;

final class NativeCalendarScreen implements NativeScreen {
    private static final String ROOT = NativeCalendarContract.ROOT;
    private static final String EVENTS = NativeCalendarContract.EVENTS;
    private static final String FREE = NativeCalendarContract.FREE;
    private static final int[] MIN = NativeCalendarContract.REMINDER_MIN;
    private final MainActivity activity;
    private final Runnable openWebFallback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private NativeCalendarRepository repository;
    private VvDialog palette;
    private LinearLayout panel;
    private TextView dayButton, status;
    private Button createButton, freeButton, previousButton, nextButton;
    private AlertDialog dialog;
    private Rows items;
    private boolean visible, busy;
    private volatile int generation;
    private String ua;
    private TimeZone zone = TimeZone.getDefault();
    private int defaultReminder = 15;
    private long day;

    NativeCalendarScreen(MainActivity activity, Runnable openWebFallback) {
        this.activity = activity;
        this.openWebFallback = openWebFallback;
    }

    @Override public String id() { return "calendar"; }
    @Override public CharSequence title() { return str(R.string.native_cal_title); }
    @Override public boolean canHandle(String route) { return NativeCalendarContract.handles(route); }

    @Override public View view() {
        if (panel != null) return panel;
        palette = new VvDialog(activity);
        panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPaddingRelative(dp(16), dp(4), dp(16), dp(8));
        panel.setBackgroundColor(palette.card);

        LinearLayout dates = row();
        previousButton = button("‹", v -> step(-1));
        previousButton.setContentDescription(str(R.string.native_cal_prev));
        nextButton = button("›", v -> step(1));
        nextButton.setContentDescription(str(R.string.native_cal_next));
        dayButton = button("", v -> chooseDate());
        dayButton.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
        dates.addView(previousButton);
        dates.addView(dayButton, new LinearLayout.LayoutParams(0, -2, 1));
        dates.addView(nextButton);
        panel.addView(dates);

        LinearLayout actions = row();
        createButton = button(str(R.string.native_cal_new), v -> editor(null, 0));
        freeButton = button(str(R.string.native_cal_free), v -> showFree());
        actions.addView(createButton, new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(freeButton, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(actions);
        status = label("", 14, palette.muted);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status);
        RecyclerView list = new RecyclerView(activity);
        list.setLayoutManager(new LinearLayoutManager(activity));
        list.setItemAnimator(null); // No diff animations when reduce motion is enabled; frame churn is avoidable here.
        items = new Rows();
        list.setAdapter(items);
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        return panel;
    }

    @Override public void onShow(String route) {
        view();
        visible = true;
        generation++;
        zone = TimeZone.getDefault();
        day = midnight(System.currentTimeMillis(), zone);
        ua = activity.web == null ? null : activity.web.getSettings().getUserAgentString();
        if (ua == null || !canHandle(route)) { openWebFallback.run(); return; }
        int token = generation;
        showDay();
        busy(true);
        async(token, () -> {
            JSONObject desk = request("GET", ROOT, Collections.emptyMap(), null, null);
            JSONObject p = desk.getJSONObject("prefs");
            return new Preferences(TimeZone.getTimeZone(p.getString("tz")), p.getInt("default_reminder_min"));
        }, p -> {
            zone = p.zone;
            defaultReminder = p.reminder;
            day = midnight(System.currentTimeMillis(), zone);
            refresh();
        });
    }

    @Override public void onHide() {
        visible = false;
        generation++;
        if (dialog != null) dialog.dismiss();
        if (items != null) items.submitList(Collections.emptyList());
    }

    void shutdown() { onHide(); io.shutdownNow(); }
    private static final class Preferences {
        final TimeZone zone; final int reminder;
        Preferences(TimeZone zone, int reminder) { this.zone = zone; this.reminder = reminder; }
    }

    private <T> void async(int token, Work<T> work, java.util.function.Consumer<T> done) {
        io.execute(() -> {
            if (token != generation) return;
            try {
                T result = work.run();
                main.post(() -> { if (valid(token)) done.accept(result); });
            } catch (Exception fail) {
                main.post(() -> {
                    if (!valid(token)) return;
                    busy(false);
                    openWebFallback.run();  // Includes 401 -> existing signed-out web flow; no alternate credential.
                });
            }
        });
    }

    private boolean valid(int token) { return visible && token == generation && !activity.isFinishing() && !activity.isDestroyed(); }
    private interface Work<T> { T run() throws Exception; }

    private JSONObject request(String method, String path, Map<String, String> query, JSONObject body,
                               java.util.function.Consumer<JSONObject> fresh) throws Exception {
        if (repository == null) repository = new NativeCalendarRepository(activity.getCacheDir(),
                () -> CookieManager.getInstance().getCookie(NativeCalendarContract.ORIGIN));
        return repository.request(method, path, query, body, ua, fresh);
    }

    private void refresh() {
        int token = ++generation;
        long from = day;
        long until = addDays(from, 1, zone);
        showDay();
        busy(true);
        status.setText(R.string.native_cal_loading);
        items.submitList(Collections.emptyList());
        async(token, () -> {
            JSONObject json = request("GET", EVENTS, interval(from, until), null, cache -> {
                try {
                    List<Event> parsed = events(cache.getJSONArray("events"));
                    main.post(() -> { if (valid(token)) render(parsed, true); });
                } catch (Exception malformed) { /* fall back to the live response */ }
            });
            return events(json.getJSONArray("events"));
        }, data -> render(data, false));
    }

    private void render(List<Event> data, boolean freshCache) {
        items.submitList(data);
        if (!freshCache) busy(false);
        status.setText(data.isEmpty() ? R.string.native_cal_empty : freshCache ? R.string.native_cal_refreshing : R.string.native_cal_list);
    }

    private void busy(boolean value) {
        busy = value;
        if (panel != null) for (View view : new View[] {createButton, freeButton, previousButton, dayButton, nextButton}) view.setEnabled(!value);
    }

    private void showFree() {
        long from = day, until = addDays(day, 1, zone);
        busy(true);
        async(generation, () -> {
            Map<String, String> query = interval(from, until);
            query.put("duration_min", "60");
            query.put("tz", zone.getID());
            JSONObject json = request("GET", FREE, query, null, null);
            JSONArray data = json.getJSONArray("windows");
            List<long[]> windows = new ArrayList<>();
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.getJSONObject(i);
                windows.add(new long[]{ NativeCalendarContract.parseTime(item.getString("startsAt")),
                        NativeCalendarContract.parseTime(item.getString("endsAt")) });
            }
            return windows;
        }, windows -> {
            busy(false);
            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPaddingRelative(dp(16), 0, dp(16), 0);
            ScrollView scroll = new ScrollView(activity);
            scroll.addView(column);
            RecyclerView list = new RecyclerView(activity);
            list.setLayoutManager(new LinearLayoutManager(activity));
            list.setNestedScrollingEnabled(true);
            list.setItemAnimator(null);
            List<Event> slots = new ArrayList<>();
            for (long[] w : windows) slots.add(new Event("", "", w[0], w[1], false, false, -1, false));
            if (slots.isEmpty()) column.addView(label(str(R.string.native_cal_none_free), 16, palette.fg));
            else {
                TextRows text = new TextRows();
                list.setAdapter(text);
                text.submitList(slots);
            }
            dialog = new AlertDialog.Builder(activity).setTitle(R.string.native_cal_free)
                    .setView(slots.isEmpty() ? scroll : list).setNegativeButton(R.string.native_cal_close, null).show();
        });
    }

    private void inspect(Event selected) {
        if (busy) return;
        if (selected.recurs || selected.allDay) { openWebFallback.run(); return; }
        busy(true);
        async(generation, () -> Event.parse(request("GET", EVENTS + "/" + selected.id,
                Collections.emptyMap(), null, null), true), detail -> {
            busy(false);
            if (detail.recurs || detail.allDay || !detail.canEditReminder) { openWebFallback.run(); return; }
            editor(detail, selected.start);
        });
    }

    private void editor(Event event, long oldStart) {
        if (busy) return;
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPaddingRelative(dp(22), dp(8), dp(22), dp(8));
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(col);
        TextView nameLabel = label(str(R.string.native_cal_name), 14, palette.muted);
        EditText title = new EditText(activity);
        title.setId(View.generateViewId());
        title.setSingleLine();
        title.setMinHeight(dp(48));
        title.setFilters(new InputFilter[] {new InputFilter.LengthFilter(200)});
        nameLabel.setLabelFor(title.getId());
        col.addView(nameLabel);
        col.addView(title);
        long start = event != null ? event.start : Math.max(day + 9 * 3600_000L, day == midnight(System.currentTimeMillis(), zone) ?
                (System.currentTimeMillis() / 900_000L + 1) * 900_000L : day);
        long[] dates = {start, event == null ? start + 3600_000L : event.end};
        if (event != null) title.setText(event.title);

        for (int i = 0; i < dates.length; i++) {
            final int index = i;
            Button change = button(editTime(index, dates[index]), v -> {
                Calendar c = date(dates[index], zone);
                new DatePickerDialog(activity, (picker, y, m, d) -> new TimePickerDialog(activity, (time, h, min) -> {
                    Calendar value = date(dates[index], zone);
                    value.set(y, m, d, h, min, 0);
                    value.set(Calendar.MILLISECOND, 0);
                    dates[index] = value.getTimeInMillis();
                    ((Button)v).setText(editTime(index, dates[index]));
                }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                android.text.format.DateFormat.is24HourFormat(activity)).show(),
                    c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
            });
            col.addView(change);
        }
        Spinner reminder = new Spinner(activity);
        reminder.setId(View.generateViewId());
        reminder.setMinimumHeight(dp(48));
        TextView reminderLabel = label(str(R.string.native_cal_reminder), 14, palette.muted);
        reminderLabel.setLabelFor(reminder.getId());
        col.addView(reminderLabel);
        col.addView(reminder);
        String[] labels = new String[MIN.length];
        for (int j = 0; j < MIN.length; j++) labels[j] = MIN[j] < 0 ? str(R.string.native_cal_no_reminder)
                : activity.getString(R.string.native_cal_min_before, MIN[j]);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        reminder.setAdapter(adapter);
        int originalReminder = event == null ? defaultReminder : event.reminder;
        for (int i = 0; i < MIN.length; i++) if (MIN[i] == originalReminder) reminder.setSelection(i);

        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(event == null ? R.string.native_cal_new : R.string.native_cal_edit).setView(scroll)
                .setNegativeButton(R.string.native_cal_close, null).setPositiveButton(R.string.native_cal_save, null);
        if (event != null) builder.setNeutralButton(R.string.native_cal_delete, (outer, which) -> confirmDelete(event));
        dialog = builder.show();
        AlertDialog current = dialog;
        current.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = title.getText().toString().trim();
            if (text.isEmpty()) { title.setError(str(R.string.native_cal_need_name)); return; }
            if (dates[1] <= dates[0]) {
                Toast.makeText(activity, R.string.native_cal_invalid_time, Toast.LENGTH_SHORT).show(); return;
            }
            current.dismiss();
            int minutes = MIN[reminder.getSelectedItemPosition()];
            save(event, oldStart, text, dates[0], dates[1], minutes);
        });
    }

    private void save(Event event, long oldStart, String title, long start, long end, int minutes) {
        busy(true);
        async(generation, () -> {
            JSONObject body = new JSONObject().put("title", title)
                    .put("starts_at", NativeCalendarContract.iso(start)).put("ends_at", NativeCalendarContract.iso(end));
            if (event == null) body.put("tz", zone.getID());
            if (event == null || event.reminder != minutes) {
                body.put("reminders", minutes < 0 ? new JSONArray() : new JSONArray().put(new JSONObject()
                        .put("minutes_before", minutes).put("remind_in_quiet", event != null && event.quiet)));
            }
            JSONObject result = request(event == null ? "POST" : "PATCH", event == null ? EVENTS : EVENTS + "/" + event.id,
                    Collections.emptyMap(), body, null);
            String id = result.getString("id");
            if (event != null) Reminders.cancel(activity, NativeCalendarContract.reminderId(event.id, oldStart));
            if (minutes >= 0) schedule(id, title, result.getString("startsAt"), minutes);
            return id;
        }, ignored -> refresh());
    }

    private void schedule(String id, String title, String reportedStart, int minutes) {
        try {
            if (!NativeCalendarContract.eventId(id)) return;
            long start = NativeCalendarContract.parseTime(reportedStart);
            long fire = start - minutes * 60_000L;
            String reminderId = NativeCalendarContract.reminderId(id, start);
            if (!ReminderPolicy.validId(reminderId) || fire <= System.currentTimeMillis()
                    || !ReminderPolicy.validTime(fire, System.currentTimeMillis(), Reminders.MAX_AHEAD_MS)) return;
            Reminders.schedule(activity, new JSONObject().put("id", reminderId).put("at", fire)
                    .put("title", title).put("channel", AppNotifier.CH_CALENDAR)
                    .put("url", NativeCalendarContract.WEB + "&event=" + id).toString());
        } catch (Exception ignored) { /* server reminders remain authoritative */ }
    }

    private void confirmDelete(Event event) {
        dialog = new AlertDialog.Builder(activity).setTitle(R.string.native_cal_delete_question)
                .setMessage(event.title).setNegativeButton(R.string.native_cal_close, null)
                .setPositiveButton(R.string.native_cal_delete, (d, which) -> {
                    busy(true);
                    async(generation, () -> {
                        JSONObject result = request("DELETE", EVENTS + "/" + event.id, Collections.emptyMap(), null, null);
                        if (!result.optBoolean("ok")) throw new java.io.IOException("Calendar deletion not confirmed");
                        Reminders.cancel(activity, NativeCalendarContract.reminderId(event.id, event.start));
                        return true;
                    }, ignored -> refresh());
                }).show();
    }

    private static final class Event {
        final String id, title;
        final long start, end;
        final boolean allDay, recurs, quiet, canEditReminder;
        final int reminder;

        Event(String id, String title, long start, long end, boolean allDay, boolean recurs, int reminder, boolean quiet) {
            this(id, title, start, end, allDay, recurs, reminder, quiet, true);
        }
        Event(String id, String title, long start, long end, boolean allDay, boolean recurs, int reminder, boolean quiet, boolean canEditReminder) {
            this.id = id; this.title = title; this.start = start; this.end = end;
            this.allDay = allDay; this.recurs = recurs; this.reminder = reminder; this.quiet = quiet; this.canEditReminder = canEditReminder;
        }
        static Event parse(JSONObject row, boolean detail) throws Exception {
            String id = row.getString("id");
            if (!NativeCalendarContract.eventId(id)) throw new IllegalArgumentException("Invalid calendar ID");
            long start = NativeCalendarContract.parseTime(row.getString("startsAt"));
            long end = NativeCalendarContract.parseTime(row.getString("endsAt"));
            if (end <= start) throw new IllegalArgumentException("Invalid event interval");
            JSONArray reminders = detail ? row.getJSONArray("reminders") : null;
            JSONObject first = reminders == null || reminders.length() != 1 ? null : reminders.optJSONObject(0);
            return new Event(id, row.getString("title"), start, end, row.optBoolean("allDay"),
                    !row.isNull("rrule") && !row.optString("rrule").isEmpty(),
                    first == null ? -1 : first.getInt("minutesBefore"),
                    first != null && first.optBoolean("remindInQuiet"),
                    reminders == null || reminders.length() <= 1);
        }
    }

    private static List<Event> events(JSONArray rows) throws Exception {
        List<Event> out = new ArrayList<>(rows.length());
        for (int i = 0; i < rows.length(); i++) out.add(Event.parse(rows.getJSONObject(i), false));
        out.sort(Comparator.comparingLong(e -> e.start));
        return out;
    }

    private static final DiffUtil.ItemCallback<Event> DIFF = new DiffUtil.ItemCallback<Event>() {
        @Override public boolean areItemsTheSame(Event a, Event b) { return a.id.equals(b.id) && a.start == b.start; }
        @Override public boolean areContentsTheSame(Event a, Event b) {
            return a.end == b.end && a.title.equals(b.title) && a.allDay == b.allDay && a.recurs == b.recurs;
        }
    };

    private final class Rows extends ListAdapter<Event, Holder> {
        Rows() { super(DIFF); }
        @Override public Holder onCreateViewHolder(ViewGroup parent, int type) {
            return new Holder(button("", v -> {}));
        }
        @Override public void onBindViewHolder(Holder holder, int position) {
            Event event = getItem(position);
            holder.text.setText(event.title + "\n" + (event.allDay ? str(R.string.native_cal_all_day) : dateRange(event.start, event.end)));
            holder.text.setOnClickListener(v -> inspect(event));
        }
    }

    private final class TextRows extends ListAdapter<Event, Holder> {
        TextRows() { super(DIFF); }
        @Override public Holder onCreateViewHolder(ViewGroup parent, int type) {
            TextView item = new TextView(activity);
            item.setMinHeight(dp(48));
            item.setPaddingRelative(dp(18), dp(10), dp(18), dp(10));
            return new Holder(item);
        }
        @Override public void onBindViewHolder(Holder holder, int position) {
            Event slot = getItem(position);
            holder.text.setText(dateRange(slot.start, slot.end));
        }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final TextView text;
        Holder(TextView text) { super(text); this.text = text; }
    }

    private void chooseDate() {
        Calendar c = date(day, zone);
        new DatePickerDialog(activity, (v, y, month, date) -> {
            Calendar chosen = date(day, zone);
            chosen.set(y, month, date);
            day = midnight(chosen.getTimeInMillis(), zone);
            refresh();
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
    }
    private void step(int amount) { day = addDays(day, amount, zone); refresh(); }
    private void showDay() { dayButton.setText(format(DateFormat.getDateInstance(DateFormat.MEDIUM), day)); }

    private String editTime(int index, long instant) {
        return activity.getString(index == 0 ? R.string.native_cal_start : R.string.native_cal_end,
                format(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT), instant));
    }
    private String dateRange(long a, long b) {
        DateFormat style = midnight(a, zone) == midnight(b, zone) ? DateFormat.getTimeInstance(DateFormat.SHORT)
                : DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        return activity.getString(R.string.native_cal_range, format(style, a), format(style, b));
    }
    private String format(DateFormat dateFormat, long time) {
        dateFormat.setTimeZone(zone);
        return dateFormat.format(new Date(time));
    }
    private static Calendar date(long now, TimeZone zone) {
        Calendar c = Calendar.getInstance(zone);
        c.setTimeInMillis(now);
        return c;
    }
    private static long midnight(long now, TimeZone zone) {
        Calendar c = date(now, zone);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }
    private static long addDays(long now, int days, TimeZone zone) {
        Calendar c = date(now, zone);
        c.add(Calendar.DATE, days);
        return c.getTimeInMillis();
    }
    private static Map<String, String> interval(long from, long to) {
        java.util.HashMap<String, String> query = new java.util.HashMap<>();
        query.put("from", NativeCalendarContract.iso(from));
        query.put("to", NativeCalendarContract.iso(to));
        return query;
    }
    private String str(int id) { return activity.getString(id); }
    private int dp(int n) { return palette.dp(n); }
    private LinearLayout row() { LinearLayout r = new LinearLayout(activity); r.setOrientation(LinearLayout.HORIZONTAL); return r; }
    private TextView label(String message, int size, int color) { return palette.text(message, size, color, false); }
    private Button button(String title, View.OnClickListener listener) {
        Button b = new Button(activity);
        b.setAllCaps(false);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setText(title);
        b.setTextColor(palette.fg);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(palette.light ? 0x221C1B19 : 0x33F4F2EE),
                palette.round(palette.card, 14), palette.round(android.graphics.Color.WHITE, 14)));
        b.setPaddingRelative(dp(12), dp(8), dp(12), dp(8));
        b.setOnClickListener(listener);
        return b;
    }
}
