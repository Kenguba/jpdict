package com.yuen.jpdict;

/** No Android/mock dependency: these are the rules used by the actual gesture. */
public final class OcrGestureRulesTest {
    private static int checks;
    private static void check(boolean value, String message) {
        checks++; if (!value) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        OcrDwellGate dwell = new OcrDwellGate(12);
        check(dwell.move(100, 100, 1000) == 1000, "A new area requires a full 1000ms");
        check(dwell.move(102, 99, 1100) == 900, "Small jitter preserves dwell");
        check(dwell.move(110, 100, 1999) == 1, "999ms does not arm OCR");
        check(dwell.move(100, 101, 2000) == 0, "1000ms permits OCR");
        check(dwell.move(125, 100, 1520) == 1000, "Travel to another area restarts dwell");
        dwell.reset(); check(dwell.move(125, 100, 1600) == 1000, "New gestures cannot inherit previous dwell");
        OcrDwellGate denseDwell = new OcrDwellGate(48);
        check(denseDwell.move(100,100,2000)==1000, "High-density pointer areas use their configured pixel radius");
        check(denseDwell.move(140,100,2050)==950, "A fixed forty-pixel move is still jitter inside a 48px area");
        check(denseDwell.move(149,100,2051)==1000, "Travel beyond the actual radius replaces the previous deadline");
        check(denseDwell.move(149,100,3050)==1 && denseDwell.move(149,100,3051)==0,
                "A replacement pointer area permits capture at exactly 1000ms, never at 999ms");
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
