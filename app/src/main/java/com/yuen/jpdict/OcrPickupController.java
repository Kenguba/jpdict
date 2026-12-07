package com.yuen.jpdict;

import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.Toast;
import androidx.core.content.ContextCompat;
import java.util.*;

/** One pickup gesture/session for the original bubble and its overlay proxy. */
final class OcrPickupController implements AutoCloseable {
    private static final long OCR_TIMEOUT_MS = 20_000;
    interface Host {
        View anchor();
        Rect position();
        Rect move(int x, int y);
        void save();
        void tap();
        void lookup(String text);
    }
    private final Context context;
    private final Host host;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final int slop;
    private final float density;
    private final android.util.DisplayMetrics screen = new android.util.DisplayMetrics();
    private SelectionView overlay;
    private boolean overlayHiding;
    private OcrJoystickView joystick;
    private OcrJoystickView dismissingJoystick;
    private final OcrSweepSelection sweep = new OcrSweepSelection();
    private final OcrPointerGeometry pointer = new OcrPointerGeometry();
    private final List<float[]> path = new ArrayList<>();
    private OcrPickupMode mode = OcrPickupMode.WORD;
    private boolean singleEnglishWord, pendingAuthorization;
    private long gestureGeneration;
    private Runnable stopTouch;
    private final List<MultilingualOcrRecognizer.Region> regions = new ArrayList<>();
    private MultilingualOcrRecognizer.Region selected;
    private long session;
    private boolean armed, waiting, released, closed, dragging, captureVisible, refining;
    private float aimX, aimY, dwellProgress;
    private final Rect aimBubble = new Rect();
    private final Runnable timeout = () -> fail("OCR 处理超时，请缩小选区或稍后重试");
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (closed) return;
            String action = intent.getAction();
            if (MainActivity.ScreenCaptureService.ACTION_READY.equals(action)) {
                if (pendingAuthorization) main.postDelayed(() -> {
                    if (!pendingAuthorization || closed) return;
                    pendingAuthorization = false; startPickup(true);
                }, 300);
                return;
            }
            if (MainActivity.OcrActivity.ACTION_FINISHED.equals(action)) {
                if (pendingAuthorization && !intent.getBooleanExtra("granted", false)) cancel();
                return;
            }
            if (MainActivity.ScreenCaptureService.ACTION_STOPPED.equals(action)) {
                // A stopped projection's broadcast can outlive its replacement.
                if (armed && !MainActivity.ScreenCaptureService.READY)
                    fail("屏幕共享已结束，请重新取词并授权");
                return;
            }
            if (!armed || intent.getLongExtra("session", -1) != session) return;
            if (intent.getBooleanExtra("permission_required", false)) { requestAuthorization(); return; }
            if (intent.getBooleanExtra("queued", false) || intent.getBooleanExtra("processing", false)) {
                main.removeCallbacks(timeout);main.postDelayed(timeout,OCR_TIMEOUT_MS);return;
            }
            if (MainActivity.ScreenCaptureService.ACTION_PREVIEW_FRAME.equals(intent.getAction())) {
                if (!captureVisible) {
                    captureVisible = true; showOverlay();
                    if (overlay != null) overlay.invalidate();
                }
                return;
            }
            if (intent.getBooleanExtra("refined", false)) {
                if (!refining) return;
                String text = intent.getStringExtra("text");
                String error = intent.getStringExtra("error");
                if (error == null && (text == null || text.trim().isEmpty()) && selected != null) text = selected.text;
                armed = false; cancel();
                if (error == null && text != null && !text.trim().isEmpty()) host.lookup(text);
                else if (error != null) Toast.makeText(context, error, Toast.LENGTH_LONG).show();
                else Toast.makeText(context, "准星附近没有文字，请对准文字重试", Toast.LENGTH_SHORT).show();
                return;
            }
            String error = intent.getStringExtra("error");
            if (error != null) {
                fail(error);
                return;
            }
            if (refining || !waiting) return;
            String[] words = intent.getStringArrayExtra("words");
            int[] boxes = intent.getIntArrayExtra("boxes");
            if (words == null || boxes == null || boxes.length != words.length * 4) { fail("OCR 结果无效，请重试"); return; }
            waiting = false; main.removeCallbacks(timeout);
            float[] quality = intent.getFloatArrayExtra("quality");
            for (int i = 0; i < words.length; i++) {
                MultilingualOcrRecognizer.Region region = new MultilingualOcrRecognizer.Region(words[i], new Rect(boxes[i*4], boxes[i*4+1], boxes[i*4+2], boxes[i*4+3]));
                if (quality != null && quality.length == words.length) region.quality = quality[i];
                regions.add(region);
            }
            int[] owners = intent.getIntArrayExtra("symbol_owners");
            int[] offsets = intent.getIntArrayExtra("symbol_offsets");
            int[] symbolBoxes = intent.getIntArrayExtra("symbol_boxes");
            if (owners != null && offsets != null && symbolBoxes != null
                    && offsets.length == owners.length * 2 && symbolBoxes.length == owners.length * 4) {
                for (int i=0; i<owners.length; i++) {
                    if (owners[i] < 0 || owners[i] >= regions.size()) continue;
                    MultilingualOcrRecognizer.Region region = regions.get(owners[i]);
                    int start = offsets[i*2], end = offsets[i*2+1];
                    if (start < 0 || end <= start || end > region.text.length()) continue;
                    region.symbols.add(new MultilingualOcrRecognizer.Symbol(start, end,
                            new Rect(symbolBoxes[i*4], symbolBoxes[i*4+1], symbolBoxes[i*4+2], symbolBoxes[i*4+3])));
                }
            }
            for (float[] point : path) sweep.move(regions, point[0], point[1], 12*density, singleEnglishWord);
            path.clear();
            select();
            if (released) finish(); else showOverlay();
        }
    };
    OcrPickupController(Context context, Host host) {
        this.context = context; this.host = host;
        wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        density = context.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        IntentFilter filter = new IntentFilter(MainActivity.ScreenCaptureService.ACTION_PREVIEW);
        filter.addAction(MainActivity.ScreenCaptureService.ACTION_PREVIEW_FRAME);
        filter.addAction(MainActivity.ScreenCaptureService.ACTION_READY);
        filter.addAction(MainActivity.ScreenCaptureService.ACTION_STOPPED);
        filter.addAction(MainActivity.OcrActivity.ACTION_FINISHED);
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
    }
    View.OnTouchListener listener() {
        return new View.OnTouchListener() {
            float downX, downY;
            Rect start;
            int lastX, lastY, direction;
            View pressed;
            boolean moved, held, ocrRequested;
            long generation;
            final OcrDwellGate dwell = new OcrDwellGate(24*density, 48*density, 15*density);
            final Runnable activate = () -> {
                if (pressed == null || !moved || held || closed || ocrRequested || generation != gestureGeneration) return;
                ocrRequested = true;
                startPickup(false);
            };
            // A perfectly still finger sends no MOVE events, yet the dwell
            // clock, the annulus settle and the progress ring all advance on
            // samples; tick cheaply and repaint only the marker window.
            final Runnable dwellTick = new Runnable() {
                @Override public void run() {
                    if (pressed == null || !moved || held || closed || ocrRequested || generation != gestureGeneration) return;
                    long now = SystemClock.uptimeMillis();
                    long remaining = dwell.move(aimX, aimY, now);
                    dwellProgress = dwell.progress();
                    if (overlay != null) overlay.invalidateMarker();
                    main.removeCallbacks(activate); main.postAtTime(activate, now+remaining);
                    if (remaining > 0) main.postDelayed(this, 50);
                }
            };
            final Runnable hold = () -> {
                if (pressed == null || moved || held || closed || generation != gestureGeneration) return;
                held = true;
                pressed.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                if (dismissingJoystick != null) {
                    dismissingJoystick.animate().withEndAction(null).cancel();
                    removeWindow(dismissingJoystick); dismissingJoystick = null;
                }
                joystick = new OcrJoystickView(context, start);
                WindowManager.LayoutParams params = overlayParams();
                int radius = (int)Math.ceil(Math.max(92*density, start.width()/2f+67*density)+density);
                params.width = params.height = radius*2;
                wm.getDefaultDisplay().getRealMetrics(screen);
                params.x = Math.max(0, Math.min(start.centerX()-radius, screen.widthPixels-params.width));
                params.y = Math.max(0, Math.min(start.centerY()-radius, screen.heightPixels-params.height));
                wm.addView(joystick, params);
                joystick.animate().alpha(1).setDuration(150).start();
                DictionaryOperation.overlayAdded(context);
            };
            private void drag(MotionEvent event) {
                float dx = event.getRawX()-downX, dy = event.getRawY()-downY;
                if (held) {
                    int next = OcrPickupMode.direction(dx, dy, 28*density);
                    if (next != direction) {
                        direction = next;
                        if (pressed != null && next >= 0) pressed.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                    }
                    if (joystick != null) joystick.select(direction);
                    return;
                }
                if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                    moved = true; main.removeCallbacks(hold);
                }
                if (!moved) return;
                dragging = true;
                int x = start.left+Math.round(dx), y = start.top+Math.round(dy);
                if (x == lastX && y == lastY) return;
                wm.getDefaultDisplay().getRealMetrics(screen);
                boolean flipped = pointer.trackDrag(x, y, start.height(), screen.heightPixels, density);
                int top = Math.round(pointer.clampBubbleTop(y, start.height(), screen.heightPixels, density));
                updateAim(host.move(x, top)); lastX = x; lastY = y;
                if (flipped) { sweep.clear(); path.clear(); selected = null; dwell.reset(); }
                showOverlay();
                if (armed && waiting && regions.isEmpty()) recordPoint();
                if (!ocrRequested) {
                    long remaining = dwell.move(aimX, aimY, event.getEventTime());
                    dwellProgress = dwell.progress();
                    main.removeCallbacks(activate); main.postAtTime(activate, event.getEventTime()+remaining);
                    main.removeCallbacks(dwellTick); main.postDelayed(dwellTick, 50);
                }
                if (armed && (!waiting || !regions.isEmpty())) select();
            }
            final Runnable stop = () -> {
                main.removeCallbacks(hold); main.removeCallbacks(activate); main.removeCallbacks(dwellTick); pressed = null;
            };
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (closed) return true;
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        cancel(); main.removeCallbacks(hold); main.removeCallbacks(activate); main.removeCallbacks(dwellTick);
                        mode = OcrPickupMode.WORD;
                        pointer.reset();
                        downX = event.getRawX(); downY = event.getRawY(); start = host.position();
                        stopTouch = stop;
                        updateAim(start); lastX = start.left; lastY = start.top; direction = -1;
                        moved = held = ocrRequested = false; pressed = view; dwell.reset(); dwellProgress = 0;
                        generation = gestureGeneration;
                        main.postDelayed(hold, 700); return true;
                    case MotionEvent.ACTION_MOVE:
                        if (generation == gestureGeneration) drag(event); return true;
                    case MotionEvent.ACTION_UP:
                        main.removeCallbacks(hold); main.removeCallbacks(activate); main.removeCallbacks(dwellTick);
                        if (generation != gestureGeneration) { pressed = null; return true; }
                        drag(event);
                        if (moved && !held && dwell.move(aimX, aimY, event.getEventTime()) == 0) activate.run();
                        pressed = null; main.removeCallbacks(activate);
                        dragging = false;
                        if (held) {
                            updateAim(start);
                            hideJoystick();
                            OcrPickupMode chosen = OcrPickupMode.forDirection(direction);
                            if (direction == 3) {
                                LookupDestinationSettings.get(context).toggleSystem();
                                startPickup(true);
                            }
                            else if (chosen != null) {
                                mode = chosen;
                                OcrLanguageSettings.get(context).setLanguage(chosen == OcrPickupMode.CHINESE
                                        ? OcrLanguageSettings.Language.CHINESE : chosen == OcrPickupMode.JAPANESE
                                        ? OcrLanguageSettings.Language.JAPANESE : OcrLanguageSettings.Language.MIXED);
                                startPickup(true);
                            }
                        } else if (moved) {
                            host.save();
                            if (armed) { released = true; if (!waiting) finish(); }
                        } else host.tap();
                        pointer.reset();
                        if (overlay != null) overlay.attachPointer();
                        if (!armed) hideOverlay();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        main.removeCallbacks(hold); main.removeCallbacks(activate); main.removeCallbacks(dwellTick); pressed = null;
                        if (moved) host.move(start.left, start.top);
                        cancel(); return true;
                    default: return true;
                }
            }
        };
    }
    private void startPickup(boolean immediatelyRelease) {
        if (!MainActivity.ScreenCaptureService.READY) { requestAuthorization(); return; }
        armed = waiting = true; released = immediatelyRelease;
        refining = false;
        final OcrLanguageSettings.Language language = OcrLanguageSettings.get(context).language();
        singleEnglishWord = mode == OcrPickupMode.ENGLISH || (mode == OcrPickupMode.WORD
                && language == OcrLanguageSettings.Language.ENGLISH);
        captureVisible = false;
        sweep.clear(); regions.clear(); selected = null;
        path.clear();
        if (path.isEmpty()) recordPoint();
        showOverlay();
        session = SystemClock.elapsedRealtimeNanos();
        final long requestedSession = session;
        Runnable capture = () -> {
            if (!armed || closed || session != requestedSession) return;
            context.startService(new Intent(context, MainActivity.ScreenCaptureService.class)
                    .setAction(MainActivity.ScreenCaptureService.ACT_OCR_PREVIEW)
                    .putExtra("session", requestedSession).putExtra("pickup_mode", mode.value)
                    .putExtra("language", language.value));
        };
        // Let the outgoing white direction ring leave the next display frame
        // before requesting capture; it must never cover the text being read.
        if (dismissingJoystick != null) main.postDelayed(capture, 160); else capture.run();
        main.removeCallbacks(timeout); main.postDelayed(timeout, OCR_TIMEOUT_MS);
    }
    private void requestAuthorization() {
        if (MainActivity.ScreenCaptureService.retiredPreviewTaskCount() >= 2) {
            fail(MainActivity.ScreenCaptureService.STALLED_ERROR); return;
        }
        cancel(); pendingAuthorization = true;
        context.startActivity(new Intent(context, MainActivity.OcrActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }
    private void hideJoystick() {
        if (closed && dismissingJoystick != null) {
            dismissingJoystick.animate().withEndAction(null).cancel();
            removeWindow(dismissingJoystick); dismissingJoystick = null;
        }
        if (joystick == null) return;
        OcrJoystickView outgoing = joystick; joystick = null;
        outgoing.animate().withEndAction(null).cancel();
        if (closed) { removeWindow(outgoing); return; }
        dismissingJoystick = outgoing;
        outgoing.animate().alpha(0).setDuration(140).withEndAction(() -> {
            if (dismissingJoystick != outgoing) return;
            removeWindow(outgoing); dismissingJoystick = null;
        }).start();
    }
    private void removeWindow(View view) {
        if (view == null) return;
        if (view instanceof SelectionView) removeWindow(((SelectionView)view).marker);
        try { wm.removeView(view); }
        catch (IllegalArgumentException ignored) { /* OEM window teardown may race the animation end. */ }
    }
    static String swipeDirection(float dx, float dy, float threshold) {
        if (Math.max(Math.abs(dx), Math.abs(dy)) < threshold) return null;
        return Math.abs(dy) >= Math.abs(dx) ? (dy < 0 ? "向上滑动" : "向下滑动") : (dx < 0 ? "向左滑动" : "向右滑动");
    }
    private void updateAim(Rect bubble) {
        aimBubble.set(bubble);
        wm.getDefaultDisplay().getRealMetrics(screen);
        aimY = pointer.update(bubble.top, bubble.bottom, screen.heightPixels, density);
        aimX = pointer.horizontalAim(bubble.exactCenterX() - (pointer.below() ? 2f : 6f), screen.widthPixels, density);
        if (overlay != null) overlay.invalidate();
    }
    private void recordPoint() {
        if (!path.isEmpty()) {
            float[] previous = path.get(path.size()-1);
            if (previous[0] == aimX && previous[1] == aimY) return;
        }
        // Covers the 10s recognition deadline even at 240 pointer samples/s.
        if (path.size() >= 4096) path.remove(1);
        path.add(new float[]{aimX, aimY});
    }
    private void select() {
        sweep.move(regions, aimX, aimY, 12*density, singleEnglishWord); selected = sweep.combined();
        if (overlay != null) overlay.invalidate();
    }
    static MultilingualOcrRecognizer.Region regionAt(List<MultilingualOcrRecognizer.Region> regions, float x, float y, float tolerance) {
        return MultilingualOcrRecognizer.regionAt(regions, x, y, tolerance);
    }
    private void showOverlay() {
        if (overlay != null) {
            overlay.frozen = null;
            overlay.attachPointer();
            if (overlayHiding) {
                overlayHiding = false; overlay.animate().withEndAction(null).cancel();
                overlay.animate().alpha(1).setDuration(140).start();
            }
            return;
        }
        if (!armed && !dragging) return;
        overlay = new SelectionView(context);
        overlay.setAlpha(0);
        wm.addView(overlay, overlayParams());
        overlay.attachPointer();
        overlay.animate().alpha(1).setDuration(140).start();
        DictionaryOperation.overlayAdded(context);
    }
    private void hideOverlay() {
        if (overlay == null || (overlayHiding && !closed)) return;
        SelectionView outgoing = overlay;
        outgoing.animate().withEndAction(null).cancel();
        if (closed) { removeWindow(outgoing); overlay = null; overlayHiding = false; return; }
        outgoing.freeze();
        overlayHiding = true;
        outgoing.animate().alpha(0).setDuration(140).withEndAction(() -> {
            if (overlay != outgoing || !overlayHiding) return;
            removeWindow(outgoing); overlay = null; overlayHiding = false;
        }).start();
    }
    private WindowManager.LayoutParams overlayParams() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(-1, -1,
                Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        if (Build.VERSION.SDK_INT >= 30) lp.setFitInsetsTypes(0);
        return lp;
    }
    private void finish() {
        if (!armed || refining) return;
        refining = true;
        waiting = true;
        Rect target = selected == null ? new Rect(Math.round(aimX-140*density), Math.round(aimY-36*density), Math.round(aimX+140*density), Math.round(aimY+36*density)) : selected.bounds;
        Intent request = new Intent(context, MainActivity.ScreenCaptureService.class)
                .setAction(MainActivity.ScreenCaptureService.ACT_OCR_REFINE).putExtra("session", session)
                .putExtra("target", target).putExtra("aim_x", aimX).putExtra("aim_y", aimY).putExtra("tolerance", 12*density);
        if (selected != null) {
            request.putExtra("seed", selected.text).putExtra("quality", selected.quality)
                    .putExtra("bounded_range", selected.boundedRange);
            int[] selectionBoxes = new int[sweep.picked.size()*4];
            for (int i=0;i<sweep.picked.size();i++) {
                Rect bounds=sweep.picked.get(i).bounds;
                selectionBoxes[i*4]=bounds.left;selectionBoxes[i*4+1]=bounds.top;
                selectionBoxes[i*4+2]=bounds.right;selectionBoxes[i*4+3]=bounds.bottom;
            }
            request.putExtra("selection_boxes",selectionBoxes);
        }
        context.startService(request);
        main.removeCallbacks(timeout); main.postDelayed(timeout, OCR_TIMEOUT_MS);
        if (overlay != null) overlay.invalidate();
    }
    private void fail(String error) { cancel(); Toast.makeText(context, error, Toast.LENGTH_LONG).show(); }
    void cancel() {
        if (stopTouch != null) { stopTouch.run(); stopTouch = null; }
        if (armed && MainActivity.ScreenCaptureService.READY) context.startService(new Intent(context, MainActivity.ScreenCaptureService.class)
                .setAction(MainActivity.ScreenCaptureService.ACT_OCR_CANCEL).putExtra("session", session));
        sweep.clear(); selected = null;
        hideOverlay();
        pointer.reset();
        armed = waiting = released = pendingAuthorization = dragging = captureVisible = refining = false; session++; gestureGeneration++;
        hideJoystick();
        main.removeCallbacks(timeout); regions.clear(); path.clear();
    }
    @Override public void close() { closed = true; cancel(); main.removeCallbacksAndMessages(null); context.unregisterReceiver(receiver); }
    private final class SelectionView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF ringRect = new RectF();
        private final View marker = new View(context) {
            @Override protected void onDraw(Canvas canvas) {
                float cx = getWidth()/2f, cy = getHeight()/2f;
                canvas.drawCircle(cx, cy, 4*density, pointerPaint);
                // Same translucent ink as the dot: opaque strokes would erase
                // glyphs from the MediaProjection input near the aim point.
                if (dwellProgress > 0f && dwellProgress < 1f) {
                    ringPaint.setColor(selected == null ? 0x66168af2 : 0x6600a777);
                    ringRect.set(cx-8*density, cy-8*density, cx+8*density, cy+8*density);
                    canvas.drawArc(ringRect, -90, dwellProgress*360, false, ringPaint);
                }
            }
        };
        private final WindowManager.LayoutParams markerParams = overlayParams();
        private final int[] location = new int[2];
        private Picture frozen;
        SelectionView(Context c) {
            super(c);
            ringPaint.setStyle(Paint.Style.STROKE); ringPaint.setStrokeWidth(1.5f*density);
            pointerPaint.setStyle(Paint.Style.STROKE); pointerPaint.setStrokeWidth(density);
            pointerPaint.setColor(selected == null ? 0x66168af2 : 0x6600a777);
            // A child surface follows the bubble without a separate screen-position redraw.
            markerParams.type = WindowManager.LayoutParams.TYPE_APPLICATION_PANEL;
            markerParams.flags &= ~WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
            markerParams.gravity = Gravity.TOP | Gravity.LEFT;
            animate().setUpdateListener(animation -> marker.setAlpha(getAlpha()));
        }
        void invalidateMarker() { marker.invalidate(); }
        void attachPointer() {
            IBinder token = host.anchor().getWindowToken();
            if (markerParams.token != token && marker.getParent() != null) wm.removeViewImmediate(marker);
            int x = Math.round(aimX-aimBubble.exactCenterX()), y = Math.round(pointer.update(aimBubble.top, aimBubble.bottom, screen.heightPixels, density)-aimBubble.exactCenterY());
            boolean changed = markerParams.x != x || markerParams.y != y || markerParams.width != aimBubble.width()
                    || markerParams.height != aimBubble.height();
            markerParams.token = token;
            markerParams.x = x; markerParams.y = y;
            markerParams.width = aimBubble.width(); markerParams.height = aimBubble.height();
            if (marker.getParent() == null) {
                marker.setAlpha(getAlpha()); wm.addView(marker, markerParams);
            } else if (changed) wm.updateViewLayout(marker, markerParams);
        }
        void freeze() {
            if (frozen != null || getWidth() <= 0 || getHeight() <= 0) return;
            frozen = new Picture();
            drawSelection(frozen.beginRecording(getWidth(), getHeight())); frozen.endRecording();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (frozen != null) { canvas.drawPicture(frozen); return; }
            drawSelection(canvas);
        }
        private void drawSelection(Canvas canvas) {
            getLocationOnScreen(location);
            canvas.save(); canvas.translate(-location[0], -location[1]);
            if (captureVisible && selected != null) {
                paint.setColor(0x6639c99a);
                for (MultilingualOcrRecognizer.Region region : sweep.picked)
                    canvas.drawRoundRect(region.bounds.left, region.bounds.top, region.bounds.right, region.bounds.bottom,
                            3*density, 3*density, paint);
            }
            // Keep glyph strokes visible in MediaProjection: opaque outlines
            // erase letters from the input before OCR can read them.
            pointerPaint.setColor(selected == null ? 0x66168af2 : 0x6600a777);
            marker.invalidate();
            if (!captureVisible) { canvas.restore(); return; }
            String tip = waiting ? (released ? "正在查词…" : "识别中 · 继续按住并拖动") : selected == null ? "移动准星对准文字 · 松手取词" : mode.label+" · 可来回划选 · 松手查词";
            paint.setTextSize(12*density);
            float width = paint.measureText(tip) + 24*density;
            float left = Math.max(8*density, Math.min(aimX-width/2, getWidth()-width-8*density));
            float tipY = aimBubble.exactCenterY()-102*density;
            float top = Math.min(getHeight()-38*density, Math.max(32*density, tipY));
            paint.setColor(waiting ? 0xe63c4654 : selected == null ? 0xe6168af2 : 0xe6008a68);
            canvas.drawRoundRect(left, top, left+width, top+30*density, 8*density, 8*density, paint);
            paint.setColor(Color.WHITE); canvas.drawText(tip, left+12*density, top+20*density, paint);
            canvas.restore();
        }
    }
}
