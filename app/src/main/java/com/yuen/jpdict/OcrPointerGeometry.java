package com.yuen.jpdict;

/** OCR aim anchoring and bottom-zone downward-drag latch, independent of window layout timing. */
final class OcrPointerGeometry {
    static final float OFFSET_DP = 48, RADIUS_DP = 4, DOWN_DRAG_DP = 12;
    private boolean below, downTracking;
    private float downAnchorX, downAnchorY, downPeakY;

    void reset() { below = downTracking = false; }
    boolean below() { return below; }

    float horizontalAim(float x, float screenWidth, float density) {
        float radius = RADIUS_DP * density;
        return Math.max(radius, Math.min(x, screenWidth - radius));
    }

    boolean trackDrag(float rawX, float rawTop, float height, float screenBottom, float density) {
        if (below) return false;
        if (rawTop + height < screenBottom - OFFSET_DP * density) { downTracking = false; return false; }
        if (!downTracking || rawTop < downPeakY - 2 * density) {
            downAnchorX = rawX; downAnchorY = rawTop; downPeakY = rawTop; downTracking = true;
            return false;
        }
        if (rawTop <= downPeakY) return false;
        downPeakY = rawTop;
        float dy = rawTop - downAnchorY;
        if (Math.abs(rawX - downAnchorX) > dy) { downAnchorX = rawX; downAnchorY = rawTop; return false; }
        if (dy < DOWN_DRAG_DP * density) return false;
        below = true; downTracking = false;
        return true;
    }

    float update(float bubbleTop, float bubbleBottom, float screenBottom, float density) {
        float y = (bubbleTop + bubbleBottom)/2 + (below ? 1 : -1) * OFFSET_DP * density;
        return Math.max(RADIUS_DP * density, Math.min(y, screenBottom - RADIUS_DP * density));
    }

    private float clearance(float height, float density) {
        return Math.max(0, (OFFSET_DP + RADIUS_DP) * density - height/2);
    }

    float clampBubbleTop(float top, float height, float screenBottom, float density) {
        float clearance = (float)Math.ceil(clearance(height, density));
        return Math.max(below ? 0 : clearance, Math.min(top, screenBottom - height - (below ? clearance : 0)));
    }
}
