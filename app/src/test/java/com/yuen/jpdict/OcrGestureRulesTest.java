package com.yuen.jpdict;

/** No Android/mock dependency: these are the rules used by the actual gesture. */
public final class OcrGestureRulesTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        OcrDwellGate dwell = new OcrDwellGate(24, 48, 15);
        check(dwell.move(100, 100, 1000) == 700, "A new area requires a full 700ms of banked stillness");
        for (long t = 1050; t <= 1600; t += 50) dwell.move(100, 100, t);
        check(dwell.move(100, 100, 1650) == 50, "Unbroken stillness banks toward the trigger");
        check(dwell.move(100, 100, 1700) == 0, "700ms of banked stillness permits OCR");
        check(dwell.progress() == 1f, "A completed dwell reports full progress");
        OcrDwellGate split = new OcrDwellGate(24, 48, 15);
        check(split.move(0, 0, 0) == 700, "Split dwell starts empty");
        for (long t = 50; t <= 250; t += 50) split.move(0, 0, t);
        check(split.move(0, 0, 300) == 400, "The first still stretch banks 300ms");
        check(split.move(15, 0, 350) == 400, "Moving inside the outer radius freezes the bank instead of clearing it");
        check(split.move(15, 0, 400) == 400, "The bank stays frozen while the pointer is still travelling");
        check(split.move(15, 0, 450) == 350, "Stopping again resumes banking where it left off");
        for (long t = 500; t <= 750; t += 50) split.move(15, 0, t);
        check(split.move(15, 0, 800) == 0, "Stillness split by a micro-adjustment still reaches 700ms in total");
        OcrDwellGate travel = new OcrDwellGate(24, 48, 15);
        travel.move(0, 0, 0);
        for (long t = 50; t <= 150; t += 50) travel.move(0, 0, t);
        check(travel.move(0, 0, 200) == 500, "Travel scenario banks 200ms first");
        check(travel.move(100, 0, 250) == 700, "Travel beyond the outer radius clears the bank and re-anchors");
        for (long t = 300; t <= 900; t += 50) travel.move(100, 0, t);
        check(travel.move(100, 0, 950) == 50 && travel.move(100, 0, 1000) == 0,
                "A replacement area permits capture at exactly 700ms of new stillness");
        OcrDwellGate flick = new OcrDwellGate(24, 48, 15);
        flick.move(0, 0, 0);
        for (long t = 50; t <= 150; t += 50) flick.move(0, 0, t);
        check(flick.move(0, 0, 200) == 500, "Flick scenario banks 200ms first");
        check(flick.move(40, 0, 250) == 700, "A fast flick out of the inner radius clears the bank even inside the outer radius");
        OcrDwellGate settle = new OcrDwellGate(24, 48, 15);
        check(settle.move(0, 0, 0) == 700, "Settle scenario starts empty");
        check(settle.move(10, 0, 100) == 700 && settle.move(20, 0, 200) == 700 && settle.move(30, 0, 300) == 700,
                "Slow travel into the annulus banks nothing yet");
        check(settle.move(30, 0, 350) == 700, "Stopping in the annulus settles the anchor before banking");
        check(settle.move(30, 0, 400) == 650, "After settling, stillness banks from the new anchor");
        for (long t = 450; t <= 950; t += 50) settle.move(30, 0, t);
        check(settle.move(30, 0, 1000) == 50 && settle.move(30, 0, 1050) == 0,
                "A stop anywhere inside the outer radius eventually dwells");
        OcrDwellGate tremor = new OcrDwellGate(24, 48, 15);
        tremor.move(100, 100, 1000);
        long tremorMid = -1, tremorEnd = -1;
        for (long t = 1050; t <= 3000; t += 50) {
            boolean odd = (t / 50) % 2 == 1;
            long remaining = tremor.move(odd ? 102 : 100, odd ? 101 : 100, t);
            if (t == 1500) tremorMid = remaining;
            tremorEnd = remaining;
        }
        check(tremorMid > 0 && tremorMid < 700, "Hand tremor inside the inner radius banks dwell instead of resetting it");
        check(tremorEnd == 0, "Sustained tremor-stillness still completes the dwell");
        OcrDwellGate half = new OcrDwellGate(24, 48, 15);
        half.move(0, 0, 0);
        for (long t = 50; t <= 350; t += 50) half.move(0, 0, t);
        check(half.progress() == .5f, "Progress reports the banked fraction for the ring");
        half.reset();
        check(half.progress() == 0f && half.move(0, 0, 900) == 700, "New gestures cannot inherit previous dwell");
        OcrDwellGate denseDwell = new OcrDwellGate(72, 144, 45);
        check(denseDwell.move(0, 0, 0) == 700 && denseDwell.move(0, 0, 50) == 650,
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
