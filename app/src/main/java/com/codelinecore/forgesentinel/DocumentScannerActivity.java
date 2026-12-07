package com.codelinecore.forgesentinel;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.pdf.PdfDocument;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * FS Scanner Pro — 1:1 CamScanner-style Document & ID Scanner for Forge Sentinel Mobile:
 * - Live Camera2 preview with smoothed real-time edge detection & green overlay
 * - Auto-Capture when document is steady, Zoom (1x-3x), Flash/Torch, DIN/ANSI Aspect Ratios
 * - Automatic angled-document straightening on Live Cam, System Cam, and Imported Photos
 * - Manual 4-corner drag-and-warp adjustment
 * - Pro Filters: Magic Color Pro (shadow removal), B&W Adaptive, Grayscale, Lighten, Original
 * - E-Signature stamp, Watermark stamp, ID Card front+back A4 merge, Long Image Stitch,
 *   Page Reorder, Margin Crop, Multi-Page PDF, JPG Export, System Print, and Instant Share.
 */
public class DocumentScannerActivity extends Activity {

    private static final int REQ_CAMERA = 6101;
    private static final int REQ_IMPORT_IMAGES = 6102;
    private static final int REQ_PERM_CAMERA = 6103;
    private static final int MAX_DIM = 2000;
    private static final float[] ZOOMS = {1.0f, 1.5f, 2.0f, 3.0f};

    private enum FilterMode {
        ORIGINAL("Original"),
        MAGIC_COLOR("Magic Pro"),
        BW("B&W Scan"),
        GRAYSCALE("Grayscale"),
        LIGHTEN("Lighten");

        final String label;
        FilterMode(String label) { this.label = label; }
    }

    private enum AspectMode {
        AUTO("Ratio: Auto", DocumentPerspective.RATIO_NONE),
        DIN("Ratio: DIN A4", DocumentPerspective.RATIO_DIN),
        ANSI("Ratio: ANSI", DocumentPerspective.RATIO_ANSI);

        final String label;
        final float ratio;
        AspectMode(String label, float ratio) { this.label = label; this.ratio = ratio; }
    }

    private static final class ScanPage {
        Bitmap rawOriginal; // unwarped source for manual corner re-warp
        Bitmap raw;         // warped/active base
        FilterMode filter = FilterMode.MAGIC_COLOR;
        int rotationDeg = 0;
        int cropTopPct = 0;
        int cropBottomPct = 0;
        int cropLeftPct = 0;
        int cropRightPct = 0;
        Bitmap signatureOverlay = null;
        String watermarkText = null;
        Bitmap rendered;

        Bitmap getRendered() {
            if (rendered != null) return rendered;
            Bitmap base = raw;
            if (rotationDeg != 0) {
                Matrix m = new Matrix();
                m.postRotate(rotationDeg);
                base = Bitmap.createBitmap(base, 0, 0, base.getWidth(), base.getHeight(), m, true);
            }
            int w = base.getWidth();
            int h = base.getHeight();
            int left = Math.min(w - 20, (w * cropLeftPct) / 100);
            int top = Math.min(h - 20, (h * cropTopPct) / 100);
            int right = Math.max(left + 20, w - (w * cropRightPct) / 100);
            int bottom = Math.max(top + 20, h - (h * cropBottomPct) / 100);
            Bitmap cropped = Bitmap.createBitmap(base, left, top, right - left, bottom - top);
            if (base != raw) base.recycle();

            Bitmap out;
            if (filter == FilterMode.MAGIC_COLOR) {
                out = DocumentPerspective.toMagicColorPro(cropped);
                cropped.recycle();
            } else if (filter == FilterMode.BW) {
                out = DocumentPerspective.toAdaptiveBw(cropped);
                cropped.recycle();
            } else {
                out = Bitmap.createBitmap(cropped.getWidth(), cropped.getHeight(), Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(out);
                Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                ColorMatrix cm = buildColorMatrix(filter);
                if (cm != null) {
                    paint.setColorFilter(new ColorMatrixColorFilter(cm));
                }
                canvas.drawBitmap(cropped, 0, 0, paint);
                cropped.recycle();
            }

            Canvas overlayCanvas = new Canvas(out);
            if (watermarkText != null && !watermarkText.isEmpty()) {
                Paint wp = new Paint(Paint.ANTI_ALIAS_FLAG);
                wp.setColor(0x44FF6600);
                wp.setTextSize(Math.max(28f, out.getWidth() / 14f));
                wp.setFakeBoldText(true);
                wp.setTextAlign(Paint.Align.CENTER);
                overlayCanvas.save();
                overlayCanvas.rotate(-30f, out.getWidth() / 2f, out.getHeight() / 2f);
                overlayCanvas.drawText(watermarkText, out.getWidth() / 2f, out.getHeight() / 2f, wp);
                overlayCanvas.restore();
            }

            if (signatureOverlay != null) {
                int sigW = Math.max(80, out.getWidth() / 3);
                int sigH = Math.max(40, (sigW * signatureOverlay.getHeight()) / Math.max(1, signatureOverlay.getWidth()));
                int sx = out.getWidth() - sigW - Math.max(16, out.getWidth() / 20);
                int sy = out.getHeight() - sigH - Math.max(16, out.getHeight() / 20);
                overlayCanvas.drawBitmap(signatureOverlay, null, new Rect(sx, sy, sx + sigW, sy + sigH), null);
            }
            rendered = out;
            return rendered;
        }

        void invalidate() {
            if (rendered != null) {
                rendered.recycle();
                rendered = null;
            }
        }

        void dispose() {
            invalidate();
            if (raw != null && !raw.isRecycled()) raw.recycle();
            if (rawOriginal != null && rawOriginal != raw && !rawOriginal.isRecycled()) rawOriginal.recycle();
            if (signatureOverlay != null && !signatureOverlay.isRecycled()) signatureOverlay.recycle();
        }
    }

