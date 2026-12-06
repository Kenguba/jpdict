package com.yuen.jpdict;

import android.graphics.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Collections;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Selects actual glyph bounds along the pointer path; a return pass keeps its extrema. */
final class OcrSweepSelection {
    private static final Pattern LATIN_WORD = Pattern.compile("[\\p{IsLatin}\\p{M}]+(?:[-'’][\\p{IsLatin}\\p{M}]+)*");
    final List<MultilingualOcrRecognizer.Region> picked = new ArrayList<>();
    private final List<MultilingualOcrRecognizer.Region> sources = new ArrayList<>();
    private boolean hasPoint, precise;
    private int rubDir;
    private MultilingualOcrRecognizer.Region automatic;
    private float lastX, lastY, peakX, anchorX, anchorY;

    void clear() {
        picked.clear(); sources.clear(); automatic = null;
        hasPoint = precise = false; rubDir = 0;
    }

    // Element-level fallback for model versions without symbol geometry.
    void touch(MultilingualOcrRecognizer.Region region, OcrPickupMode mode) {
        if (region == null || sources.contains(region)) return;
        if (distant(region) || sources.size() >= 64) clear();
        sources.add(region); rebuild();
    }

    void move(List<MultilingualOcrRecognizer.Region> regions, float x, float y, float tolerance) {
        move(regions, x, y, tolerance, false);
    }

    void move(List<MultilingualOcrRecognizer.Region> regions, float x, float y, float tolerance, boolean singleEnglishWord) {
        if (singleEnglishWord) {
            // Hit-test individual tokens, never the union of a swept line.
            MultilingualOcrRecognizer.Region word = englishWordAt(regions, x, y, tolerance);
            if (automatic != null && withinWordTolerance(automatic.bounds, x, y, tolerance)
                    && (word == null || (!contains(word.bounds, x, y)
                    && distance(automatic.bounds, x, y) <= distance(word.bounds, x, y)))) word = automatic;
            if (word == null) { clear(); return; }
            if (automatic == null || !word.bounds.equals(automatic.bounds) || !word.text.equals(automatic.text)) {
                clear(); automatic = word;
            }
            updateRub(automatic.bounds, x, y, tolerance);
            lastX = x; lastY = y; hasPoint = true;
            picked.clear();
            picked.add(precise ? sliceX(automatic, rubLo(x), rubHi(x), true) : automatic);
            return;
        }
        MultilingualOcrRecognizer.Region touched = MultilingualOcrRecognizer.regionAt(regions, x, y, tolerance);
        boolean held = keep(touched, x, y, tolerance);
        if (held) touched = automatic;
        if (touched == null) {
            if (!picked.isEmpty()) {
                if (!precise) clear();
                else {
                    Rect nearby = bounds();
                    int unitH = lineUnit(nearby);
                    int padX = Math.max(unitH, Math.round(tolerance));
                    int padY = Math.max(Math.round(unitH * 0.75f), Math.round(tolerance));
                    nearby.inset(-padX, -padY);
                    if (!nearby.contains(Math.round(x), Math.round(y))) clear();
                }
            }
            if (picked.isEmpty()) hasPoint = false;
            return;
        }
        if (distant(touched) || sources.size() >= 64) clear();
        automatic = touched;
        updateRub(touched.bounds, x, y, tolerance);
        // Include every crossed symbol, even when Android coalesces a fast sweep
        // into just an endpoint. Returning across it never removes an endpoint.
        if (!held && hasPoint && Math.hypot(x-lastX, y-lastY) > 0.5f) {
            for (MultilingualOcrRecognizer.Region region : regions) {
                if (distant(region)) continue;
                if (region.symbols.isEmpty()) {
                    if (intersects(region.bounds, lastX, lastY, x, y)
                            && MultilingualOcrRecognizer.regionAt(regions,region.bounds.exactCenterX(),region.bounds.exactCenterY(),0)==region) add(region);
                } else for (int i=0; i<region.symbols.size(); i++) {
                    Rect b=region.symbols.get(i).bounds;
                    if (intersects(b, lastX, lastY, x, y)
                            && MultilingualOcrRecognizer.regionAt(regions,b.exactCenterX(),b.exactCenterY(),0)==region) add(region);
                }
            }
        }
        add(touched);
        lastX = x; lastY = y; hasPoint = true; rebuild();
    }

