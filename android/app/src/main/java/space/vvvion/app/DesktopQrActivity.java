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
public final class DesktopQrActivity extends ComponentActivity {
    private final DesktopQrFlow flow = new DesktopQrFlow();
    private FrameLayout root;
    private DecoratedBarcodeView scanner;
    private VvDialog palette;
    private Call pending;
    private boolean resumed;
    private String inspectedBearer;
    private String accountName;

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
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        palette = new VvDialog(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(palette.card);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets safe = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            return insets;
        });
        setContentView(root);
        ViewCompat.requestApplyInsets(root);
        if (session() == null) { showSignIn(); return; }
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            showPanel("Камера недоступна", "На этом устройстве нет камеры для сканирования QR-кода.",
                    "Закрыть", this::finish, false);
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            if (flow.permissionResult(true)) showScanner();
        } else {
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

    private void clearScreen() {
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
        LinearLayout row = column();
        row.addView(palette.text("Вход на компьютере", 22, palette.fg, true));
        TextView hint = palette.text("Откройте QR-код в VVVion Space на компьютере и наведите камеру.",
                15, palette.muted, false);
        hint.setPadding(0, palette.dp(10), 0, palette.dp(14));
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        row.addView(hint);
        scanner = new DecoratedBarcodeView(this);
        scanner.setStatusText("");
        scanner.getBarcodeView().setDecoderFactory(new DefaultDecoderFactory(Collections.singletonList(BarcodeFormat.QR_CODE)));
        row.addView(scanner, new LinearLayout.LayoutParams(-1, 0, 1f));
        button(row, "Отмена", false, this::finish);
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));
        scanner.decodeContinuous((BarcodeResult result) -> {
            if (!resumed || !flow.isScanning() || isFinishing() || isDestroyed()) return;
            if (!flow.frame(result.getText())) {
                String invalid = "Это не код входа в VVVion Space. Покажите QR-код с компьютера.";
                if (!invalid.contentEquals(hint.getText())) hint.setText(invalid);
                return;
            }
            scanner.pause();
            inspect();
        });
        if (resumed) scanner.resume();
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
        clearScreen();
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
        if (action != null) button(panel, actionTitle, true, action);
        else panel.addView(new ProgressBar(this), new LinearLayout.LayoutParams(palette.dp(36), palette.dp(36)));
        if (cancel) button(panel, "Отмена", false, this::finish);
        scroller.addView(panel, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroller, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showConfirm() {
        showPanel("Подтверждение входа",
                "Сверьте код с компьютером, в который входите:\n\n" + flow.displayCode()
                        + "\n\nАккаунт: " + accountName,
                "Разрешить вход", this::approve, true);
    }

    private void showSignIn() {
        inspectedBearer = null;
        accountName = null;
        flow.cancel();
        showPanel("Сначала войдите в аккаунт",
                "Войдите в существующий аккаунт VVVion Space на Android, затем снова откройте «Вход на компьютере».",
                "Вернуться в приложение", this::finish, false);
    }

    private void inspect() {
        if (!flow.inspectRetryAllowed() || pending != null || isFinishing() || isDestroyed()) return;
        inspectedBearer = session();
        accountName = null;
        if (inspectedBearer == null) { showSignIn(); return; }
        showPanel("Проверка кода", "Проверяем код входа с компьютера.", null, null, true);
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
                    showConfirm();
                    return;
                }
            } else if (flow.isApproving() && Boolean.TRUE.equals(json.opt("approved"))) {
                flow.cancel();
                inspectedBearer = null;
                accountName = null;
                showPanel("Вход подтверждён", "Откройте VVVion Space на компьютере.",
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
                showPanel("Код истёк или уже использован", "Откройте новый QR-код на компьютере.",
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