    private final List<ScanPage> pages = new ArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean analyzingFrame = new AtomicBoolean(false);
    private final AtomicBoolean captureRequested = new AtomicBoolean(false);

    private int currentIndex = -1;
    private boolean idCardMode = false;
    private boolean liveCameraActive = false;
    private boolean flashOn = false;
    private boolean autoCapture = false;
    private boolean cornerAdjustMode = false;
    private int zoomIndex = 0;
    private AspectMode aspectMode = AspectMode.DIN;
    private String pendingCameraFileName;

    private CameraDevice cameraDevice;
    private CameraCaptureSession captureSession;
    private ImageReader imageReader;
    private HandlerThread cameraThread;
    private Handler cameraHandler;
    private Rect sensorArraySize;
    private volatile PointF[] lastDetectedCorners;
    private int stableFrameCount = 0;
    private long lastAnalyzeMs = 0L;

    private TextureView cameraTexture;
    private DocumentOverlayView overlayView;
    private ImageView previewImage;
    private TextView emptyHint;
    private TextView pageStatusText;
    private Button liveCamBtn;
    private Button flashBtn;
    private Button autoCapBtn;
    private Button zoomBtn;
    private Button ratioBtn;
    private Button modeBtn;
    private Button filterBtn;
    private Button cornersBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(UiTheme.BG);
        getWindow().setNavigationBarColor(UiTheme.BG);
        buildUi();
        renderCurrentPage();
    }

    private void buildUi() {
        LinearLayout root = UiTheme.vertical(this);
        root.setBackgroundColor(UiTheme.BG);
        int pad = UiTheme.dp(this, 10);
        root.setPadding(pad, pad, pad, pad);

        // Top Brand Bar
        LinearLayout topBar = UiTheme.horizontal(this);
        topBar.addView(UiTheme.compactButton(this, "← Back", this::finish));
        topBar.addView(UiTheme.brandIcon(this, 24));
        TextView title = UiTheme.text(this, " FS Scanner", 16, UiTheme.TEXT_PRIMARY, true);
        topBar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        modeBtn = UiTheme.compactButton(this, "Mode: Doc", this::toggleMode);
        topBar.addView(modeBtn);
        UiTheme.add(this, root, topBar, 2);
        root.addView(UiTheme.divider(this));

        // Capture & Live Camera Controls Row
        LinearLayout captureRow = UiTheme.horizontal(this);
        liveCamBtn = UiTheme.primaryButton(this, "Live Cam", this::onLiveCamClick);
        addWeighted(captureRow, liveCamBtn, 4);
        addWeighted(captureRow, UiTheme.secondaryButton(this, "Sys Cam", this::startSystemCameraCapture), 4);
        addWeighted(captureRow, UiTheme.secondaryButton(this, "Import", this::startImageImport), 4);
        addWeighted(captureRow, UiTheme.compactButton(this, "ID Merge", this::mergeIdCardPages), 0);
        UiTheme.add(this, root, captureRow, 6);

        // Camera & Straightening Controls Row
        HorizontalScrollView camScroll = new HorizontalScrollView(this);
        camScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout camOptRow = UiTheme.horizontal(this);
        flashBtn = UiTheme.compactButton(this, "Flash: Off", this::toggleFlash);
        autoCapBtn = UiTheme.compactButton(this, "Auto-Cap: Off", this::toggleAutoCapture);
        zoomBtn = UiTheme.compactButton(this, "1.0x", this::cycleZoom);
        ratioBtn = UiTheme.compactButton(this, aspectMode.label, this::cycleAspectRatio);
        cornersBtn = UiTheme.compactButton(this, "Corners", this::toggleCornerAdjust);
        addChip(camOptRow, flashBtn);
        addChip(camOptRow, autoCapBtn);
        addChip(camOptRow, zoomBtn);
        addChip(camOptRow, ratioBtn);
        addChip(camOptRow, cornersBtn);
        camScroll.addView(camOptRow);
        UiTheme.add(this, root, camScroll, 6);

        // Stage: Live TextureView + Preview ImageView + DocumentOverlayView
        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);