    static MultilingualOcrRecognizer.Region englishWordAt(List<MultilingualOcrRecognizer.Region> regions,
            float x, float y, float tolerance) {
        List<MultilingualOcrRecognizer.Region> words = new ArrayList<>();
        for (MultilingualOcrRecognizer.Region region : regions) {
            MultilingualOcrRecognizer.Region word = englishWordAt(region, x, y, tolerance);
            if (word != null) words.add(word);
        }
        return MultilingualOcrRecognizer.regionAt(words, x, y, tolerance);
    }

    static MultilingualOcrRecognizer.Region englishWordAt(MultilingualOcrRecognizer.Region region, float x, float y) {
        return englishWordAt(region, x, y, 0);
    }

    private static MultilingualOcrRecognizer.Region englishWordAt(MultilingualOcrRecognizer.Region region,
            float x, float y, float tolerance) {
        if (region == null || !withinWordTolerance(region.bounds, x, y, tolerance)) return null;
        List<MultilingualOcrRecognizer.Region> words = new ArrayList<>();
        Matcher match = LATIN_WORD.matcher(region.text);
        while (match.find()) {
            Rect wordBounds = new Rect();
            List<MultilingualOcrRecognizer.Symbol> wordSymbols = new ArrayList<>();
            int covered = match.start();
            for (MultilingualOcrRecognizer.Symbol symbol : region.symbols) {
                if (symbol.start < match.start() || symbol.end > match.end()) continue;
                wordBounds.union(symbol.bounds);
                wordSymbols.add(new MultilingualOcrRecognizer.Symbol(
                        symbol.start - match.start(), symbol.end - match.start(), symbol.bounds));
                if (symbol.start <= covered) covered = Math.max(covered, symbol.end);
            }
            if (covered < match.end()) {
                // Missing/partial glyph geometry is safe only for an element
                // that already represents one complete word. Never guess a
                // word's horizontal offset within a geometry-less whole line.
                if (!OcrPickupMode.ENGLISH.clean(region.text).equals(match.group())) continue;
                wordBounds.set(region.bounds); wordSymbols.clear();
            }
            if (wordBounds.isEmpty() || !withinWordTolerance(wordBounds, x, y, tolerance)) continue;
            MultilingualOcrRecognizer.Region word = new MultilingualOcrRecognizer.Region(match.group(), wordBounds);
            word.symbols.addAll(wordSymbols);
            word.quality = region.quality;
            word.boundedRange = true;
            word.selectedBounds.add(new Rect(wordBounds));
            words.add(word);
        }
        return MultilingualOcrRecognizer.regionAt(words, x, y, tolerance);
    }

    private static boolean withinWordTolerance(Rect bounds, float x, float y, float tolerance) {
        if (contains(bounds, x, y)) return true;
        // Limit snapping by text height, so a large screen-density tolerance
        // cannot reach a distant row or an unrelated word.
        float limit = Math.min(Math.max(0, tolerance), Math.max(2, bounds.height()/3f));
        return limit > 0 && distance(bounds, x, y) <= limit*limit;
    }
    private boolean keep(MultilingualOcrRecognizer.Region n, float x, float y, float t) {
        if (automatic == null || n == automatic || t <= 0 || !withinWordTolerance(automatic.bounds, x, y, t)) return false;
        if (n == null) return true;
        Rect b = automatic.bounds; float d = Math.min(t/2, Math.max(2, b.height()/4f));
        if (!contains(b, x, y)) return distance(b, x, y) < d*d;
        float ix = Math.min(d, b.width()/4f), iy = Math.min(d, b.height()/4f);
        return x < b.left+ix || x >= b.right-ix || y < b.top+iy || y >= b.bottom-iy || !contains(n.bounds, x, y);
    }

