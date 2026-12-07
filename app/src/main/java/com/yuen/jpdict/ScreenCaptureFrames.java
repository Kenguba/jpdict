package com.yuen.jpdict;

import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;
import java.nio.ByteBuffer;

/** The projection's continuously drained buffer and bitmap copies share one worker. */
final class ScreenCaptureFrames implements AutoCloseable {
    interface CopyCallback { void onCopied(Bitmap bitmap, Exception error, boolean retryable); }
    private final ImageReader reader;
    private final HandlerThread thread = new HandlerThread("jpdict-screen-capture");
    private final Handler worker;
    private final Handler callbackHandler;
    private volatile boolean closed;
    volatile boolean hasFrame;
    /** Instance currently serving the projection. Readers judge liveness from
     * its own frame state, never a bare frame age: a healthy projection
     * showing a still page delivers no new frames for seconds at a time. */
    private static volatile ScreenCaptureFrames active;
    private static volatile long lastFrameAt;
    static boolean liveFrame() {
        ScreenCaptureFrames current = active;
        return current != null && !current.missingFrame();
    }
    private final long startedAt = android.os.SystemClock.uptimeMillis();
    private Image latest;
    private RuntimeException failure;

    ScreenCaptureFrames(int width, int height, Handler handler) {
        callbackHandler = handler;
        // One retained frame plus two acquisition slots lets acquireLatestImage
        // discard queued older frames without blocking the display producer.
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
        thread.start(); worker = new Handler(thread.getLooper());
        reader.setOnImageAvailableListener(this::drainLatest, worker);
        active = this;
    }

    private void drainLatest(ImageReader source) {
        if (closed) return;
        try {
            Image next = source.acquireLatestImage();
            failure = null;
            if (next == null) return;
            if (latest != null) latest.close();
            latest = next;
            hasFrame = true;
            lastFrameAt = android.os.SystemClock.uptimeMillis();
        } catch (RuntimeException error) {
            failure = error;
        }
    }

    Surface surface() { return reader.getSurface(); }
    boolean missingFrame() { return closed || (!hasFrame && android.os.SystemClock.uptimeMillis() - startedAt >= 1200); }

    void copyLatest(Rect crop, CopyCallback callback) {
        if (closed || !worker.post(() -> {
            if (closed) { deliver(callback, null, new IllegalStateException("屏幕捕获已关闭"), false); return; }
            drainLatest(reader);
            if (failure != null) { deliver(callback, null, failure, true); return; }
            if (latest == null) { deliver(callback, null, null, true); return; }
            try {
                Bitmap bitmap = copy(latest, crop);
                deliver(callback, bitmap, null, false);
            } catch (Exception error) { deliver(callback, null, error, false); }
        })) deliver(callback, null, new IllegalStateException("屏幕捕获已关闭"), false);
    }

    private void deliver(CopyCallback callback, Bitmap bitmap, Exception error, boolean retryable) {
        if (!callbackHandler.post(() -> callback.onCopied(bitmap, error, retryable)) && bitmap != null) bitmap.recycle();
    }

    private static Bitmap copy(Image image, Rect crop) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer().duplicate(); buffer.rewind();
        int width = image.getWidth(), height = image.getHeight(), pixelStride = plane.getPixelStride();
        int padding = plane.getRowStride() - pixelStride * width;
        Bitmap padded = Bitmap.createBitmap(width + padding / pixelStride, height, Bitmap.Config.ARGB_8888);
        Bitmap result = null;
        try {
            padded.copyPixelsFromBuffer(buffer);
            if (crop == null && padding == 0) { result = padded; return result; }
            int left = crop == null ? 0 : Math.max(0, Math.min(crop.left, width - 1));
            int top = crop == null ? 0 : Math.max(0, Math.min(crop.top, height - 1));
            int cropWidth = crop == null ? width : Math.max(1, Math.min(crop.width(), width - left));
            int cropHeight = crop == null ? height : Math.max(1, Math.min(crop.height(), height - top));
            result = Bitmap.createBitmap(padded, left, top, cropWidth, cropHeight);
            return result;
        } finally {
            if (padded != result) padded.recycle();
        }
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (active == this) { active = null; lastFrameAt = 0; }
        // Closing an ImageReader also invalidates acquired Images. Queue disposal
        // behind any copy rather than blocking the UI or racing its native buffer.
        worker.post(() -> {
            reader.setOnImageAvailableListener(null, null);
            if (latest != null) { latest.close(); latest = null; }
            reader.close(); thread.quitSafely();
        });
    }
}