        cameraTexture = new TextureView(this);
        cameraTexture.setVisibility(View.GONE);
        cameraTexture.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                if (liveCameraActive) openCamera2();
            }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {}
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) { return true; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
        });
        stage.addView(cameraTexture, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        previewImage = new ImageView(this);
        previewImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewImage.setBackgroundColor(Color.BLACK);
        stage.addView(previewImage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        overlayView = new DocumentOverlayView(this);
        stage.addView(overlayView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        emptyHint = UiTheme.text(this,
                "Tap Live Cam for real-time edge detection, green overlay & auto-straightening,\nor Import angled photos to auto-dewarp, enhance, sign, stitch, print & export PDF.",
                13, UiTheme.TEXT_MUTED, false);
        emptyHint.setGravity(Gravity.CENTER);
        int hp = UiTheme.dp(this, 18);
        emptyHint.setPadding(hp, hp, hp, hp);
        stage.addView(emptyHint, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        root.addView(stage, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Page Navigation Bar
        LinearLayout navRow = UiTheme.horizontal(this);
        navRow.setPadding(0, UiTheme.dp(this, 6), 0, UiTheme.dp(this, 6));
        addWeighted(navRow, UiTheme.compactButton(this, "←", () -> moveSelection(-1)), 4);
        pageStatusText = UiTheme.text(this, "No pages", 12, UiTheme.TEXT_PRIMARY, true);
        pageStatusText.setGravity(Gravity.CENTER);
        navRow.addView(pageStatusText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.8f));
        addWeighted(navRow, UiTheme.compactButton(this, "→", () -> moveSelection(1)), 4);
        addWeighted(navRow, UiTheme.compactButton(this, "More", this::openPageToolsMenu), 4);
        addWeighted(navRow, UiTheme.compactButton(this, "Del", this::removeCurrentPage), 0);
        UiTheme.add(this, root, navRow, 6);

        // Edit & Filter Row
        LinearLayout editRow = UiTheme.horizontal(this);
        filterBtn = UiTheme.compactButton(this, "Magic Pro", this::cycleFilter);
        addWeighted(editRow, filterBtn, 4);
        addWeighted(editRow, UiTheme.compactButton(this, "Rotate", this::rotateCurrentPage), 4);
        addWeighted(editRow, UiTheme.compactButton(this, "Crop", this::openCropDialog), 4);
        addWeighted(editRow, UiTheme.compactButton(this, "E-Sign", this::openSignatureDialog), 0);
        UiTheme.add(this, root, editRow, 6);

        // Export, Share & Print Row
        LinearLayout exportRow = UiTheme.horizontal(this);
        addWeighted(exportRow, UiTheme.primaryButton(this, "Save PDF", () -> exportPdfDialog(false)), 4);
        addWeighted(exportRow, UiTheme.compactButton(this, "Save JPG", this::exportJpgs), 4);
        addWeighted(exportRow, UiTheme.compactButton(this, "Share", () -> exportPdfDialog(true)), 4);
        addWeighted(exportRow, UiTheme.compactButton(this, "Print", this::printCurrentDocument), 0);
        UiTheme.add(this, root, exportRow, 0);

        setContentView(root);
    }

    private void addChip(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiTheme.dp(this, 6);
        row.addView(v, lp);
    }

    private void addWeighted(LinearLayout row, View v, int rightMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        if (rightMarginDp > 0) lp.rightMargin = UiTheme.dp(this, rightMarginDp);
        row.addView(v, lp);
    }

    private void onLiveCamClick() {
        if (!liveCameraActive) {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERM_CAMERA);
                return;
            }
            startLiveCamera();
        } else {
            captureRequested.set(true);
            Toast.makeText(this, "Capturing & straightening…", Toast.LENGTH_SHORT).show();
        }
    }

    private void startLiveCamera() {
        liveCameraActive = true;
        cornerAdjustMode = false;
        stableFrameCount = 0;
        lastDetectedCorners = null;
        cornersBtn.setText("Corners");
        overlayView.setInteractive(false);
        overlayView.setCorners(null);
        previewImage.setVisibility(View.GONE);
        emptyHint.setVisibility(View.GONE);
        cameraTexture.setVisibility(View.VISIBLE);
        liveCamBtn.setText("Capture");
        pageStatusText.setText("Point at document…");

        startCameraThread();
        if (cameraTexture.isAvailable()) {
            openCamera2();
        }
    }

    private void stopLiveCamera() {
        liveCameraActive = false;
        liveCamBtn.setText("Live Cam");
        cameraTexture.setVisibility(View.GONE);
        overlayView.setCorners(null);
        closeCamera2();
        stopCameraThread();
    }

    private void startCameraThread() {
        if (cameraThread == null) {
            cameraThread = new HandlerThread("FS_Scanner_Cam");
            cameraThread.start();
            cameraHandler = new Handler(cameraThread.getLooper());
        }
    }

    private void stopCameraThread() {
        if (cameraThread != null) {
            cameraThread.quitSafely();
            try { cameraThread.join(300); } catch (InterruptedException ignored) {}
            cameraThread = null;
            cameraHandler = null;
        }
    }

    private void openCamera2() {
        try {
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return;
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return;

            String backId = null;
            Size chosen = new Size(1280, 960);
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics cc = cm.getCameraCharacteristics(id);
                Integer facing = cc.get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    backId = id;
                    sensorArraySize = cc.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE);
                    StreamConfigurationMap map = cc.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                    if (map != null) {
                        Size[] sizes = map.getOutputSizes(SurfaceTexture.class);
                        if (sizes != null) {
                            for (Size s : sizes) {
                                if (s.getWidth() <= 1600 && s.getHeight() <= 1200 && s.getWidth() >= 640) {
                                    chosen = s;
                                    break;
                                }
                            }
                        }
                    }
                    break;
                }
            }
            if (backId == null) {
                Toast.makeText(this, "No back camera found", Toast.LENGTH_SHORT).show();
                stopLiveCamera();
                return;
            }

            final Size targetSize = chosen;
            imageReader = ImageReader.newInstance(targetSize.getWidth(), targetSize.getHeight(), ImageFormat.YUV_420_888, 2);
            imageReader.setOnImageAvailableListener(reader -> {
                Image img = reader.acquireLatestImage();
                if (img == null) return;
                try {
                    boolean wantCapture = captureRequested.getAndSet(false);
                    long now = System.currentTimeMillis();
                    if (!wantCapture && (now - lastAnalyzeMs < 130 || analyzingFrame.get())) {
                        return;
                    }
                    lastAnalyzeMs = now;
                    analyzingFrame.set(true);

                    Image.Plane yPlane = img.getPlanes()[0];
                    ByteBuffer yBuf = yPlane.getBuffer();
                    byte[] yBytes = new byte[yBuf.remaining()];
                    yBuf.get(yBytes);
                    int w = img.getWidth();
                    int h = img.getHeight();
                    int stride = yPlane.getRowStride();

                    if (wantCapture) {
                        Bitmap captured = cameraTexture.getBitmap();
                        PointF[] corners = lastDetectedCorners;
                        handler.post(() -> {
                            analyzingFrame.set(false);
                            stopLiveCamera();
                            if (captured != null) {
                                addCapturedAndStraighten(captured, corners);
                            }
                        });
                        return;
                    }

                    PointF[] rawQuad = DocumentPerspective.detectNormalizedCorners(yBytes, w, h, stride);
                    PointF[] displayQuad = rawQuad;
                    if (rawQuad != null && cameraTexture.getHeight() > cameraTexture.getWidth() && w > h) {
                        displayQuad = new PointF[4];
                        displayQuad[0] = new PointF(1f - rawQuad[3].y, rawQuad[3].x);
                        displayQuad[1] = new PointF(1f - rawQuad[0].y, rawQuad[0].x);
                        displayQuad[2] = new PointF(1f - rawQuad[1].y, rawQuad[1].x);
                        displayQuad[3] = new PointF(1f - rawQuad[2].y, rawQuad[2].x);
                    }

                    PointF[] prev = lastDetectedCorners;
                    PointF[] smoothed = DocumentPerspective.smoothCorners(prev, displayQuad, 0.45f);
                    if (autoCapture && smoothed != null && DocumentPerspective.areCornersStable(prev, smoothed, 0.03f)) {
                        stableFrameCount++;
                        if (stableFrameCount >= 7) {
                            stableFrameCount = 0;
                            captureRequested.set(true);
                        }
                    } else {
                        stableFrameCount = 0;
                    }
                    lastDetectedCorners = smoothed;

                    final PointF[] uiQuad = smoothed;
                    handler.post(() -> {
                        analyzingFrame.set(false);
                        if (liveCameraActive) {
                            overlayView.setCorners(uiQuad);
                            pageStatusText.setText(uiQuad != null
                                    ? (autoCapture ? "Locking (" + stableFrameCount + "/7)…" : "Document detected — tap Capture")
                                    : "Detecting document…");
                        }
                    });
                } catch (Throwable t) {
                    analyzingFrame.set(false);
                } finally {
                    img.close();
                }
            }, cameraHandler);

            cm.openCamera(backId, new CameraDevice.StateCallback() {
                @Override
                public void onOpened(CameraDevice cam) {
                    cameraDevice = cam;
                    createCameraPreviewSession(targetSize);
                }
                @Override public void onDisconnected(CameraDevice cam) { cam.close(); cameraDevice = null; }
                @Override public void onError(CameraDevice cam, int err) { cam.close(); cameraDevice = null; }
            }, cameraHandler);
        } catch (Exception e) {
            Toast.makeText(this, "Live camera error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            stopLiveCamera();
        }
    }

    private void createCameraPreviewSession(Size size) {
        try {
            SurfaceTexture st = cameraTexture.getSurfaceTexture();
            if (st == null || cameraDevice == null) return;
            st.setDefaultBufferSize(size.getWidth(), size.getHeight());
            Surface previewSurface = new Surface(st);
            Surface readerSurface = imageReader.getSurface();

            CaptureRequest.Builder builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            builder.addTarget(previewSurface);
            builder.addTarget(readerSurface);
            applyPreviewSettings(builder);

            cameraDevice.createCaptureSession(Arrays.asList(previewSurface, readerSurface),
                    new CameraCaptureSession.StateCallback() {
                        @Override
                        public void onConfigured(CameraCaptureSession session) {
                            if (cameraDevice == null) return;
                            captureSession = session;
                            try {
                                session.setRepeatingRequest(builder.build(), null, cameraHandler);
                            } catch (Exception ignored) {}
                        }
                        @Override public void onConfigureFailed(CameraCaptureSession session) {}
                    }, cameraHandler);
        } catch (Exception ignored) {
        }
    }

    private void applyPreviewSettings(CaptureRequest.Builder builder) {
        builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        builder.set(CaptureRequest.FLASH_MODE, flashOn ? CaptureRequest.FLASH_MODE_TORCH : CaptureRequest.FLASH_MODE_OFF);
        float z = ZOOMS[zoomIndex];
        if (sensorArraySize != null && z > 1.0f) {
            int cw = Math.round(sensorArraySize.width() / z);
            int ch = Math.round(sensorArraySize.height() / z);
            int cx = (sensorArraySize.width() - cw) / 2;
            int cy = (sensorArraySize.height() - ch) / 2;
            builder.set(CaptureRequest.SCALER_CROP_REGION, new Rect(cx, cy, cx + cw, cy + ch));
        } else if (sensorArraySize != null) {
            builder.set(CaptureRequest.SCALER_CROP_REGION, sensorArraySize);
        }
    }

    private void refreshPreviewRequest() {
        if (liveCameraActive && cameraDevice != null && captureSession != null) {
            try {
                SurfaceTexture st = cameraTexture.getSurfaceTexture();
                if (st == null) return;
                CaptureRequest.Builder builder = cameraDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                builder.addTarget(new Surface(st));
                if (imageReader != null) builder.addTarget(imageReader.getSurface());
                applyPreviewSettings(builder);
                captureSession.setRepeatingRequest(builder.build(), null, cameraHandler);
            } catch (Exception ignored) {}
        }
    }

    private void closeCamera2() {
        if (captureSession != null) {
            try { captureSession.close(); } catch (Exception ignored) {}
            captureSession = null;
        }
        if (cameraDevice != null) {
            try { cameraDevice.close(); } catch (Exception ignored) {}
            cameraDevice = null;
        }
        if (imageReader != null) {
            try { imageReader.close(); } catch (Exception ignored) {}
            imageReader = null;
        }
    }

    private void toggleFlash() {
        flashOn = !flashOn;
        flashBtn.setText(flashOn ? "Flash: On" : "Flash: Off");
        refreshPreviewRequest();
    }

    private void toggleAutoCapture() {
        autoCapture = !autoCapture;
        stableFrameCount = 0;
        autoCapBtn.setText(autoCapture ? "Auto-Cap: On" : "Auto-Cap: Off");
    }

    private void cycleZoom() {
        zoomIndex = (zoomIndex + 1) % ZOOMS.length;
        zoomBtn.setText(String.format(Locale.US, "%.1fx", ZOOMS[zoomIndex]));
        refreshPreviewRequest();
    }

    private void cycleAspectRatio() {
        AspectMode[] all = AspectMode.values();
        aspectMode = all[(aspectMode.ordinal() + 1) % all.length];
        ratioBtn.setText(aspectMode.label);
    }

    private void toggleCornerAdjust() {
        if (liveCameraActive || currentIndex < 0 || currentIndex >= pages.size()) {
            Toast.makeText(this, "Capture or import a page first", Toast.LENGTH_SHORT).show();
            return;
        }
        ScanPage p = pages.get(currentIndex);
        if (!cornerAdjustMode) {
            cornerAdjustMode = true;
            cornersBtn.setText("Apply Warp");
            // Show unwarped original so user can drag corners accurately
            if (p.rawOriginal != null) {
                previewImage.setImageBitmap(p.rawOriginal);
            }
            overlayView.setInteractive(true);
            Toast.makeText(this, "Drag the 4 green corners, then tap Apply Warp", Toast.LENGTH_SHORT).show();
        } else {
            PointF[] quad = overlayView.getCorners();
            cornerAdjustMode = false;
            cornersBtn.setText("Corners");
            overlayView.setInteractive(false);
            overlayView.setCorners(null);
            if (quad != null) {
                Bitmap src = p.rawOriginal != null ? p.rawOriginal : p.raw;
                executor.execute(() -> {
                    Bitmap warped = DocumentPerspective.warpPerspective(src, quad, aspectMode.ratio);
                    handler.post(() -> {
                        if (warped != null) {
                            if (p.raw != null && p.raw != p.rawOriginal) p.raw.recycle();
                            p.raw = warped;
                            p.rotationDeg = 0;
                            p.cropTopPct = p.cropBottomPct = p.cropLeftPct = p.cropRightPct = 0;
                            p.invalidate();
                            renderCurrentPage();
                        }
                    });
                });
            } else {
                renderCurrentPage();
            }
        }
    }

    private void toggleMode() {
        idCardMode = !idCardMode;
        modeBtn.setText(idCardMode ? "Mode: ID Card" : "Mode: Doc");
        Toast.makeText(this,
                idCardMode ? "ID Card mode: scan Front + Back then tap ID Merge" : "Document mode active",
                Toast.LENGTH_SHORT).show();
    }

    private void startSystemCameraCapture() {
        if (liveCameraActive) stopLiveCamera();
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_PERM_CAMERA);
            return;
        }
        launchCameraIntent();
    }

    private void launchCameraIntent() {
        pendingCameraFileName = "scan_" + System.currentTimeMillis() + ".jpg";
        Uri outUri = ApkFileProvider.uriForScanFile(getPackageName(), pendingCameraFileName);
        Intent cam = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
        cam.putExtra(MediaStore.EXTRA_OUTPUT, outUri);
        cam.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(cam, REQ_CAMERA);
        } catch (Exception e) {
            Toast.makeText(this, "No camera app available: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void startImageImport() {
        if (liveCameraActive) stopLiveCamera();
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        pick.addCategory(Intent.CATEGORY_OPENABLE);
        pick.setType("image/*");
        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(pick, REQ_IMPORT_IMAGES);
        } catch (Exception e) {
            Toast.makeText(this, "Cannot open image picker", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERM_CAMERA && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startLiveCamera();
        } else if (requestCode == REQ_PERM_CAMERA) {
            Toast.makeText(this, "Camera permission required to scan documents", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK) return;

        if (requestCode == REQ_CAMERA && pendingCameraFileName != null) {
            File f = new File(new File(getFilesDir(), "scans"), pendingCameraFileName);
            if (f.exists()) {
                executor.execute(() -> {
                    Bitmap bmp = decodeSampledFile(f);
                    f.delete();
                    if (bmp != null) {
                        addCapturedAndStraighten(bmp, null);
                    }
                });
            }
        } else if (requestCode == REQ_IMPORT_IMAGES && data != null) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) {
                    uris.add(data.getClipData().getItemAt(i).getUri());
                }
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            if (!uris.isEmpty()) {
                Toast.makeText(this, "Auto-straightening " + uris.size() + " image(s)…", Toast.LENGTH_SHORT).show();
                executor.execute(() -> {
                    for (Uri u : uris) {
                        Bitmap bmp = decodeSampledUri(u);
                        if (bmp != null) {
                            addCapturedAndStraighten(bmp, null);
                        }
                    }
                });
            }
        }
    }

    private void addCapturedAndStraighten(Bitmap sourceBmp, PointF[] knownCorners) {
        executor.execute(() -> {
            PointF[] corners = knownCorners != null ? knownCorners : DocumentPerspective.detectCornersFromBitmap(sourceBmp);
            Bitmap warped = (corners != null)
                    ? DocumentPerspective.warpPerspective(sourceBmp, corners, aspectMode.ratio)
                    : sourceBmp;
            handler.post(() -> {
                ScanPage page = new ScanPage();
                page.rawOriginal = sourceBmp;
                page.raw = warped;
                page.filter = idCardMode ? FilterMode.ORIGINAL : FilterMode.MAGIC_COLOR;
                pages.add(page);
                currentIndex = pages.size() - 1;
                renderCurrentPage();
            });
        });
    }

    private void moveSelection(int delta) {
        if (pages.isEmpty()) return;
        currentIndex = Math.max(0, Math.min(pages.size() - 1, currentIndex + delta));
        renderCurrentPage();
    }

    private void removeCurrentPage() {
        if (currentIndex < 0 || currentIndex >= pages.size()) return;
        ScanPage removed = pages.remove(currentIndex);
        removed.dispose();
        if (pages.isEmpty()) {
            currentIndex = -1;
        } else if (currentIndex >= pages.size()) {
            currentIndex = pages.size() - 1;
        }
        renderCurrentPage();
    }

    private void openPageToolsMenu() {
        if (pages.isEmpty()) {
            Toast.makeText(this, "Add a page first", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] opts = {
                "Apply Current Filter to All Pages",
                "Add Watermark Stamp",
                "Move Page Left (←)",
                "Move Page Right (→)",
                "Stitch All Pages (Long Image)"
        };
        new AlertDialog.Builder(this)
                .setTitle("Pro Page Tools")
                .setItems(opts, (d, which) -> {
                    if (which == 0 && currentIndex >= 0) {
                        FilterMode fm = pages.get(currentIndex).filter;
                        for (ScanPage p : pages) {
                            p.filter = fm;
                            p.invalidate();
                        }
                        renderCurrentPage();
                        Toast.makeText(this, "Applied " + fm.label + " to all pages", Toast.LENGTH_SHORT).show();
                    } else if (which == 1) {
                        openWatermarkDialog();
                    } else if (which == 2 && currentIndex > 0) {
                        Collections.swap(pages, currentIndex, currentIndex - 1);
                        currentIndex--;
                        renderCurrentPage();
                    } else if (which == 3 && currentIndex >= 0 && currentIndex < pages.size() - 1) {
                        Collections.swap(pages, currentIndex, currentIndex + 1);
                        currentIndex++;
                        renderCurrentPage();
                    } else if (which == 4) {
                        stitchAllPagesLongImage();
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void openWatermarkDialog() {
        if (currentIndex < 0 || currentIndex >= pages.size()) return;
        ScanPage p = pages.get(currentIndex);
        EditText input = new EditText(this);
        input.setHint("e.g. CONFIDENTIAL or FORGE SENTINEL");
        if (p.watermarkText != null) input.setText(p.watermarkText);
        int pad = UiTheme.dp(this, 14);
        input.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle("Watermark Stamp")
                .setView(input)
                .setNeutralButton("Clear", (d, w) -> {
                    p.watermarkText = null;
                    p.invalidate();
                    renderCurrentPage();
                })
                .setPositiveButton("Apply", (d, w) -> {
                    p.watermarkText = input.getText().toString().trim();
                    p.invalidate();
                    renderCurrentPage();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void stitchAllPagesLongImage() {
        if (pages.size() < 2) {
            Toast.makeText(this, "Need at least 2 pages to stitch", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "Stitching " + pages.size() + " pages…", Toast.LENGTH_SHORT).show();
        executor.execute(() -> {
            int targetW = 1080;
            int totalH = 0;
            List<Bitmap> rendered = new ArrayList<>();
            for (ScanPage p : pages) {
                Bitmap b = p.getRendered();
                rendered.add(b);
                totalH += Math.max(100, (b.getHeight() * targetW) / Math.max(1, b.getWidth()));
            }
            totalH = Math.min(totalH, 8000);
            Bitmap stitched = Bitmap.createBitmap(targetW, totalH, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(stitched);
            c.drawColor(Color.WHITE);
            int y = 0;
            for (Bitmap b : rendered) {
                int dh = Math.max(100, (b.getHeight() * targetW) / Math.max(1, b.getWidth()));
                if (y + dh > totalH) dh = totalH - y;
                if (dh <= 0) break;
                c.drawBitmap(b, null, new Rect(0, y, targetW, y + dh), new Paint(Paint.FILTER_BITMAP_FLAG));
                y += dh;
            }
            handler.post(() -> {
                ScanPage sp = new ScanPage();
                sp.rawOriginal = stitched;
                sp.raw = stitched;
                sp.filter = FilterMode.ORIGINAL;
                pages.add(sp);
                currentIndex = pages.size() - 1;
                renderCurrentPage();
                Toast.makeText(this, "Created stitched long image!", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void cycleFilter() {
        if (currentIndex < 0 || currentIndex >= pages.size()) {
            Toast.makeText(this, "Scan or import a page first", Toast.LENGTH_SHORT).show();
            return;
        }
        ScanPage p = pages.get(currentIndex);
        FilterMode[] all = FilterMode.values();
        p.filter = all[(p.filter.ordinal() + 1) % all.length];
        p.invalidate();
        renderCurrentPage();
    }

    private void rotateCurrentPage() {
        if (currentIndex < 0 || currentIndex >= pages.size()) return;
        ScanPage p = pages.get(currentIndex);
        p.rotationDeg = (p.rotationDeg + 90) % 360;
        p.invalidate();
        renderCurrentPage();
    }

    private void mergeIdCardPages() {
        if (pages.size() < 2) {
            Toast.makeText(this, "Add at least 2 pages (Front & Back) to merge an ID Card", Toast.LENGTH_LONG).show();
            return;
        }
        int idx1 = Math.max(0, currentIndex - 1);
        int idx2 = Math.min(pages.size() - 1, idx1 + 1);
        if (idx1 == idx2) { idx1 = 0; idx2 = 1; }

        Bitmap front = pages.get(idx1).getRendered();
        Bitmap back = pages.get(idx2).getRendered();

        int a4W = 1240;
        int a4H = 1754;
        Bitmap sheet = Bitmap.createBitmap(a4W, a4H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(sheet);
        c.drawColor(Color.WHITE);

        int margin = 120;
        int cardW = a4W - (margin * 2);
        int cardH = (a4H - (margin * 3)) / 2;

        drawFitted(c, front, new Rect(margin, margin, margin + cardW, margin + cardH));
        drawFitted(c, back, new Rect(margin, margin * 2 + cardH, margin + cardW, margin * 2 + cardH * 2));

        ScanPage merged = new ScanPage();
        merged.rawOriginal = sheet;
        merged.raw = sheet;
        merged.filter = FilterMode.ORIGINAL;
        pages.add(merged);
        currentIndex = pages.size() - 1;
        renderCurrentPage();
        Toast.makeText(this, "Merged ID Front & Back onto A4 sheet", Toast.LENGTH_SHORT).show();
    }

    private static void drawFitted(Canvas c, Bitmap bmp, Rect box) {
        float scale = Math.min((float) box.width() / bmp.getWidth(), (float) box.height() / bmp.getHeight());
        int dw = Math.round(bmp.getWidth() * scale);
        int dh = Math.round(bmp.getHeight() * scale);
        int left = box.left + (box.width() - dw) / 2;
        int top = box.top + (box.height() - dh) / 2;
        c.drawBitmap(bmp, null, new Rect(left, top, left + dw, top + dh), new Paint(Paint.FILTER_BITMAP_FLAG));
    }

    private void openCropDialog() {
        if (currentIndex < 0 || currentIndex >= pages.size()) return;
        ScanPage p = pages.get(currentIndex);
        LinearLayout box = UiTheme.vertical(this);
        int pad = UiTheme.dp(this, 14);
        box.setPadding(pad, pad, pad, pad);

        SeekBar topBar = addCropSlider(box, "Top margin trim %", p.cropTopPct);
        SeekBar botBar = addCropSlider(box, "Bottom margin trim %", p.cropBottomPct);
        SeekBar leftBar = addCropSlider(box, "Left margin trim %", p.cropLeftPct);
        SeekBar rightBar = addCropSlider(box, "Right margin trim %", p.cropRightPct);

        new AlertDialog.Builder(this)
                .setTitle("Trim Page Margins")
                .setView(box)
                .setNeutralButton("Reset", (d, w) -> {
                    p.cropTopPct = p.cropBottomPct = p.cropLeftPct = p.cropRightPct = 0;
                    p.invalidate();
                    renderCurrentPage();
                })
                .setPositiveButton("Apply", (d, w) -> {
                    p.cropTopPct = topBar.getProgress();
                    p.cropBottomPct = botBar.getProgress();
                    p.cropLeftPct = leftBar.getProgress();
                    p.cropRightPct = rightBar.getProgress();
                    p.invalidate();
                    renderCurrentPage();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private SeekBar addCropSlider(LinearLayout parent, String label, int initial) {
        UiTheme.add(this, parent, UiTheme.text(this, label + ": " + initial + "%", 12, UiTheme.TEXT_PRIMARY, false), 2);
        SeekBar sb = new SeekBar(this);
        sb.setMax(35);
        sb.setProgress(initial);
        UiTheme.add(this, parent, sb, 8);
        return sb;
    }

    private void openSignatureDialog() {
        if (currentIndex < 0 || currentIndex >= pages.size()) return;
        SignaturePadView padView = new SignaturePadView(this);
        padView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, UiTheme.dp(this, 200)));

        new AlertDialog.Builder(this)
                .setTitle("Draw Electronic Signature")
                .setView(padView)
                .setNeutralButton("Clear Stamp", (d, w) -> {
                    ScanPage p = pages.get(currentIndex);
                    if (p.signatureOverlay != null) {
                        p.signatureOverlay.recycle();
                        p.signatureOverlay = null;
                    }
                    p.invalidate();
                    renderCurrentPage();
                })
                .setPositiveButton("Stamp Page", (d, w) -> {
                    Bitmap sig = padView.exportSignature();
                    if (sig != null) {
                        ScanPage p = pages.get(currentIndex);
                        if (p.signatureOverlay != null) p.signatureOverlay.recycle();
                        p.signatureOverlay = sig;
                        p.invalidate();
                        renderCurrentPage();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void exportPdfDialog(boolean shareAfter) {
        if (pages.isEmpty()) {
            Toast.makeText(this, "Scan or import at least one page first", Toast.LENGTH_SHORT).show();
            return;
        }
        String defName = "FS_Scan_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        EditText nameInput = new EditText(this);
        nameInput.setText(defName);
        nameInput.setSingleLine(true);
        int pad = UiTheme.dp(this, 14);
        nameInput.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle(shareAfter ? "Share Multi-Page PDF" : "Save Multi-Page PDF")
                .setView(nameInput)
                .setPositiveButton(shareAfter ? "Create & Share" : "Save PDF", (d, w) -> {
                    String rawName = nameInput.getText().toString().trim();
                    if (rawName.isEmpty()) rawName = defName;
                    if (!rawName.toLowerCase(Locale.US).endsWith(".pdf")) rawName += ".pdf";
                    String finalName = rawName;
                    Toast.makeText(this, "Building PDF…", Toast.LENGTH_SHORT).show();
                    executor.execute(() -> writePdfAndFinish(finalName, shareAfter));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void writePdfAndFinish(String fileName, boolean shareAfter) {
        try {
            File targetDir = shareAfter ? new File(getFilesDir(), "scans") : getExportDir();
            if (!targetDir.exists()) targetDir.mkdirs();
            File outFile = new File(targetDir, fileName);

            PdfDocument pdf = new PdfDocument();
            for (int i = 0; i < pages.size(); i++) {
                Bitmap bmp = pages.get(i).getRendered();
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(595, 842, i + 1).create();
                PdfDocument.Page page = pdf.startPage(info);
                drawFitted(page.getCanvas(), bmp, new Rect(16, 16, 579, 826));
                pdf.finishPage(page);
            }
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                pdf.writeTo(fos);
            }
            pdf.close();

            if (!shareAfter) {
                MediaScannerConnection.scanFile(this, new String[]{outFile.getAbsolutePath()}, null, null);
                handler.post(() -> Toast.makeText(this, "Saved PDF: " + outFile.getAbsolutePath(), Toast.LENGTH_LONG).show());
            } else {
                Uri shareUri = ApkFileProvider.uriForScanFile(getPackageName(), fileName);
                handler.post(() -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("application/pdf");
                    share.putExtra(Intent.EXTRA_STREAM, shareUri);
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(share, "Share Scanned PDF"));
                });
            }
        } catch (Exception e) {
            handler.post(() -> Toast.makeText(this, "PDF export failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
        }
    }

    private void exportJpgs() {
        if (pages.isEmpty()) {
            Toast.makeText(this, "No pages to export", Toast.LENGTH_SHORT).show();
            return;
        }
        executor.execute(() -> {
            try {
                File dir = getExportDir();
                String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                List<String> saved = new ArrayList<>();
                for (int i = 0; i < pages.size(); i++) {
                    File f = new File(dir, "FS_Scan_" + stamp + "_p" + (i + 1) + ".jpg");
                    try (FileOutputStream fos = new FileOutputStream(f)) {
                        pages.get(i).getRendered().compress(Bitmap.CompressFormat.JPEG, 92, fos);
                    }
                    saved.add(f.getAbsolutePath());
                }
                MediaScannerConnection.scanFile(this, saved.toArray(new String[0]), null, null);
                handler.post(() -> Toast.makeText(this, "Saved " + saved.size() + " JPG(s) in " + dir.getName(), Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                handler.post(() -> Toast.makeText(this, "JPG export failed: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void printCurrentDocument() {
        if (pages.isEmpty()) {
            Toast.makeText(this, "No pages to print", Toast.LENGTH_SHORT).show();
            return;
        }
        PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
        if (pm == null) return;

        pm.print("FS_Scanner_Document", new PrintDocumentAdapter() {
            @Override
            public void onLayout(PrintAttributes oldAttrs, PrintAttributes newAttrs, CancellationSignal cs,
                                 LayoutResultCallback callback, Bundle extras) {
                if (cs.isCanceled()) { callback.onLayoutCancelled(); return; }
                PrintDocumentInfo info = new PrintDocumentInfo.Builder("FS_Scan.pdf")
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(pages.size())
                        .build();
                callback.onLayoutFinished(info, true);
            }

            @Override
            public void onWrite(PageRange[] pageRanges, ParcelFileDescriptor dest, CancellationSignal cs,
                                WriteResultCallback callback) {
                try {
                    PdfDocument pdf = new PdfDocument();
                    for (int i = 0; i < pages.size(); i++) {
                        if (cs.isCanceled()) { pdf.close(); callback.onWriteCancelled(); return; }
                        PdfDocument.PageInfo pInfo = new PdfDocument.PageInfo.Builder(595, 842, i + 1).create();
                        PdfDocument.Page page = pdf.startPage(pInfo);
                        drawFitted(page.getCanvas(), pages.get(i).getRendered(), new Rect(16, 16, 579, 826));
                        pdf.finishPage(page);
                    }
                    try (FileOutputStream fos = new FileOutputStream(dest.getFileDescriptor())) {
                        pdf.writeTo(fos);
                    }
                    pdf.close();
                    callback.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
                } catch (Exception e) {
                    callback.onWriteFailed(e.getMessage());
                }
            }
        }, null);
    }

    private File getExportDir() {
        if (Environment.isExternalStorageManager()) {
            File pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            File dir = new File(pub, "ForgeSentinel/Scans");
            if ((dir.exists() || dir.mkdirs()) && dir.canWrite()) return dir;
        }
        File ext = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        File dir = new File(ext != null ? ext : getFilesDir(), "Scans");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void renderCurrentPage() {
        if (liveCameraActive) return;
        if (currentIndex >= 0 && currentIndex < pages.size()) {
            ScanPage p = pages.get(currentIndex);
            previewImage.setImageBitmap(p.getRendered());
            previewImage.setVisibility(View.VISIBLE);
            emptyHint.setVisibility(View.GONE);
            pageStatusText.setText("Page " + (currentIndex + 1) + " of " + pages.size());
            filterBtn.setText(p.filter.label);
        } else {
            previewImage.setImageDrawable(null);
            previewImage.setVisibility(View.GONE);
            emptyHint.setVisibility(View.VISIBLE);
            pageStatusText.setText("No pages");
            filterBtn.setText("Magic Pro");
        }
    }

    private static ColorMatrix buildColorMatrix(FilterMode mode) {
        if (mode == FilterMode.GRAYSCALE) {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(0f);
            return cm;
        }
        if (mode == FilterMode.LIGHTEN) {
            return new ColorMatrix(new float[]{
                    1.15f, 0f, 0f, 0f, 22f,
                    0f, 1.15f, 0f, 0f, 22f,
                    0f, 0f, 1.15f, 0f, 22f,
                    0f, 0f, 0f, 1f, 0f
            });
        }
        return null;
    }

    private Bitmap decodeSampledFile(File file) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        opts.inSampleSize = calcSampleSize(opts.outWidth, opts.outHeight);
        opts.inJustDecodeBounds = false;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
    }

    private Bitmap decodeSampledUri(Uri uri) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                BitmapFactory.decodeStream(is, null, opts);
            }
            opts.inSampleSize = calcSampleSize(opts.outWidth, opts.outHeight);
            opts.inJustDecodeBounds = false;
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                return BitmapFactory.decodeStream(is, null, opts);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static int calcSampleSize(int w, int h) {
        int sample = 1;
        while ((w / sample) > MAX_DIM || (h / sample) > MAX_DIM) {
            sample *= 2;
        }
        return sample;
    }

    private static final class SignaturePadView extends View {
        private final Path path = new Path();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean hasStrokes = false;

        SignaturePadView(Context ctx) {
            super(ctx);
            setBackgroundColor(Color.WHITE);
            paint.setColor(Color.BLACK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(UiTheme.dp(ctx, 3));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float x = event.getX();
            float y = event.getY();
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                path.moveTo(x, y);
                hasStrokes = true;
                invalidate();
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
                path.lineTo(x, y);
                hasStrokes = true;
                invalidate();
                return true;
            }
            return super.onTouchEvent(event);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawPath(path, paint);
        }

        Bitmap exportSignature() {
            if (!hasStrokes || getWidth() <= 0 || getHeight() <= 0) return null;
            Bitmap bmp = Bitmap.createBitmap(getWidth(), getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            c.drawPath(path, paint);
            return bmp;
        }
    }

    @Override
    protected void onPause() {
        if (liveCameraActive) {
            stopLiveCamera();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopLiveCamera();
        for (ScanPage p : pages) {
            p.dispose();
        }
        pages.clear();
        executor.shutdownNow();
        super.onDestroy();
    }
}