    private static boolean contains(Rect bounds, float x, float y) {
        return x >= bounds.left && x < bounds.right && y >= bounds.top && y < bounds.bottom;
    }

    private static double distance(Rect bounds, float x, float y) {
        double dx = Math.max(Math.max(bounds.left-x, x-bounds.right), 0);
        double dy = Math.max(Math.max(bounds.top-y, y-bounds.bottom), 0);
        return dx*dx+dy*dy;
    }

    private int lineUnit(Rect fallback) {
        if (automatic != null && automatic.bounds.height() > 0) return automatic.bounds.height();
        int h = 0;
        for (MultilingualOcrRecognizer.Region r : picked) h = Math.max(h, r.bounds.height());
        return h > 0 ? h : fallback.height();
    }

    private boolean distant(MultilingualOcrRecognizer.Region region) {
        if (picked.isEmpty()) return false;
        Rect nearby = bounds();
        int unitH = Math.max(region.bounds.height(), lineUnit(nearby));
        int dx = Math.max(0, Math.max(nearby.left - region.bounds.right, region.bounds.left - nearby.right));
        int dy = Math.max(0, Math.max(nearby.top - region.bounds.bottom, region.bounds.top - nearby.bottom));
        return dy > unitH * 1.5f || dx > unitH * 2f;
    }

    private void add(MultilingualOcrRecognizer.Region region) {
        if (!sources.contains(region) && sources.size() < 64) sources.add(region);
    }

    private void updateRub(Rect bounds, float x, float y, float tolerance) {
        float threshold = Math.max(2, Math.min(bounds.height()/4f,
                tolerance > 0 ? tolerance/2 : Float.MAX_VALUE));
        if (rubDir == 0) {
            if (!hasPoint) { peakX = x; return; }
            float dx = x - peakX;
            if (Math.abs(dx) >= threshold) { rubDir = dx > 0 ? 1 : -1; peakX = x; }
            return;
        }
        if (rubDir * (x - peakX) > 0) { peakX = x; return; }
        if (rubDir * (peakX - x) >= threshold) {
            anchorX = peakX; anchorY = y; peakX = x; rubDir = -rubDir; precise = true;
        }
    }

    private float rubLo(float x) { return Math.min(anchorX, x); }
    private float rubHi(float x) { return Math.max(anchorX, x); }

    private static MultilingualOcrRecognizer.Region sliceX(MultilingualOcrRecognizer.Region region,
            float lo, float hi, boolean fallback) {
        if (!region.symbols.isEmpty()) {
            int first = -1, last = -1;
            for (int i = 0; i < region.symbols.size(); i++) {
                Rect b = region.symbols.get(i).bounds;
                float pad = b.width() * 0.25f;
                if (b.right - pad > lo && b.left + pad < hi) {
                    if (first < 0) first = i;
                    last = i;
                }
            }
            if (first < 0) {
                if (!fallback) return null;
                first = last = symbolAt(region, (lo + hi) * 0.5f, region.bounds.exactCenterY());
            }
            return first >= 0 ? region.slice(first, last) : (fallback ? region : null);
        }
        int n = region.text.length(), w = region.bounds.width();
        if (n <= 1 || w <= 0) {
            if (fallback) return region;
            float pad = w * 0.25f;
            return region.bounds.right - pad > lo && region.bounds.left + pad < hi ? region : null;
        }
        float cw = w / (float) n, pad = cw * 0.25f;
        if (!fallback && (region.bounds.right - pad <= lo || region.bounds.left + pad >= hi)) return null;
        int s = Math.max(0, Math.min(n - 1, (int) Math.floor((lo - region.bounds.left + pad) / cw)));
        int e = Math.max(s, Math.min(n - 1, (int) Math.ceil((hi - region.bounds.left - pad) / cw) - 1));
        if (s > 0 && Character.isLowSurrogate(region.text.charAt(s))) s--;
        if (e + 1 < n && Character.isHighSurrogate(region.text.charAt(e))) e++;
        Rect b = new Rect(region.bounds.left + Math.round(s * cw), region.bounds.top,
                region.bounds.left + Math.round((e + 1) * cw), region.bounds.bottom);
        MultilingualOcrRecognizer.Region out = new MultilingualOcrRecognizer.Region(region.text.substring(s, e + 1), b);
        out.quality = region.quality; out.boundedRange = true; out.selectedBounds.add(new Rect(b));
        return out;
    }

