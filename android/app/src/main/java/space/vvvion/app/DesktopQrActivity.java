package space.vvvion.app;

import android.Manifest;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.zxing.BarcodeFormat;
import com.journeyapps.barcodescanner.BarcodeResult;
import com.journeyapps.barcodescanner.DecoratedBarcodeView;
import com.journeyapps.barcodescanner.DefaultDecoderFactory;
import java.io.IOException;
import java.util.Collections;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Response;
import org.json.JSONException;
import org.json.JSONObject;

/** Only reachable from the app's settings. Scanning can never approve a login. */
public final class DesktopQrActivity extends OwnScreen {
    private final DesktopQrFlow flow = new DesktopQrFlow();
    private FrameLayout root;
    private DecoratedBarcodeView scanner;
    private VvDialog palette;
    private Call pending;
    private boolean resumed;
    private String inspectedBearer;
    private String accountName;
    /** Where the person signs in, as the server saw it: "Chrome, Windows". */
    private String device = "";
    private androidx.core.graphics.Insets inset = androidx.core.graphics.Insets.NONE;
    private QrFrameView frame;
    private View safeArea;
    private boolean torch;

    private final androidx.activity.result.ActivityResultLauncher<String> cameraPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (isFinishing() || isDestroyed()) return;
                if (flow.permissionResult(granted)) showScanner();
                else showPanel("Камера недоступна",
                        "Чтобы отсканировать QR-код, разрешите доступ к камере в настройках Android.",
                        "Закрыть", this::finish, false);
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(0);
        getWindow().setNavigationBarColor(0);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        palette = new VvDialog(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(palette.card);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            // The camera runs under the bars, the panels keep clear of them.
            inset = safe;
            place();
            return insets;
        });
        setContentView(root);
        ViewCompat.requestApplyInsets(root);
        if (session() == null) { showSignIn(); return; }
        DesktopQrClient.warm();
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            showPanel("Камера недоступна", "На этом устройстве нет камеры для сканирования QR-кода.",
                    "Закрыть", this::finish, false);
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            if (flow.permissionResult(true)) showScanner();
        } else {
            AppLock.errand();
            cameraPermission.launch(Manifest.permission.CAMERA);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (scanner != null && flow.isScanning()) scanner.resume();
    }

    @Override protected void onPause() {
        resumed = false;
        if (scanner != null) scanner.pause();
        super.onPause();
    }

    @Override protected void onDestroy() {
        flow.cancel();
        inspectedBearer = null;
        accountName = null;
        if (pending != null) { pending.cancel(); pending = null; }
        if (scanner != null) { scanner.pause(); scanner = null; }
        super.onDestroy();
    }

    @Override public void finish() {
        flow.cancel();
        inspectedBearer = null;
        accountName = null;
        if (pending != null) { pending.cancel(); pending = null; }
        super.finish();
    }

    private static String session() {
        try {
            return DesktopQrProtocol.sessionBearer(
                    CookieManager.getInstance().getCookie(DesktopQrProtocol.ORIGIN));
        } catch (RuntimeException ignored) { return null; }
    }

    private void place() { if (safeArea != null) safeArea.setPadding(inset.left, inset.top, inset.right, inset.bottom); }

    private void bars(boolean dark) {
        androidx.core.view.WindowInsetsControllerCompat c = androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.setAppearanceLightStatusBars(!dark && palette.light);
        c.setAppearanceLightNavigationBars(!dark && palette.light);
    }

    private void clearScreen() {
        if (frame != null) { frame.stop(); frame = null; }
        torch = false;
        if (scanner != null) { scanner.pause(); scanner = null; }
        root.removeAllViews();
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(palette.dp(20), palette.dp(18), palette.dp(20), palette.dp(18));
        return layout;
    }

    private void showScanner() {
        if (!flow.isScanning()) return;
        clearScreen();
        bars(true);
        root.setBackgroundColor(android.graphics.Color.BLACK);
        scanner = new DecoratedBarcodeView(this);
        scanner.setStatusText("");
        scanner.getViewFinder().setVisibility(View.GONE);
        scanner.getBarcodeView().setDecoderFactory(new DefaultDecoderFactory(Collections.singletonList(BarcodeFormat.QR_CODE)));
        // The whole picture is read, not only the frame: the code is caught while the phone is still moving.
        scanner.getBarcodeView().setPreviewScalingStrategy(new com.journeyapps.barcodescanner.camera.CenterCropStrategy());
        scanner.getBarcodeView().setMarginFraction(0d);
        com.journeyapps.barcodescanner.camera.CameraSettings camera = scanner.getBarcodeView().getCameraSettings();
        camera.setContinuousFocusEnabled(true);
        root.addView(scanner, new FrameLayout.LayoutParams(-1, -1));
        frame = new QrFrameView(this, !palette.animationsOff());
        root.addView(frame, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout chrome = new FrameLayout(this);
        safeArea = chrome;
        chrome.addView(icon(R.drawable.ic_at_close, R.string.at_close, v -> finish()), corner(Gravity.START));
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            android.widget.ImageButton light = icon(R.drawable.ic_at_flash_off, R.string.qr_light_on, null);
            light.setOnClickListener(v -> {
                if (scanner == null) return;
                torch = !torch;
                if (torch) scanner.setTorchOn(); else scanner.setTorchOff();
                light.setImageResource(torch ? R.drawable.ic_at_flash : R.drawable.ic_at_flash_off);
                light.setContentDescription(getString(torch ? R.string.qr_light_off : R.string.qr_light_on));
            });
            chrome.addView(light, corner(Gravity.END));
        }
        TextView title = palette.text(getString(R.string.qr_title), 22, android.graphics.Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tp.topMargin = palette.dp(84);
        chrome.addView(title, tp);
        TextView hint = palette.text(getString(R.string.qr_hint), 15, 0xFFE6E2EE, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(palette.dp(18), palette.dp(12), palette.dp(18), palette.dp(12));
        hint.setBackground(palette.round(0x99101014, 22));
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hp.setMargins(palette.dp(24), 0, palette.dp(24), palette.dp(56));
        chrome.addView(hint, hp);
        root.addView(chrome, new FrameLayout.LayoutParams(-1, -1));
        place();
        scanner.decodeContinuous((BarcodeResult result) -> {
            if (!resumed || !flow.isScanning() || isFinishing() || isDestroyed()) return;
            if (!flow.frame(result.getText())) {
                String invalid = getString(R.string.qr_invalid);
                if (!invalid.contentEquals(hint.getText())) hint.setText(invalid);
                return;
            }
            scanner.pause();
            root.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
            if (frame != null) frame.found();
            inspect();
        });
        if (resumed) scanner.resume();
    }

    private android.widget.ImageButton icon(int image, int label, View.OnClickListener action) {
        android.widget.ImageButton b = new android.widget.ImageButton(this);
        b.setImageResource(image);
        b.setContentDescription(getString(label));
        b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x40FFFFFF),
                palette.round(0x66000000, 26), palette.round(android.graphics.Color.WHITE, 26)));
        b.setOnClickListener(action);
        return b;
    }

    private FrameLayout.LayoutParams corner(int side) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(palette.dp(52), palette.dp(52), Gravity.TOP | side);
        l.setMargins(palette.dp(12), palette.dp(12), palette.dp(12), 0);
        return l;
    }

    private void button(LinearLayout col, String label, boolean filled, Runnable action) {
        View button = palette.button(label, filled, 15f, palette.muted, action);
        // This is an activity screen, not a VvDialog. Do not use its animated-dismiss behavior.
        button.setOnClickListener(v -> { if (!isFinishing() && !isDestroyed()) action.run(); });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = palette.dp(10);
        col.addView(button, params);
    }

    private void showPanel(String title, String message, String actionTitle, Runnable action, boolean cancel) {
        showPanel(title, message, null, actionTitle, action, cancel);
    }

    private void showPanel(String title, String message, String digits, String actionTitle, Runnable action, boolean cancel) {
        clearScreen();
        bars(false);
        root.setBackgroundColor(palette.card);
        // Scrollable on short/landscape displays and at large font scales.
        android.widget.ScrollView scroller = new android.widget.ScrollView(this);
        scroller.setFillViewport(true);
        LinearLayout panel = column();
        panel.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(palette.text(title, 22, palette.fg, true));
        TextView description = palette.text(message, 16, palette.muted, false);
        description.setPadding(0, palette.dp(14), 0, palette.dp(10));
        description.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(description);
        if (digits != null) panel.addView(digitRow(digits), new LinearLayout.LayoutParams(-1, -2));
        if (action != null) button(panel, actionTitle, true, action);
        else panel.addView(new ProgressBar(this), new LinearLayout.LayoutParams(palette.dp(36), palette.dp(36)));
        if (cancel) button(panel, "Отмена", false, this::finish);
        scroller.addView(panel, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroller, new FrameLayout.LayoutParams(-1, -1));
        safeArea = scroller;
        place();
        if (palette.animationsOff()) return;
        panel.setAlpha(0f);
        panel.setTranslationY(palette.dp(20));
        panel.animate().alpha(1f).translationY(0).setDuration(220).setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
    }

    /** Six separate cells, the same as on the computer: easier to compare at a glance. Read aloud as one number. */
    private View digitRow(String digits) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, palette.dp(12), 0, palette.dp(18));
        row.setContentDescription(digits.replaceAll("(.)", "$1 ").trim());
        for (int i = 0; i < digits.length(); i++) {
            TextView cell = palette.text(digits.substring(i, i + 1), 26, palette.fg, true);
            cell.setGravity(Gravity.CENTER);
            cell.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            android.graphics.drawable.GradientDrawable box = palette.round(palette.light ? 0xFFF1EBE2 : 0xFF1E1E23, 14);
            box.setStroke(palette.dp(1), palette.line);
            cell.setBackground(box);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, palette.dp(58), 1f);
            lp.setMargins(palette.dp(3), 0, palette.dp(i == 2 ? 11 : 3), 0);
            row.addView(cell, lp);
        }
        return row;
    }

    private void showConfirm() {
        showPanel("Подтверждение входа",
                "Аккаунт: " + accountName + (device.isEmpty() ? "" : "\nГде входят: " + device) + "\n\nНа том экране должны быть такие же цифры:", flow.displayCode(),
                "Разрешить вход", this::approve, true);
    }

    private void showSignIn() {
        inspectedBearer = null;
        accountName = null;
        flow.cancel();
        showPanel("Сначала войдите в аккаунт",
                "Войдите в существующий аккаунт VVVion Space на Android, затем снова откройте «Войти на другом экране».",
                "Вернуться в приложение", this::finish, false);
    }

    private void inspect() {
        if (!flow.inspectRetryAllowed() || pending != null || isFinishing() || isDestroyed()) return;
        inspectedBearer = session();
        accountName = null;
        if (inspectedBearer == null) { showSignIn(); return; }
        showPanel("Проверка кода", "Проверяем код с другого экрана.", null, null, true);
        send(DesktopQrClient.Step.INSPECT);
    }

    private void approve() {
        if (pending != null || !flow.approve() || isFinishing() || isDestroyed()) return;
        if (inspectedBearer == null || !inspectedBearer.equals(session())) { showSignIn(); return; }
        showPanel("Подтверждаем вход", "Отправляем подтверждение на сервер.", null, null, true);
        send(DesktopQrClient.Step.APPROVE);
    }

    private void send(DesktopQrClient.Step step) {
        try {
            pending = DesktopQrClient.call(step, inspectedBearer, flow.code(), flow.displayCode());
            pending.enqueue(new Callback() {
                @Override public void onFailure(@NonNull Call call, @NonNull IOException ignored) {
                    runOnUiThread(() -> onResult(call, step, 0, null));
                }

                @Override public void onResponse(@NonNull Call call, @NonNull Response response) {
                    final int status = response.code();
                    JSONObject json = null;
                    try (Response closed = response) {
                        if (closed.isSuccessful()) json = DesktopQrClient.read(closed);
                    } catch (IOException | JSONException ignored) {}
                    final JSONObject payload = json;
                    runOnUiThread(() -> onResult(call, step, status, payload));
                }
            });
        } catch (JSONException | IllegalArgumentException ignored) {
            pending = null;
            showError(step, DesktopQrProtocol.Error.RETRY);
        }
    }

    private void onResult(Call call, DesktopQrClient.Step step, int status, JSONObject json) {
        if (pending != call || isFinishing() || isDestroyed()) return;
        pending = null;
        if (json != null) {
            if (step == DesktopQrClient.Step.INSPECT) {
                Object display = json.opt("displayCode");
                Object account = json.opt("accountName");
                if (account instanceof String && !((String) account).trim().isEmpty()
                        && ((String) account).length() <= 256 && display instanceof String
                        && flow.inspected((String) display)) {
                    if (!inspectedBearer.equals(session())) { showSignIn(); return; }
                    accountName = ((String) account).replaceAll("[\\p{Cntrl}\\u202A-\\u202E\\u2066-\\u2069]", " ").trim();
                    device = NotifySpec.clean(json.optString("device").replaceAll("[\\u202A-\\u202E\\u2066-\\u2069]", " "), 60);
                    showConfirm();
                    return;
                }
            } else if (flow.isApproving() && Boolean.TRUE.equals(json.opt("approved"))) {
                flow.cancel();
                inspectedBearer = null;
                accountName = null;
                root.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                showPanel("Вход подтверждён", "Вернитесь к тому экрану: он уже открывает VVVion Space.",
                        "Готово", this::finish, false);
                return;
            }
        }
        showError(step, DesktopQrProtocol.Error.forHttp(status));
    }

    private void showError(DesktopQrClient.Step step, DesktopQrProtocol.Error error) {
        switch (error) {
            case SIGN_IN:
                showSignIn();
                break;
            case EXPIRED:
                inspectedBearer = null;
                accountName = null;
                showPanel("Код истёк или уже использован", "Обновите QR-код на том экране и отсканируйте снова.",
                        "Вернуться к сканеру", () -> { flow.resetScanner(); showScanner(); }, true);
                break;
            case RATE_LIMIT:
                showPanel("Слишком много попыток", "Повторите через минуту с новым QR-кодом.",
                        "Закрыть", this::finish, false);
                break;
            default:
                showPanel("Не удалось связаться с сервером", "Проверьте интернет и попробуйте ещё раз.",
                        "Повторить", () -> {
                            if (step == DesktopQrClient.Step.INSPECT) inspect();
                            else if (flow.retryApprove()) showConfirm();
                        }, true);
        }
    }

    // Never save the QR challenge, account name or bearer in saved instance state.
    @Override public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        ViewCompat.requestApplyInsets(root);
    }
}
