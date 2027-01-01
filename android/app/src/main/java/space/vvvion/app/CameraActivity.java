package space.vvvion.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.OrientationEventListener;
import android.view.ScaleGestureDetector;
import android.view.Surface;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.FocusMeteringAction;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.core.ZoomState;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import com.google.common.util.concurrent.ListenableFuture;
import java.io.File;

/** A photo right in the app: shoot, look, attach. The result is one file of {@link CaptureProvider}; nothing goes to the gallery. */
public final class CameraActivity extends OwnScreen {
    private static final int BLACK = Color.BLACK;
    private VvDialog p;
    private FrameLayout root;
    private PreviewView view;
    private View shade;
    private LinearLayout controls, review;
    private ImageView shot;
    private ImageButton flash, flip;
    private View shutter;
    private ProcessCameraProvider provider;
    private ImageCapture capture;
    private Camera camera;
    private OrientationEventListener turn;
    private boolean front, busy;
    private int flashMode = ImageCapture.FLASH_MODE_OFF;
    private File file;

    private final ActivityResultLauncher<String> permission =
        registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> { if (ok) start(); else notice(R.string.cam_denied, true); });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        p = new VvDialog(this);
        getWindow().setStatusBarColor(BLACK);
        getWindow().setNavigationBarColor(BLACK);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightStatusBars(false);
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightNavigationBars(false);
        root = new FrameLayout(this);
        root.setBackgroundColor(BLACK);
        view = new PreviewView(this);
        view.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        root.addView(view, new FrameLayout.LayoutParams(-1, -1));
        shot = new ImageView(this);
        shot.setBackgroundColor(BLACK);
        shot.setScaleType(ImageView.ScaleType.FIT_CENTER);
        shot.setVisibility(View.GONE);
        root.addView(shot, new FrameLayout.LayoutParams(-1, -1));
        shade = new View(this);
        shade.setBackgroundColor(BLACK);
        shade.setAlpha(0f);
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout chrome = new FrameLayout(this);
        chrome.addView(round(R.drawable.ic_at_close, R.string.at_close, v -> finish()), at(Gravity.TOP | Gravity.START, 12, 12));
        flash = round(R.drawable.ic_at_flash_off, R.string.cam_flash_on, v -> toggleFlash());
        flash.setVisibility(View.GONE);
        chrome.addView(flash, at(Gravity.TOP | Gravity.END, 12, 12));

        controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        View space = new View(this);
        controls.addView(space, new LinearLayout.LayoutParams(p.dp(52), p.dp(52)));
        shutter = new View(this);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.WHITE);
        ring.setStroke(p.dp(5), 0x80000000);
        shutter.setBackground(ring);
        shutter.setForeground(ringEdge());
        shutter.setContentDescription(getString(R.string.cam_shoot));
        shutter.setFocusable(true);
        shutter.setOnClickListener(v -> shoot());
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(p.dp(78), p.dp(78));
        sp.setMargins(p.dp(44), 0, p.dp(44), 0);
        controls.addView(shutter, sp);
        flip = round(R.drawable.ic_at_flip, R.string.cam_flip, v -> { front = !front; v.animate().rotationBy(180).setDuration(260).start(); bind(); });
        flip.setVisibility(View.INVISIBLE);
        controls.addView(flip, new LinearLayout.LayoutParams(p.dp(52), p.dp(52)));
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        cp.bottomMargin = p.dp(28);
        chrome.addView(controls, cp);

        review = new LinearLayout(this);
        review.setPadding(p.dp(16), 0, p.dp(16), p.dp(20));
        TextView again = label(R.string.cam_again, false);
        again.setOnClickListener(v -> retake());
        TextView use = label(R.string.cam_use, true);
        use.setOnClickListener(v -> done());
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, p.dp(54), 1f);
        half.setMarginEnd(p.dp(10));
        review.addView(again, half);
        review.addView(use, new LinearLayout.LayoutParams(0, p.dp(54), 1f));
        review.setVisibility(View.GONE);
        chrome.addView(review, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        root.addView(chrome, new FrameLayout.LayoutParams(-1, -1));

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, ins) -> {
            Insets s = ins.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            chrome.setPadding(s.left, s.top, s.right, s.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        setContentView(root);
        ScaleGestureDetector zoom = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(@NonNull ScaleGestureDetector d) {
                ZoomState z = camera == null ? null : camera.getCameraInfo().getZoomState().getValue();
                if (z != null) camera.getCameraControl().setZoomRatio(Math.max(z.getMinZoomRatio(), Math.min(z.getMaxZoomRatio(), z.getZoomRatio() * d.getScaleFactor())));
                return true;
            }
        });
        view.setOnTouchListener((v, e) -> {
            zoom.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_UP && !zoom.isInProgress() && e.getEventTime() - e.getDownTime() < 250 && camera != null) {
                v.performClick();
                camera.getCameraControl().startFocusAndMetering(
                    new FocusMeteringAction.Builder(view.getMeteringPointFactory().createPoint(e.getX(), e.getY())).build());
            }
            return true;
        });
        turn = new OrientationEventListener(this) {
            @Override public void onOrientationChanged(int angle) {
                if (angle == ORIENTATION_UNKNOWN || capture == null) return;
                capture.setTargetRotation(angle >= 45 && angle < 135 ? Surface.ROTATION_270 : angle >= 135 && angle < 225 ? Surface.ROTATION_180
                    : angle >= 225 && angle < 315 ? Surface.ROTATION_90 : Surface.ROTATION_0);
            }
        };
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start();
        else { AppLock.errand(); permission.launch(Manifest.permission.CAMERA); }
    }

    private GradientDrawable ringEdge() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setStroke(p.dp(3), Color.WHITE);
        return d;
    }

    private ImageButton round(int icon, int label, View.OnClickListener action) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(icon);
        b.setContentDescription(getString(label));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x40FFFFFF), p.round(0x66000000, 26), p.round(Color.WHITE, 26)));
        b.setOnClickListener(action);
        return b;
    }

    private TextView label(int text, boolean filled) {
        TextView t = p.text(getString(text), 16, filled ? 0xFF1B1526 : Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33000000), p.round(filled ? 0xFFC4B5E8 : 0x99202024, 18), p.round(Color.WHITE, 18)));
        t.setFocusable(true);
        return t;
    }

    private FrameLayout.LayoutParams at(int gravity, int x, int y) {
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(p.dp(52), p.dp(52), gravity);
        l.setMargins(p.dp(x), p.dp(y), p.dp(x), p.dp(y));
        return l;
    }

    private void start() {
        ListenableFuture<ProcessCameraProvider> ready = ProcessCameraProvider.getInstance(this);
        ready.addListener(() -> {
            if (isFinishing() || isDestroyed()) return;
            try {
                provider = ready.get();
                boolean back = provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA), face = provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA);
                if (!back) front = true;
                flip.setVisibility(back && face ? View.VISIBLE : View.INVISIBLE);
                bind();
            } catch (Exception e) { notice(R.string.cam_failed, false); }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bind() {
        if (provider == null) return;
        try {
            Preview preview = new Preview.Builder().build();
            preview.setSurfaceProvider(view.getSurfaceProvider());
            // About 5 MP: enough to read a page of text, several times lighter to upload than a full-size photo.
            ResolutionSelector size = new ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(new ResolutionStrategy(new Size(2560, 1920), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
                .build();
            capture = new ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setResolutionSelector(size).setFlashMode(flashMode).setJpegQuality(88).build();
            provider.unbindAll();
            camera = provider.bindToLifecycle(this, front ? CameraSelector.DEFAULT_FRONT_CAMERA : CameraSelector.DEFAULT_BACK_CAMERA, preview, capture);
            flash.setVisibility(camera.getCameraInfo().hasFlashUnit() ? View.VISIBLE : View.GONE);
        } catch (Exception e) { notice(R.string.cam_failed, false); }
    }

    private void toggleFlash() {
        boolean on = flashMode != ImageCapture.FLASH_MODE_ON;
        flashMode = on ? ImageCapture.FLASH_MODE_ON : ImageCapture.FLASH_MODE_OFF;
        if (capture != null) capture.setFlashMode(flashMode);
        flash.setImageResource(on ? R.drawable.ic_at_flash : R.drawable.ic_at_flash_off);
        flash.setContentDescription(getString(on ? R.string.cam_flash_off : R.string.cam_flash_on));
    }

    private void shoot() {
        if (busy || capture == null || shot.getVisibility() == View.VISIBLE) return;
        busy = true;
        shutter.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        if (!p.animationsOff()) {
            shutter.animate().scaleX(.86f).scaleY(.86f).setDuration(70).withEndAction(() -> shutter.animate().scaleX(1f).scaleY(1f).setDuration(160).start()).start();
            shade.animate().alpha(.7f).setDuration(40).withEndAction(() -> shade.animate().alpha(0f).setDuration(140).start()).start();
        }
        File target = CaptureProvider.newFile(this, "jpg");
        ImageCapture.Metadata meta = new ImageCapture.Metadata();
        meta.setReversedHorizontal(front);
        capture.takePicture(new ImageCapture.OutputFileOptions.Builder(target).setMetadata(meta).build(), ContextCompat.getMainExecutor(this),
            new ImageCapture.OnImageSavedCallback() {
                @Override public void onImageSaved(@NonNull ImageCapture.OutputFileResults r) {
                    busy = false;
                    if (isFinishing() || isDestroyed()) { target.delete(); return; }
                    showShot(target);
                }
                @Override public void onError(@NonNull ImageCaptureException e) {
                    busy = false;
                    target.delete();
                    if (!isFinishing()) android.widget.Toast.makeText(CameraActivity.this, R.string.cam_failed, android.widget.Toast.LENGTH_LONG).show();
                }
            });
    }

    private void showShot(File saved) {
        file = saved;
        new Thread(() -> {
            android.graphics.Bitmap b = null;
            try {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = 2;
                b = android.graphics.BitmapFactory.decodeFile(saved.getPath(), o);
                android.graphics.Matrix m = matrix(new android.media.ExifInterface(saved.getPath())
                    .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL));
                if (b != null && !m.isIdentity()) b = android.graphics.Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            } catch (Exception | OutOfMemoryError ignored) {}
            final android.graphics.Bitmap ready = b;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || file != saved) return;
                shot.setImageBitmap(ready);
                swap(true);
            });
        }, "vv-shot").start();
    }

    static android.graphics.Matrix matrix(int exif) {
        android.graphics.Matrix m = new android.graphics.Matrix();
        switch (exif) {
            case android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.setScale(-1, 1); break;
            case android.media.ExifInterface.ORIENTATION_ROTATE_180: m.setRotate(180); break;
            case android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL: m.setScale(1, -1); break;
            case android.media.ExifInterface.ORIENTATION_TRANSPOSE: m.setRotate(90); m.postScale(-1, 1); break;
            case android.media.ExifInterface.ORIENTATION_ROTATE_90: m.setRotate(90); break;
            case android.media.ExifInterface.ORIENTATION_TRANSVERSE: m.setRotate(-90); m.postScale(-1, 1); break;
            case android.media.ExifInterface.ORIENTATION_ROTATE_270: m.setRotate(-90); break;
            default: break;
        }
        return m;
    }

    private void swap(boolean reviewing) {
        shot.setVisibility(reviewing ? View.VISIBLE : View.GONE);
        review.setVisibility(reviewing ? View.VISIBLE : View.GONE);
        controls.setVisibility(reviewing ? View.GONE : View.VISIBLE);
        flash.setVisibility(!reviewing && camera != null && camera.getCameraInfo().hasFlashUnit() ? View.VISIBLE : View.GONE);
        if (!reviewing) { shot.setImageBitmap(null); return; }
        if (p.animationsOff()) return;
        shot.setAlpha(0f);
        shot.animate().alpha(1f).setDuration(160).start();
        review.setAlpha(0f);
        review.setTranslationY(p.dp(24));
        review.animate().alpha(1f).translationY(0).setDuration(220).start();
    }

    private void retake() { File old = file; file = null; if (old != null) old.delete(); swap(false); }

    private void done() {
        if (file == null || file.length() == 0) { retake(); return; }
        Uri uri = CaptureProvider.uriFor(this, file);
        file = null;
        setResult(RESULT_OK, new Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        finish();
    }

    private void notice(int text, boolean settings) {
        if (isFinishing() || isDestroyed()) return;
        VvDialog d = new VvDialog(this).title(getString(R.string.at_camera)).message(getString(text)).cancelable(true);
        d.primary(getString(settings ? R.string.cam_settings : R.string.at_close), () -> {
            if (settings) try {
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException ignored) {}
        });
        d.onDismiss(this::finish);
        d.show();
    }

    @Override protected void onStart() { super.onStart(); if (turn != null && turn.canDetectOrientation()) turn.enable(); }
    @Override protected void onStop() { if (turn != null) turn.disable(); super.onStop(); }
    @Override protected void onDestroy() { if (file != null) file.delete(); super.onDestroy(); }
    @Override public void finish() { super.finish(); overridePendingTransition(0, android.R.anim.fade_out); }
    @Override public void onConfigurationChanged(@NonNull Configuration c) { super.onConfigurationChanged(c); ViewCompat.requestApplyInsets(root); }
}