    private void rebuild() {
        picked.clear();
        if (!precise) {
            if (automatic != null && sources.size() <= 1) { picked.add(automatic); return; }
            picked.addAll(sources);
            return;
        }
        float lo = rubLo(lastX), hi = rubHi(lastX);
        float yLo = Math.min(anchorY, lastY), yHi = Math.max(anchorY, lastY);
        if (automatic != null) {
            yLo = Math.min(yLo, automatic.bounds.top);
            yHi = Math.max(yHi, automatic.bounds.bottom);
        }
        for (MultilingualOcrRecognizer.Region source : sources) {
            float padY = source.bounds.height() * 0.25f;
            if (source.bounds.bottom - padY <= yLo || source.bounds.top + padY >= yHi) continue;
            MultilingualOcrRecognizer.Region piece = sliceX(source, lo, hi, false);
            if (piece != null) picked.add(piece);
        }
        if (picked.isEmpty() && automatic != null) picked.add(sliceX(automatic, lo, hi, true));
    }

    private static int symbolAt(MultilingualOcrRecognizer.Region region, float x, float y) {
        double best = Double.MAX_VALUE; int index = -1; boolean bestInside = false;
        for (int i=0; i<region.symbols.size(); i++) {
            Rect b = region.symbols.get(i).bounds;
            boolean inside = x >= b.left && x < b.right && y >= b.top && y < b.bottom;
            double dx = Math.max(Math.max(b.left-x, x-b.right), 0);
            double dy = Math.max(Math.max(b.top-y, y-b.bottom), 0);
            double distance = dx*dx+dy*dy;
            // Rect uses inclusive left/top and exclusive right/bottom. At a
            // shared edge the actual containing glyph wins over its neighbour.
            double rank = distance + Math.abs(b.exactCenterX()-x)*0.001;
            if ((inside && !bestInside) || (inside == bestInside && rank < best)) {
                best = rank; index = i; bestInside = inside;
            }
        }
        return index;
    }

    private static boolean intersects(Rect b, float x0, float y0, float x1, float y1) {
        float low = 0, high = 1;
        float[] start = {x0, y0}, delta = {x1-x0, y1-y0};
        int[] min = {b.left, b.top}, max = {b.right, b.bottom};
        for (int axis=0; axis<2; axis++) {
            if (Math.abs(delta[axis]) < 0.0001f) {
                if (start[axis] < min[axis] || start[axis] >= max[axis]) return false;
            } else {
                float a = (min[axis]-start[axis])/delta[axis], z = (max[axis]-start[axis])/delta[axis];
                low = Math.max(low, Math.min(a,z)); high = Math.min(high, Math.max(a,z));
                // Merely touching a neighbour's edge/corner is not a sweep
                // through that glyph. The endpoint itself is added by symbolAt.
                if (high <= low) return false;
            }
        }
        return true;
    }

    Rect bounds() {
        Rect bounds = new Rect();
        for (MultilingualOcrRecognizer.Region region : picked) bounds.union(region.bounds);
        return bounds;
    }

