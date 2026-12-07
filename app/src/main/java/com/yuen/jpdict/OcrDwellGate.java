package com.yuen.jpdict;

/**
 * Recognition intent is accumulated stillness, not uninterrupted stillness.
 * Speed comes from net displacement over a trailing 100ms window (the way
 * VelocityTracker reads a gesture): hand tremor oscillates, so its net
 * displacement stays near zero, while real travel keeps a high reading.
 * Inside the inner radius, still time banks toward DELAY_MS; between the
 * radii a stopped pointer first settles the anchor onto itself, then banks;
 * travel beyond the outer radius, or a fast flick out of the inner radius,
 * means a new target and clears the bank.
 */
final class OcrDwellGate {
    static final long DELAY_MS = 700;
    private static final long WINDOW_MS = 100;
    private static final int SAMPLES = 16;
    private final float inner, outer, stillSpeed, flickSpeed;
    private final float[] sampleX = new float[SAMPLES], sampleY = new float[SAMPLES];
    private final long[] sampleT = new long[SAMPLES];
    private int sampleCount;
    private float anchorX, anchorY, lastX, lastY;
    private long lastNow, accumulated;
    private boolean started;
    OcrDwellGate(float innerRadius, float outerRadius, float stillSpeedPerSecond) {
        inner = innerRadius; outer = outerRadius;
        stillSpeed = stillSpeedPerSecond; flickSpeed = stillSpeedPerSecond * 10;
    }
    void reset() { started = false; sampleCount = 0; accumulated = 0; }
    float progress() { return started ? Math.min(1f, accumulated / (float) DELAY_MS) : 0f; }
    long move(float nextX, float nextY, long now) {
        if (!started) {
            anchorX = lastX = nextX; anchorY = lastY = nextY; lastNow = now;
            accumulated = 0; started = true; addSample(nextX, nextY, now);
            return DELAY_MS;
        }
        long dt = Math.max(0, now - lastNow);
        addSample(nextX, nextY, now);
        float speed = windowSpeed(nextX, nextY, now);
        double dist = Math.hypot(nextX - anchorX, nextY - anchorY);
        if (dist > outer || (speed > flickSpeed && dist > inner)) {
            anchorX = nextX; anchorY = nextY; accumulated = 0;
        } else if (speed <= stillSpeed && dist <= inner) {
            accumulated += dt;
        } else if (speed <= stillSpeed && dist > 0) {
            // Stopped in the annulus: settle the anchor until this point sits
            // on the inner edge, then later samples start banking.
            double slide = (dist - inner) / dist;
            anchorX += (nextX - anchorX) * slide; anchorY += (nextY - anchorY) * slide;
        }
        lastX = nextX; lastY = nextY; lastNow = now;
        return Math.max(0, DELAY_MS - accumulated);
    }
    private void addSample(float x, float y, long now) {
        int drop = 0;
        while (drop < sampleCount && now - sampleT[drop] > WINDOW_MS) drop++;
        if (drop > 0) {
            sampleCount -= drop;
            System.arraycopy(sampleX, drop, sampleX, 0, sampleCount);
            System.arraycopy(sampleY, drop, sampleY, 0, sampleCount);
            System.arraycopy(sampleT, drop, sampleT, 0, sampleCount);
        }
        if (sampleCount == SAMPLES) {
            sampleCount--;
            System.arraycopy(sampleX, 1, sampleX, 0, sampleCount);
            System.arraycopy(sampleY, 1, sampleY, 0, sampleCount);
            System.arraycopy(sampleT, 1, sampleT, 0, sampleCount);
        }
        sampleX[sampleCount] = x; sampleY[sampleCount] = y; sampleT[sampleCount] = now;
        sampleCount++;
    }
    private float windowSpeed(float x, float y, long now) {
        if (sampleCount < 2 || now <= sampleT[0]) return 0f;
        double span = now - sampleT[0];
        return (float) (Math.hypot(x - sampleX[0], y - sampleY[0]) / span * 1000.0);
    }
}
