package com.yuen.jpdict;

/**
 * Cumulative dwell gate backed by two scalar velocity buckets (zero heap arrays).
 * Velocity spans [BUCKET_MS, 2*BUCKET_MS] independent of touch sampling rate, so
 * 60-360Hz jitter averages out cleanly. Stopping requires SETTLE_MS of sustained
 * low speed (credited on confirmation); moving inside outer freezes the bank;
 * settling in the annulus re-anchors cleanly without float drift; leaving outer
 * or flicking past inner clears the bank. Returns 0 when ready, >0 remaining ms
 * while banking, or -1 while moving/confirming/frozen (never pre-arm timer).
 */
final class OcrDwellGate {
    static final long DELAY_MS = 700;
    private static final long BUCKET_MS = 100, SETTLE_MS = 100, MAX_DT_MS = 150;
    private final float innerSq, outerSq, still, flick;
    private float ax, ay, px, py, cx, cy;
    private long pt, ct, lastNow, stillMs, banked;
    private long delayMs = DELAY_MS;
    private boolean started;

    OcrDwellGate(float innerRadius, float outerRadius, float stillSpeedPerSecond) {
        innerSq = innerRadius * innerRadius; outerSq = outerRadius * outerRadius;
        still = stillSpeedPerSecond; flick = stillSpeedPerSecond * 12f;
    }
    void reset() { started = false; banked = stillMs = 0; delayMs = DELAY_MS; }
    /** One gesture may retarget its dwell (e.g. no live frame: ask for
     * authorization early instead of banking the full recognition dwell).
     * Restorable: a later call re-arms the full delay within the gesture. */
    void setDelay(long ms) { delayMs = Math.max(1, ms); }
    float progress() { return started ? Math.min(1f, banked / (float) delayMs) : 0f; }
    long move(float x, float y, long now) {
        if (!started) { started = true; banked = 0; reanchor(x, y, now); lastNow = now; return -1; }
        if (now < lastNow) now = lastNow;
        long dt = now - lastNow; lastNow = now;
        long span = now - pt;
        if (span <= 0) return stillMs < SETTLE_MS ? -1 : Math.max(0, delayMs - banked);
        float speed = (float) (Math.hypot(x - px, y - py) * 1000.0 / span);
        if (dt > BUCKET_MS) speed = Math.max(speed, (float) (Math.hypot(x - cx, y - cy) * 1000.0 / dt));
        if (now - ct >= BUCKET_MS) { px = cx; py = cy; pt = ct; cx = x; cy = y; ct = now; }
        float dx = x - ax, dy = y - ay, distSq = dx * dx + dy * dy;
        if (distSq > outerSq || (speed > flick && distSq > innerSq)) { banked = 0; reanchor(x, y, now); return -1; }
        if (speed > still) { stillMs = 0; return -1; }
        long step = Math.min(dt, MAX_DT_MS), prev = stillMs;
        stillMs += step;
        if (stillMs < SETTLE_MS) return -1;
        if (distSq > innerSq) { banked = 0; ax = x; ay = y; }
        banked += prev < SETTLE_MS ? stillMs : step;
        return Math.max(0, delayMs - banked);
    }
    private void reanchor(float x, float y, long now) {
        ax = px = cx = x; ay = py = cy = y; pt = ct = now; stillMs = 0;
    }
}
