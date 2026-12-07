package com.yuen.jpdict;

/** No Android/mock dependency: these are the rules used by the actual gesture. */
public final class OcrGestureRulesTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        OcrDwellGate dwell = new OcrDwellGate(24, 48, 15);
        check(dwell.move(100, 100, 1000) == -1, "First sample waits for sustained stillness");
        check(dwell.move(100, 100, 1050) == -1 && dwell.progress() == 0f, "Brief stillness below SETTLE_MS does not bank");
        check(dwell.move(100, 100, 1100) == 600, "Sustained stillness back-credits the confirmation stretch");
        for (long t = 1150; t <= 1600; t += 50) dwell.move(100, 100, t);
        check(dwell.move(100, 100, 1650) == 50, "Unbroken stillness banks toward the trigger");
        check(dwell.move(100, 100, 1700) == 0 && dwell.progress() == 1f, "700ms of banked stillness permits OCR");
        OcrDwellGate split = new OcrDwellGate(24, 48, 15);
        check(split.move(0, 0, 0) == -1, "Split dwell starts unconfirmed");
        for (long t = 50; t <= 350; t += 50) split.move(0, 0, t);
        check(split.move(0, 0, 400) == 300, "The first still stretch banks 400ms");
        check(split.move(15, 0, 450) == -1 && split.progress() == 400f / 700f, "Moving inside inner radius freezes bank and returns -1");
        long splitHit = -1;
        for (long t = 500; t <= 1200; t += 50) if (split.move(15, 0, t) == 0) { splitHit = t; break; }
        check(splitHit == 900, "Stopping after micro-adjustment resumes the 400ms bank to reach 700ms");
        OcrDwellGate travel = new OcrDwellGate(24, 48, 15);
        for (long t = 0; t <= 200; t += 50) travel.move(0, 0, t);
        check(travel.progress() == 200f / 700f, "Travel scenario banks 200ms first");
        check(travel.move(100, 0, 250) == -1 && travel.progress() == 0f, "Travel beyond outer radius clears bank and re-anchors");
        for (long t = 300; t <= 850; t += 50) travel.move(100, 0, t);
        check(travel.move(100, 0, 900) == 50 && travel.move(100, 0, 950) == 0,
                "A replacement area permits capture at exact 700ms (no stale velocity samples)");
        OcrDwellGate flick = new OcrDwellGate(24, 48, 15);
        for (long t = 0; t <= 200; t += 50) flick.move(0, 0, t);
        check(flick.move(40, 0, 250) == -1 && flick.progress() == 0f, "A fast flick out of inner clears bank even inside outer");
        OcrDwellGate gapMove = new OcrDwellGate(24, 48, 15);
        gapMove.move(0, 0, 0);
        check(gapMove.move(22, 0, 110) == -1 && gapMove.progress() == 0f, "Long-gap movement cannot masquerade as zero speed");
        OcrDwellGate gapFlick = new OcrDwellGate(24, 48, 15);
        for (long t = 0; t <= 600; t += 50) gapFlick.move(0, 0, t);
        check(gapFlick.move(40, 0, 720) == -1 && gapFlick.progress() == 0f, "Long-gap flick still clears banked stillness");
        OcrDwellGate clock = new OcrDwellGate(24, 48, 15);
        clock.move(0, 0, 1000); clock.move(0, 0, 1050); clock.move(0, 0, 1030);
        check(clock.move(0, 0, 1100) == 600, "Out-of-order timestamp never double-counts stillness");
        OcrDwellGate pause = new OcrDwellGate(24, 48, 15);
        pause.move(0, 0, 0); pause.move(0, 0, 40); pause.move(0, 0, 70);
        check(pause.move(20, 0, 100) == -1 && pause.progress() == 0f, "Sub-SETTLE_MS pause before moving is discarded");
        OcrDwellGate anr = new OcrDwellGate(24, 48, 15);
        anr.move(0, 0, 0);
        check(anr.move(0, 0, 500) == 550, "Single stalled gap while still is capped at MAX_DT_MS (150ms)");
        OcrDwellGate ulp = new OcrDwellGate(24, 48, 15);
        ulp.move(100, 237, 0); ulp.move(125, 260, 200);
        boolean ulpDone = false;
        for (long t = 250; t <= 1500; t += 50) if (ulp.move(125, 260, t) == 0) { ulpDone = true; break; }
        check(ulpDone, "Diagonal annulus stop avoids IEEE-754 float32 ULP permanent hang");
        OcrDwellGate creep = new OcrDwellGate(24, 48, 15);
        for (long t = 0; t <= 500; t += 50) creep.move(0, 0, t);
        float cx = 0; long ct = 500;
        for (int s = 0; s < 4; s++) {
            for (int k = 0; k < 7; k++) { ct += 50; cx += 4; creep.move(cx, 0, ct); }
            for (int k = 0; k < 4; k++) { ct += 50; creep.move(cx, 0, ct); }
        }
        check(creep.progress() < 0.3f, "Slow stepped creep across annulus cannot drag old bank across screen");
        OcrDwellGate freezeNearEnd = new OcrDwellGate(24, 48, 15);
        for (long t = 0; t <= 650; t += 50) freezeNearEnd.move(0, 0, t);
        check(freezeNearEnd.move(0, 0, 680) == 20, "680ms leaves 20ms remaining");
        check(freezeNearEnd.move(10, 0, 700) == -1, "Micro-moving with 20ms left freezes instead of returning pre-armable delay");
        OcrDwellGate settle = new OcrDwellGate(24, 48, 15);
        check(settle.move(0, 0, 0) == -1, "Settle scenario starts unconfirmed");
        check(settle.move(10, 0, 100) == -1 && settle.move(20, 0, 200) == -1 && settle.move(30, 0, 300) == -1,
                "Slow travel into annulus banks nothing yet");
        long settleHit = -1;
        for (long t = 350; t <= 1500; t += 50) if (settle.move(30, 0, t) == 0) { settleHit = t; break; }
        check(settleHit == 1100, "Stopping anywhere inside outer radius re-anchors and dwells");
        OcrDwellGate tremor100 = new OcrDwellGate(24, 48, 15);
        OcrDwellGate tremor150 = new OcrDwellGate(24, 48, 15);
        tremor100.move(100, 100, 1000); tremor150.move(100, 100, 1000);
        boolean t100Done = false, t150Done = false;
        for (long t = 1050; t <= 2500; t += 50) {
            boolean odd = ((t - 1000) / 50) % 2 == 1;
            if (tremor100.move(odd ? 102 : 100, odd ? 101 : 100, t) == 0) t100Done = true;
            boolean tri = ((t - 1000) / 50) % 3 == 1;
            if (tremor150.move(tri ? 102 : 100, tri ? 101 : 100, t) == 0) t150Done = true;
        }
        check(t100Done && t150Done, "Both 100ms- and 150ms-period inner hand tremor complete dwell");
        OcrDwellGate hiHz = new OcrDwellGate(24, 48, 15);
        boolean hiHit = false;
        for (int i = 0; i <= 240; i++) if (hiHz.move(100, 100, Math.round(i * 1000.0 / 240.0)) == 0) { hiHit = true; break; }
        check(hiHit, "240Hz sampling preserves full velocity window without truncation");
        OcrDwellGate half = new OcrDwellGate(24, 48, 15);
        for (long t = 0; t <= 350; t += 50) half.move(0, 0, t);
        check(half.progress() == .5f, "Progress reports banked fraction for the ring");
        half.reset();
        check(half.progress() == 0f && half.move(0, 0, 900) == -1, "New gestures cannot inherit previous dwell");
        OcrDwellGate denseDwell = new OcrDwellGate(72, 144, 45);
        check(denseDwell.move(0, 0, 0) == -1 && denseDwell.move(0, 0, 100) == 600,
                "High-density parameters bank with the same 700ms target");
        OcrPointerGeometry pointer = new OcrPointerGeometry();
        check(pointer.horizontalAim(122,1000,1)==122,
                "The chosen horizontal anchor is preserved before edge clamping");
        check(pointer.horizontalAim(0,1000,1)==4 && pointer.horizontalAim(1000,1000,1)==996,
                "The crosshair stays visible at both display edges");
        check(pointer.horizontalAim(2100,2160,2)==2100,
                "Horizontal anchors retain screen pixels across display densities");
        check(pointer.update(800,844,1000,1) == 774 && !pointer.below(), "Pointer normally stays 48dp above the bubble centre");
        check(!pointer.trackDrag(500,896,44,1000,1) && !pointer.below(), "Static entry above blind-zone origin never flips");
        check(!pointer.trackDrag(500,908,44,1000,1) && !pointer.below(), "First frame crossing blind-zone origin only arms downward tracking");
        check(!pointer.trackDrag(525,916,44,1000,1) && !pointer.below(), "Horizontal swipe inside bottom zone resets downward drag");
        check(!pointer.trackDrag(525,922,44,1000,1) && !pointer.trackDrag(525,918,44,1000,1) && !pointer.below(), "Upward pullback cancels downward drag");
        check(pointer.trackDrag(525,930,44,1000,1) && pointer.below() && pointer.update(930,974,1000,1) == 996, "Crossing blind-zone origin plus 12dp downward drag flips below");
        check(!pointer.trackDrag(525,858,44,1000,1) && !pointer.trackDrag(525,0,44,1000,1) && pointer.below(), "Once flipped below, pointer stays latched during the same press");
        float bottomTop = pointer.clampBubbleTop(956,44,1000,1);
        check(bottomTop == 926 && pointer.update(bottomTop,bottomTop+44,1000,1) == 996, "Reserved edge clearance exposes the bottommost pointer");
        pointer.reset();
        check(!pointer.below() && pointer.clampBubbleTop(0,44,1000,1) == 30 && pointer.update(30,74,1000,1) == 4, "Reset returns pointer above and keeps fixed centre offset on screen");
        pointer.reset();
        check(!pointer.trackDrag(500,1816,88,2000,2) && !pointer.trackDrag(500,1838,88,2000,2) && !pointer.below(), "Downward drag threshold scales with display density");
        check(pointer.trackDrag(500,1840,88,2000,2) && pointer.below() && pointer.update(1840,1928,2000,2) == 1980, "12dp downward drag at density 2 triggers below latch");
        for (float density : new float[]{.75f,1,1.5f,2,2.3f,2.625f,3.175f}) for (int size : new int[]{24,44,100}) {
            float height = Math.round(size*density), screen = 1000*density, offset = 48*density;
            pointer.reset();
            float normal = pointer.update(120*density,120*density+height,screen,density);
            check(Math.abs(normal-(120*density+height/2-offset))<.001f,
                    "All supported sizes use a 48dp centre offset above, including fractional densities");
            float top = Math.round(pointer.clampBubbleTop(0,height,screen,density));
            check(Math.abs(pointer.update(top,top+height,screen,density)-(top+height/2-offset))<.001f,
                    "Integer window positioning retains the upper offset at the display boundary");
            float originTop = (float)Math.ceil(screen - height - offset);
            check(!pointer.trackDrag(100, originTop, height, screen, density) && !pointer.below(),
                    "Crossing blind-zone origin alone does not flip before downward drag");
            check(pointer.trackDrag(100, originTop + (float)Math.ceil(12*density), height, screen, density) && pointer.below(),
                    "12dp downward drag past blind-zone origin latches below across densities and sizes");
            top = Math.round(pointer.clampBubbleTop(screen-height,height,screen,density));
            check(Math.abs(pointer.update(top,top+height,screen,density)-(top+height/2+offset))<.001f,
                    "All supported sizes retain the lower offset at the display boundary");
            check(top+height/2+offset<=screen-4*density+.001f,
                    "Rounded bubble bounds leave the full pointer radius inside the display");
        }
        check(OcrPickupMode.direction(0, -50, 28) == 0, "Up selects sentence");
        check(OcrPickupMode.direction(50, 0, 28) == 1, "Right selects Japanese");
        check(OcrPickupMode.direction(0, 50, 28) == 2 && OcrPickupMode.forDirection(2) == OcrPickupMode.CHINESE, "Down selects Chinese");
        check(OcrPickupMode.direction(-50, 0, 28) == 3, "Left selects the lookup destination toggle");
        check(OcrPickupMode.direction(18, 18, 28) == -1, "Diagonal finger jitter stays in the dead zone");
        check(OcrPickupMode.direction(25, -50, 28) == 0, "Sector chooses the dominant vertical direction");
        check(OcrPickupMode.forDirection(0) == OcrPickupMode.SENTENCE && OcrPickupMode.forDirection(3) == null, "Direction dispatch does not submit cancellation");
        check("Hold résumé naïve".equals(OcrPickupMode.ENGLISH.clean("中文 Hold 日本語 résumé 한국어 naïve 123")), "Only western letters survive mixed text");
        check("can't well-being l’été".equals(OcrPickupMode.ENGLISH.clean("can't well-being l’été")), "Internal apostrophes and hyphens remain words");
        check("foo bar".equals(OcrPickupMode.ENGLISH.clean("foo中文bar")), "Discarded scripts cannot join unrelated words");
        check(OcrPickupMode.ENGLISH.clean("中文 にほん 한국어 123 🙂").isEmpty(), "Non-Latin captures cannot trigger an English lookup");
        check("cafe\u0301".equals(OcrPickupMode.ENGLISH.clean("cafe\u0301")), "Decomposed Latin accents are retained");
        check("".equals(OcrPickupMode.ENGLISH.clean("αβγ кириллица العربية")), "Greek, Cyrillic and Arabic are excluded");
        String original = "中文 / 日本語 / 한국어\nAn entire sentence.";
        check(original.equals(OcrPickupMode.SENTENCE.clean(original)), "Sentence mode preserves all original scripts and line breaks");
        check(original.equals(OcrPickupMode.WORD.clean(original)), "Existing generic pickup text is never language-cleaned");
        check(OcrPickupMode.fromValue("old") == OcrPickupMode.WORD, "Unrecognized persisted/requested modes preserve normal pickup");
        System.out.println("OCR gesture rules: " + checks + " assertions passed");
    }
}