    MultilingualOcrRecognizer.Region combined() {
        if (picked.isEmpty()) return null;
        if (picked.size() == 1) return picked.get(0);
        List<MultilingualOcrRecognizer.Region> sorted = new ArrayList<>(picked);
        Collections.sort(sorted, (first, second) -> {
            int vertical = Integer.compare(first.bounds.centerY(), second.bounds.centerY());
            return vertical != 0 ? vertical : Integer.compare(first.bounds.left, second.bounds.left);
        });
        List<MultilingualOcrRecognizer.Region> ordered = new ArrayList<>();
        for (int index=0;index<sorted.size();) {
            MultilingualOcrRecognizer.Region anchor=sorted.get(index);
            List<MultilingualOcrRecognizer.Region> line=new ArrayList<>();line.add(anchor);index++;
            while(index<sorted.size() && Math.abs(sorted.get(index).bounds.centerY()-anchor.bounds.centerY())
                    <=Math.min(sorted.get(index).bounds.height(),anchor.bounds.height())/2)line.add(sorted.get(index++));
            Collections.sort(line, (first, second) -> Integer.compare(first.bounds.left, second.bounds.left));ordered.addAll(line);
        }
        StringBuilder text = new StringBuilder(); float quality = 0;
        MultilingualOcrRecognizer.Region previous = null;
        for (MultilingualOcrRecognizer.Region region : ordered) {
            if (previous != null) {
                if (Math.abs(previous.bounds.centerY()-region.bounds.centerY()) > Math.min(previous.bounds.height(), region.bounds.height())/2)text.append('\n');
                else if (needsSpace(previous, region)) text.append(' ');
            }
            text.append(region.text); quality += region.quality; previous = region;
        }
        MultilingualOcrRecognizer.Region combined = new MultilingualOcrRecognizer.Region(text.toString(), bounds());
        for (MultilingualOcrRecognizer.Region region : ordered) combined.selectedBounds.add(new Rect(region.bounds));
        combined.quality = quality / picked.size(); combined.boundedRange = true; return combined;
    }
    private static boolean needsSpace(MultilingualOcrRecognizer.Region previous, MultilingualOcrRecognizer.Region region) {
        if (previous.text.isEmpty() || region.text.isEmpty()) return false;
        int prevCp = previous.text.codePointBefore(previous.text.length());
        int nextCp = region.text.codePointAt(0);
        if (Character.isWhitespace(prevCp) || Character.isWhitespace(nextCp)) return false;
        boolean prevCjk = cjk(prevCp), nextCjk = cjk(nextCp);
        if (prevCjk && nextCjk) return false;
        if (isClosingPunct(nextCp) || isOpeningPunct(prevCp)) return false;
        int gap = region.bounds.left - previous.bounds.right;
        float unit = Math.min(previous.bounds.height(), region.bounds.height());
        if (isJoinerPunct(prevCp) || isJoinerPunct(nextCp)) return gap >= Math.max(1f, unit / 6f);
        if (prevCjk || nextCjk) return gap >= Math.max(1f, unit / 8f);
        if (isClosingPunct(prevCp)) return true;
        return gap > -Math.max(2f, unit / 6f);
    }

    private static boolean cjk(int codePoint) {
        return (codePoint>=0x3000 && codePoint<=0x30ff) || (codePoint>=0x3400 && codePoint<=0x9fff)
                || (codePoint>=0xac00 && codePoint<=0xd7af) || (codePoint>=0xf900 && codePoint<=0xfaff)
                || (codePoint>=0xff00 && codePoint<=0xff60) || (codePoint>=0xffe0 && codePoint<=0xffe6)
                || (codePoint>=0x20000 && codePoint<=0x323af);
    }

    private static boolean isClosingPunct(int cp) {
        return cp == ',' || cp == '.' || cp == '!' || cp == '?' || cp == ';' || cp == ':'
                || cp == ')' || cp == ']' || cp == '}' || cp == '%';
    }

    private static boolean isOpeningPunct(int cp) {
        return cp == '(' || cp == '[' || cp == '{' || cp == '$' || cp == '£' || cp == '€'
                || cp == '¥' || cp == '#' || cp == '@';
    }

    private static boolean isJoinerPunct(int cp) {
        return cp == '-' || cp == '\'' || cp == '’' || cp == '/' || cp == '"';
    }
}
