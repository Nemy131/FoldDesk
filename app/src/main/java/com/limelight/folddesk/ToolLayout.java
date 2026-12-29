package com.limelight.folddesk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 원격 화면의 도구와 영상 자리를 dp로 계산한다. 안드로이드 API에 의존하지 않는다.
 *
 * <p>숫자는 ui-proposal 시안의 layout()에서 왔다. 오른손 기준으로 짜고 왼손이면 통째로 뒤집되,
 * 줄 안의 순서는 뒤집지 않는다. 시안에 없는 모양(가로로 든 커버, 분할 화면)은 {@link Shape#SHORT}가 맡는다.
 */
public final class ToolLayout {
    public enum Key {
        HANDLE, NOW, KEYBOARD, FLIP,
        UNDO, COPY, PASTE, TASK,
        ESC, TAB, DEL, HANGUL, LEFT, DOWN, UP, RIGHT,
        CTRL, SHIFT, ALT, WIN,
        TOUCH, PLACE, ZOOM, QUALITY, REFIT, OFF,
        LEFT_CLICK, RIGHT_CLICK
    }

    /** 기기 이름이 아니라 창 크기로 정한 모양. */
    public enum Shape {
        /** 세로로 긴 휴대폰 폭(커버). */
        PHONE,
        /** 낮거나 좁은 창. 가로로 든 커버와 작은 분할 화면. */
        SHORT,
        /** 정사각형에 가까운 큰 창(펼친 폴드). 위 16:9 영상, 아래 도구. */
        FOLD,
        TAB
    }

    public static final class Box {
        public final float x, y, w, h;

        Box(float x, float y, float w, float h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        public float right() {
            return x + w;
        }

        public float bottom() {
            return y + h;
        }

        public boolean contains(float px, float py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }

        @Override
        public String toString() {
            return "(" + x + "," + y + " " + w + "x" + h + ")";
        }
    }

    public static final class Cell {
        public final Key key;
        public final Box box;

        Cell(Key key, Box box) {
            this.key = key;
            this.box = box;
        }

        @Override
        public String toString() {
            return key + "" + box;
        }
    }

    /** 단위는 모두 dp. */
    public static final class Input {
        public float width, height;
        /** 카메라 구멍, 시스템 막대, 홈 동작 영역. */
        public float safeLeft, safeTop, safeRight, safeBottom;
        /** 창 아래쪽부터 잰 키보드 높이. 떠 있는 키보드는 0이다. */
        public float keyboard;
        /** 도구가 놓이는 쪽. */
        public boolean right = true;
        /** 기본 높이에서 아래로 옮긴 거리. */
        public float offset;
        public float fontScale = 1f;
        public int modifiers;
        public boolean open;
        /** 글쇠 면이면 true, "더보기" 면이면 false. */
        public boolean front = true;
    }

    /** 이보다 낮은 아래쪽 가림은 키보드가 아니라 막대(물리 키보드의 도구 줄 등)로 본다. */
    private static final float MIN_KEYBOARD = 100f;
    private static final float BIG_FONT = 1.5f;
    /** 오른쪽에 붙는 닫힌 띠는 창 스크롤 막대 폭만큼 안쪽에 선다. */
    private static final float STRIP_INSET = 16f;
    /** 닫힌 띠가 들어가지 않는 위(닫기 단추)와 아래(작업 표시줄). */
    private static final float CLEAR_TOP = 96f, CLEAR_BOTTOM = 48f;
    public static final float MIN_TOUCH = 48f;

    private static final List<Key> ARROWS = Arrays.asList(Key.LEFT, Key.DOWN, Key.UP, Key.RIGHT);
    private static final List<Key> MODS = Arrays.asList(Key.CTRL, Key.SHIFT, Key.ALT, Key.WIN);
    /** 좁은 자리에서 스크롤로 보여 주는 순서. */
    private static final Key[] ALL = {
            Key.CTRL, Key.SHIFT, Key.ALT, Key.WIN, Key.ESC, Key.TAB, Key.DEL, Key.UNDO, Key.COPY, Key.PASTE,
            Key.LEFT, Key.DOWN, Key.UP, Key.RIGHT, Key.TASK, Key.HANGUL, Key.ZOOM, Key.TOUCH, Key.QUALITY,
            Key.REFIT, Key.PLACE, Key.OFF};

    public final Shape shape;
    public final boolean right;
    /** 글자 크기가 커서 칸과 그림을 키운 배치. */
    public final boolean big;
    /** 키보드 위 한 띠로 모였거나 키보드가 배치에 영향을 준다. */
    public final boolean keyboardShown;
    /** 영상 틀. 이 안에서만 확대하고 옮긴다. */
    public Box view;
    /** true면 view 밖은 모두 도구 바탕이다. */
    public boolean opaque;
    /** 영상 위에 떠 있는 닫힌 띠. 없으면 null. */
    public Box strip;
    /** 영상 틀 안에서 띠나 키보드가 가린 아래쪽 높이. */
    public float bottomInset;
    public final List<Cell> cells = new ArrayList<>();
    /** 영상 틀과 겹칠 수 있는 불투명한 판. */
    public final List<Box> plates = new ArrayList<>();
    /** 스크롤하는 자리와 그 안의 칸(스크롤 자리 기준 좌표). */
    public Box scroll;
    public final List<Cell> scrollCells = new ArrayList<>();
    public float scrollContentHeight;
    public Box pad;
    /** 누르지 않는 상태 표시. */
    public Box status;
    public boolean statusRow;
    /** 띠 아래 끝의 기본 자리와 지금 자리, 끌어 옮길 수 있는 범위. */
    public float stripBase, stripBottom, stripMin, stripMax;

    private final Input in;
    private final float width, height, safeTop, safeBottom, near, far;
    /** 키보드 위로 보이는 높이. */
    private final float visible;

    public static Shape shapeOf(float width, float height) {
        float min = Math.min(width, height);
        if (min >= 600f) {
            return height >= width ? (height / width <= 1.35f ? Shape.FOLD : Shape.TAB)
                    : (width / height <= 1.2f ? Shape.FOLD : Shape.TAB);
        }
        return height > width && width >= 300f && height >= 600f ? Shape.PHONE : Shape.SHORT;
    }

    /** "위"와 "아래"가 기본에서 옮기는 거리. */
    public static float levelStep(Shape shape) {
        return shape == Shape.TAB ? 96f : 72f;
    }

    public static ToolLayout compute(Input in) {
        ToolLayout layout = new ToolLayout(in);
        layout.build();
        return layout;
    }

    private ToolLayout(Input in) {
        this.in = in;
        width = in.width;
        height = in.height;
        safeTop = in.safeTop;
        keyboardShown = in.keyboard >= MIN_KEYBOARD;
        safeBottom = keyboardShown ? in.safeBottom : Math.max(in.safeBottom, in.keyboard);
        visible = keyboardShown ? Math.max(0f, height - in.keyboard) : height;
        near = in.right ? in.safeRight : in.safeLeft;
        far = in.right ? in.safeLeft : in.safeRight;
        shape = shapeOf(width, height);
        right = in.right;
        big = in.fontScale >= BIG_FONT;
    }

    private void build() {
        if (shape == Shape.FOLD) {
            buildFold();
        } else if (!in.open) {
            buildClosed();
        } else if (shape == Shape.TAB) {
            if (keyboardShown) {
                buildTabBand();
            } else {
                buildTabOpen();
            }
        } else if (keyboardShown) {
            buildPhoneBand();
        } else if (shape != Shape.PHONE || !buildPhoneOpen()) {
            buildShortOpen();
        }
    }

    /** 이 자리의 누름이 PC로 가면 안 되는가. */
    public boolean covers(float x, float y) {
        if (opaque && !view.contains(x, y)) {
            return true;
        }
        if (strip != null && strip.contains(x, y)) {
            return true;
        }
        for (Box plate : plates) {
            if (plate.contains(x, y)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 확대하지 않은 영상(폭 w, 높이 h)의 윗변을 영상 틀에서 잰 자리. 틀의 가운데에 두되, 남는 자리가 있으면
     * 카메라 구멍, 키보드, 닫힌 띠를 피해 가장 적게 옮긴다. 피할 수 없으면 덜 가리는 쪽이다.
     */
    public float videoTop(float w, float h) {
        float center = Math.max(0f, (view.h - h) / 2f);
        float min = Math.max(0f, safeTop - view.y);
        float max = Math.min(view.h - bottomInset, height - safeBottom - view.y) - h;
        if (max < min) {
            return center;
        }
        float best = clamp(center, min, max);
        float x = view.x + (view.w - w) / 2f;
        if (strip == null || strip.x >= x + w || strip.right() <= x) {
            return best;
        }
        float[] others = {clamp(strip.y - view.y - h, min, max), clamp(strip.bottom() - view.y, min, max)};
        for (float top : others) {
            float less = hidden(best, h) - hidden(top, h);
            if (less > 0.5f || less > -0.5f && Math.abs(top - center) < Math.abs(best - center)) {
                best = top;
            }
        }
        return best;
    }

    /** 영상에서 띠와 나란한 높이. */
    private float hidden(float top, float h) {
        return Math.max(0f, Math.min(top + h, strip.bottom() - view.y) - Math.max(top, strip.y - view.y));
    }

    // ---- 크기 ----

    private float stripWidth() {
        return big ? (shape == Shape.TAB ? 92f : 76f) : (shape == Shape.TAB ? 56f : 48f);
    }

    private float slotHeight() {
        return big ? 64f : (shape == Shape.TAB ? 56f : 48f);
    }

    private float railHeight() {
        return big ? 64f : 48f;
    }

    private float handleHeight() {
        int n = in.modifiers;
        return big ? 112f + Math.max(0, n - 2) * 26f + (n > 1 ? 6f : 0f) : 66f;
    }

    private List<Key> mainKeys() {
        List<Key> keys = new ArrayList<>();
        keys.add(Key.HANDLE);
        if (shape == Shape.TAB) {
            keys.addAll(Arrays.asList(Key.UNDO, Key.COPY, Key.PASTE));
        }
        keys.addAll(Arrays.asList(Key.NOW, Key.KEYBOARD));
        return keys;
    }

    /** 자리가 모자라면 덜 급한 칸부터 뺀다. 손잡이는 늘 남는다. */
    private List<Key> mainKeysWithin(float room) {
        List<Key> keys = mainKeys();
        for (Key key : new Key[]{Key.UNDO, Key.COPY, Key.PASTE, Key.NOW, Key.KEYBOARD}) {
            if (mainHeight(keys, slotHeight()) <= room) {
                break;
            }
            keys.remove(key);
        }
        return keys;
    }

    private float mainHeight(List<Key> keys, float slot) {
        return handleHeight() + (keys.size() - 1) * slot;
    }

    // ---- 놓기 ----

    private float mirror(float x, float w) {
        return right ? x : width - x - w;
    }

    private void cell(Key key, float x, float y, float w, float h) {
        cells.add(new Cell(key, new Box(mirror(x, w), y, w, h)));
    }

    private void plate(float x, float y, float w, float h) {
        plates.add(new Box(mirror(x, w), y, w, h));
    }

    private void row(float x, float y, float w, float h, Key... keys) {
        float start = mirror(x, keys.length * w);
        for (int i = 0; i < keys.length; i++) {
            cells.add(new Cell(keys[i], new Box(start + i * w, y, w, h)));
        }
    }

    private void column(List<Key> keys, float x, float top, float slot) {
        float y = top;
        for (Key key : keys) {
            float h = key == Key.HANDLE ? handleHeight() : slot;
            cell(key, x, y, stripWidth(), h);
            y += h;
        }
    }

    /** 띠에서 위아래로 이어지는 칸. 아래에 자리가 없으면 위로, 위에도 없으면 다시 아래로 넘긴다. */
    private void rail(float x, float top, float h, List<Key> ups, List<Key> downs, float limit) {
        float rh = railHeight();
        int below = Math.max(0, (int) Math.floor((limit - top - h + 0.5f) / rh));
        int above = Math.max(0, (int) Math.floor((top - safeTop + 0.5f) / rh));
        List<Key> up = new ArrayList<>(downs.subList(Math.min(below, downs.size()), downs.size()));
        up.addAll(ups);
        List<Key> down = new ArrayList<>(downs.subList(0, Math.min(below, downs.size())));
        if (up.size() > above) {
            down.addAll(up.subList(above, up.size()));
            up = up.subList(0, above);
        }
        for (int i = 0; i < up.size(); i++) {
            cell(up.get(i), x, top - (i + 1) * rh, stripWidth(), rh);
        }
        for (int i = 0; i < down.size(); i++) {
            cell(down.get(i), x, top + h + i * rh, stripWidth(), rh);
        }
    }

    private boolean railFits(float top, float h, int count, float limit) {
        float rh = railHeight();
        return Math.max(0, Math.floor((limit - top - h + 0.5f) / rh))
                + Math.max(0, Math.floor((top - safeTop + 0.5f) / rh)) >= count;
    }

    private void grid(Key[] keys, float x, float y, float w, float h, int columns, float rowHeight) {
        scroll = new Box(mirror(x, w), y, w, h);
        int rows = (keys.length + columns - 1) / columns;
        scrollContentHeight = rows * rowHeight;
        float cw = (scrollContentHeight > h + 0.5f ? w - 8f : w) / columns;
        for (int i = 0; i < keys.length; i++) {
            scrollCells.add(new Cell(keys[i],
                    new Box(i % columns * cw, i / columns * rowHeight, cw, rowHeight)));
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private void placeStrip(float min, float max) {
        stripBase = height * (shape == Shape.TAB ? 634f / 924f : 726f / 960f);
        stripMax = max;
        stripMin = Math.min(min, max);
        stripBottom = clamp(stripBase + in.offset, stripMin, stripMax);
    }

    /** 도구가 쓰고 남은 자리 전체를 쓰는 영상 틀. 카메라 구멍 쪽 여백은 뺀다. */
    private void restView(float w, float h) {
        view = new Box(mirror(far, w - far), 0f, w - far, h);
        opaque = true;
    }

    /** 배율 s로 줄여 도구 반대쪽 위에 붙인 영상 틀. */
    private void shrunkView(float s) {
        view = new Box(mirror(0f, width * s), 0f, width * s, height * s);
        opaque = true;
    }

    private void fullView() {
        view = new Box(0f, 0f, width, height);
    }

    // ---- 닫힘 ----

    private void buildClosed() {
        float limit = keyboardShown ? visible : height - safeBottom;
        List<Key> main = mainKeysWithin(limit - safeTop);
        float mh = mainHeight(main, slotHeight());
        float max = Math.min(height - CLEAR_BOTTOM, limit);
        if (max - mh < safeTop) {
            max = limit;
        }
        placeStrip(Math.max(mh + CLEAR_TOP, mh + safeTop), max);
        float sw = stripWidth();
        float x = width - near - sw - (right ? STRIP_INSET : 0f);
        column(main, x, stripBottom - mh, slotHeight());
        strip = new Box(mirror(x, sw), stripBottom - mh, sw, mh);
        fullView();
        bottomInset = in.keyboard;
    }

    // ---- 휴대폰 폭 ----

    /** ㄴ자: 옆 한 줄과 아래 두 줄. 세로 자리가 모자라면 false. */
    private boolean buildPhoneOpen() {
        float sw = stripWidth();
        float lower = big ? 176f + safeBottom : 96f + Math.max(16f, safeBottom);
        float lift = clamp(-in.offset, 0f, 72f);
        float top = height - lower - lift;
        float x = width - near - sw;
        List<Key> main = mainKeys();
        float mh = mainHeight(main, slotHeight());
        placeStrip(mh + safeTop, top);
        if (!railFits(stripBottom - mh, mh, 4, top)) {
            stripMax = top - railHeight();
            stripBottom = Math.min(stripBottom, stripMax);
            if (stripBottom - mh < safeTop || !railFits(stripBottom - mh, mh, 4, top)) {
                return false;
            }
        }
        float stripTop = stripBottom - mh;
        column(main, x, stripTop, slotHeight());
        rail(x, stripTop, mh, Arrays.asList(Key.PASTE, Key.COPY, Key.UNDO), Arrays.asList(Key.FLIP), top);
        float edge = width - near;
        if (big) {
            grid(in.front ? new Key[]{Key.ESC, Key.TAB, Key.CTRL, Key.SHIFT, Key.ALT, Key.DEL, Key.ZOOM,
                            Key.LEFT, Key.DOWN, Key.UP, Key.RIGHT}
                            : new Key[]{Key.HANGUL, Key.WIN, Key.TASK, Key.TOUCH, Key.QUALITY, Key.PLACE,
                            Key.REFIT, Key.OFF},
                    far, top, edge - far, 176f, 4, 72f);
        } else {
            if (in.front) {
                row(edge - 288f, top, 48f, 48f, Key.ESC, Key.TAB, Key.CTRL, Key.SHIFT, Key.ALT, Key.DEL);
                row(edge - 240f, top + 48f, 48f, 48f, Key.ZOOM, Key.LEFT, Key.DOWN, Key.UP, Key.RIGHT);
            } else {
                row(edge - 288f, top, 72f, 48f, Key.HANGUL, Key.WIN, Key.TASK, Key.TOUCH);
                row(edge - 240f, top + 48f, 60f, 48f, Key.QUALITY, Key.PLACE, Key.REFIT, Key.OFF);
            }
            status(far, top, edge - 288f - far, 96f, false);
        }
        restView(x, top);
        return true;
    }

    /** 키보드 위 한 띠. 글자 크기는 그대로 두고 영상만 위로 올린다. */
    private void buildPhoneBand() {
        List<Key> main = mainKeys();
        float mh = mainHeight(main, slotHeight());
        float sw = stripWidth();
        float x = width - near - sw;
        if (visible - safeTop - mh < 120f) {
            buildRowBand();
            return;
        }
        float y = visible - mh;
        column(main, x, y, slotHeight());
        if (big || x - far < 240f) {
            float cw = big ? 64f : 48f;
            grid(ALL, far, y, x - far, mh, Math.max(1, (int) ((x - far - 8f) / cw)), big ? 76f : 54f);
        } else {
            float r = mh / 3f;
            row(x - 192f, y, 48f, r, Key.UNDO, Key.COPY, Key.PASTE, Key.FLIP);
            if (in.front) {
                row(x - 240f, y + r, 48f, r, Key.ESC, Key.TAB, Key.CTRL, Key.SHIFT, Key.ALT);
                row(x - 240f, y + 2f * r, 48f, r, Key.DEL, Key.LEFT, Key.DOWN, Key.UP, Key.RIGHT);
            } else {
                row(x - 240f, y + r, 48f, r, Key.HANGUL, Key.WIN, Key.TASK, Key.TOUCH, Key.ZOOM);
                row(x - 240f, y + 2f * r, 60f, r, Key.QUALITY, Key.PLACE, Key.REFIT, Key.OFF);
            }
            status(far, y, x - 240f - far, mh, false);
        }
        stripBase = stripBottom = stripMin = stripMax = visible;
        band(y);
    }

    /**
     * 낮은 창에서 키보드가 떴을 때: 손잡이, 키보드, 창 전환만 고정하고 나머지는 한 줄에서 스크롤한다.
     * 좁으면 창 전환도 스크롤하는 줄의 맨 앞에 둔다.
     */
    private void buildRowBand() {
        float h = handleHeight();
        float sw = stripWidth();
        float y = Math.max(0f, visible - h);
        float x = width - near - sw;
        cell(Key.HANDLE, x, y, sw, h);
        cell(Key.KEYBOARD, x - sw, y, sw, h);
        float room = x - sw - far;
        float cw = big ? 64f : 48f;
        List<Key> list = new ArrayList<>(Arrays.asList(ALL));
        if (room - sw >= 240f) {
            room -= sw;
            cell(Key.NOW, x - 2f * sw, y, sw, h);
        } else {
            list.add(0, Key.NOW);
        }
        grid(list.toArray(new Key[0]), far, y, room, h, Math.max(1, (int) ((room - 8f) / cw)), big ? 64f : 54f);
        stripBase = stripBottom = stripMin = stripMax = visible;
        band(y);
    }

    /** y부터 키보드까지를 도구가 쓴다. */
    private void band(float y) {
        plates.add(new Box(0f, y, width, visible - y));
        fullView();
        bottomInset = height - y;
    }

    /** 가로로 든 휴대폰은 옆에 여러 줄, 작은 세로 창은 아래에 한 판. */
    private void buildShortOpen() {
        float limit = height - safeBottom;
        float sw = stripWidth();
        float x = width - near - sw;
        float cw = big ? 64f : 48f;
        List<Key> main = mainKeysWithin(limit - safeTop);
        float mh = mainHeight(main, slotHeight());
        if (width >= height) {
            float room = limit - safeTop;
            int rows = Math.max(1, (int) ((room + 0.5f) / cw));
            int columns = (ALL.length + rows - 1) / rows;
            boolean scrolls = columns > 3 || (width - near - sw - columns * cw) < width * 0.55f;
            if (scrolls) {
                columns = (int) clamp((float) Math.floor((width * 0.45f - near - sw - 8f) / cw), 1f, 3f);
            }
            float gw = columns * cw + (scrolls ? 8f : 0f);
            placeStrip(mh + safeTop, limit);
            stripMin = stripMax = stripBottom;
            column(main, x, stripBottom - mh, slotHeight());
            grid(ALL, x - gw, safeTop, gw, room, columns, cw);
            restView(x - gw, height);
        } else {
            main = mainKeysWithin(Math.max(handleHeight(), (limit - safeTop) * 0.5f));
            mh = mainHeight(main, slotHeight());
            float y = limit - mh;
            stripBase = stripBottom = stripMin = stripMax = limit;
            column(main, x, y, slotHeight());
            grid(ALL, far, y, x - far, mh, Math.max(1, (int) ((x - far - 8f) / cw)), big ? 64f : 54f);
            restView(width - near, y);
        }
    }

    // ---- 태블릿 ----

    private void buildTabOpen() {
        float limit = height - safeBottom;
        float room = limit - safeTop;
        float sw = stripWidth();
        float x = width - near - sw;
        List<Key> list = in.front
                ? Arrays.asList(Key.ESC, Key.TAB, Key.CTRL, Key.SHIFT, Key.ALT, Key.DEL, Key.FLIP,
                Key.UP, Key.LEFT, Key.RIGHT, Key.DOWN, Key.WIN)
                : Arrays.asList(Key.HANGUL, Key.TASK, Key.TOUCH, Key.ZOOM, Key.QUALITY, Key.PLACE, Key.FLIP,
                Key.REFIT, Key.OFF);
        List<Key> main = mainKeys();
        float rails = 12f * 48f;
        float extra = 0f;
        if (!big && room >= handleHeight() + 5f * 48f + rails) {
            // 한 줄에 모두 들어가게, 모자라면 띠의 칸을 48dp까지 줄인다.
            float slot = Math.min(slotHeight(), (room - handleHeight() - rails) / 5f);
            float mh = mainHeight(main, slot);
            placeStrip(mh + safeTop, limit);
            int above = Math.round(clamp((stripBottom - mh - safeTop) / 48f, 0f, 12f));
            float top = Math.min(safeTop + above * 48f, limit - mh);
            column(main, x, top, slot);
            int flip = list.indexOf(Key.FLIP);
            List<Key> ups = new ArrayList<>(list.subList(0, flip));
            java.util.Collections.reverse(ups);
            rail(x, top, mh, ups, list.subList(flip, list.size()), limit);
        } else {
            main = mainKeysWithin(room);
            float mh = mainHeight(main, slotHeight());
            placeStrip(mh + safeTop, limit);
            column(main, x, stripBottom - mh, slotHeight());
            extra = big ? 92f : 56f;
            float rh = room / 12f;
            if (rh >= MIN_TOUCH) {
                for (int i = 0; i < list.size(); i++) {
                    cell(list.get(i), x - extra, safeTop + i * rh, extra, rh);
                }
            } else {
                grid(list.toArray(new Key[0]), x - extra, safeTop, extra, room, 1, MIN_TOUCH);
            }
        }
        shrunkView((x - extra) / width);
        float below = limit - view.h;
        if (!big && below >= 26f) {
            status(far + 24f, view.h, x - extra - far - 48f, Math.min(below, 56f), true);
        }
    }

    private void buildTabBand() {
        List<Key> all = Arrays.asList(Key.HANDLE, Key.KEYBOARD, Key.NOW, Key.PASTE, Key.COPY, Key.UNDO,
                Key.ESC, Key.TAB, Key.CTRL, Key.SHIFT, Key.ALT, Key.WIN, Key.DEL,
                Key.LEFT, Key.DOWN, Key.UP, Key.RIGHT, Key.HANGUL, Key.TASK, Key.TOUCH, Key.ZOOM,
                Key.QUALITY, Key.PLACE, Key.REFIT, Key.OFF);
        float usable = width - near - far;
        int per = Math.min(big ? 13 : all.size(), (int) (usable / (big ? 64f : 48f)));
        int rows = (all.size() + per - 1) / per;
        float w = usable / per;
        float first = handleHeight();
        float other = big ? 76f : 52f;
        float h = first + (rows - 1) * other;
        if (visible - safeTop - h < 120f) {
            buildRowBand();
            return;
        }
        float top = visible - h;
        for (int r = 0; r < rows; r++) {
            List<Key> keys = all.subList(r * per, Math.min(all.size(), (r + 1) * per));
            if (right) {
                keys = mirrored(keys);
            }
            float start = right ? width - near - keys.size() * w : near;
            float y = r == 0 ? top : top + first + (r - 1) * other;
            for (int i = 0; i < keys.size(); i++) {
                cells.add(new Cell(keys.get(i), new Box(start + i * w, y, w, r == 0 ? first : other)));
            }
        }
        stripBase = stripBottom = stripMin = stripMax = visible;
        band(top);
    }

    /** 순서를 뒤집되 방향키, 조합키, Esc·Tab처럼 함께 읽는 묶음 안은 그대로 둔다. */
    private static List<Key> mirrored(List<Key> keys) {
        List<Key> out = new ArrayList<>();
        for (int i = keys.size() - 1; i >= 0; ) {
            int start = i;
            while (start > 0 && group(keys.get(start - 1)) != 0 && group(keys.get(start - 1)) == group(keys.get(i))) {
                start--;
            }
            out.addAll(keys.subList(start, i + 1));
            i = start - 1;
        }
        return out;
    }

    private static int group(Key key) {
        return ARROWS.contains(key) ? 1 : MODS.contains(key) ? 2 : key == Key.ESC || key == Key.TAB ? 3 : 0;
    }

    // ---- 펼친 폴드 ----

    /** 위 16:9 영상, 아래 도구와 트랙패드. 여닫지 않으며 키보드가 떠도 영상 자리는 같다. */
    private void buildFold() {
        float left = in.safeLeft;
        float usable = width - in.safeLeft - in.safeRight;
        float barHeight = big ? 66f : 56f;
        float gap = 6f;
        float minTools = gap + barHeight + 5f * MIN_TOUCH;
        // 12dp 단위로 내림해 시안의 420dp와 같게 하고 아래쪽 두 줄의 자리를 남긴다.
        float ph = (float) Math.floor(
                Math.min(usable * 9f / 16f, height - safeTop - safeBottom - minTools) / 12f) * 12f;
        float pw = ph * 16f / 9f;
        view = new Box(left + (usable - pw) / 2f, safeTop, pw, ph);
        opaque = true;
        if (keyboardShown) {
            buildFoldBand(left, usable);
            return;
        }

        float bottom = height - safeBottom;
        float y0 = view.bottom() + gap;
        float y1 = y0 + barHeight;
        float r = (bottom - y1) / 5f;
        float cw = 84f;
        float q = big ? 96f : 76f;
        float edge = width - near;
        row(edge - 4f * q, y0, q, barHeight, Key.QUALITY, Key.PLACE, Key.REFIT, Key.OFF);
        status(far + 12f, y0, edge - 4f * q - 24f - far, barHeight, true);
        Key[][] outer = {{Key.ESC, Key.TAB}, {Key.UNDO, Key.DEL}, {Key.COPY, Key.PASTE},
                {Key.CTRL, Key.SHIFT}, {Key.ALT, Key.WIN}};
        Key[][] inner = {{Key.ZOOM, Key.TOUCH}, {Key.TASK, Key.NOW}, {Key.UP, Key.DOWN},
                {Key.LEFT, Key.RIGHT}, {Key.HANGUL, Key.KEYBOARD}};
        for (int i = 0; i < 5; i++) {
            row(far, y1 + i * r, cw, r, outer[i]);
            row(edge - 2f * cw, y1 + i * r, cw, r, inner[i]);
        }
        float px = left + 2f * cw;
        float w = usable - 4f * cw;
        float bh = big ? 70f : 58f;
        pad = new Box(px, y1, w, bottom - bh - y1);
        cells.add(new Cell(Key.LEFT_CLICK, new Box(px, bottom - bh, w / 2f, bh)));
        cells.add(new Cell(Key.RIGHT_CLICK, new Box(px + w / 2f, bottom - bh, w / 2f, bh)));
    }

    private void buildFoldBand(float left, float usable) {
        float room = visible - view.bottom();
        float h;
        if (!big && room >= 96f) {
            h = Math.min(room, 132f);
            float y = visible - h;
            float w = usable / 12f;
            // 양 끝 일곱 칸씩이 엄지가 닿는 자리다. 자주 쓰는 것은 거기에 둔다.
            Key[] upper = right
                    ? new Key[]{Key.ESC, Key.TAB, Key.UNDO, Key.WIN, Key.DEL, Key.QUALITY, Key.OFF, Key.PLACE,
                    Key.TOUCH, Key.UP, Key.COPY, Key.PASTE}
                    : new Key[]{Key.COPY, Key.PASTE, Key.UP, Key.TOUCH, Key.PLACE, Key.OFF, Key.QUALITY, Key.DEL,
                    Key.WIN, Key.ESC, Key.TAB, Key.UNDO};
            Key[] lower = right
                    ? new Key[]{Key.CTRL, Key.SHIFT, Key.ALT, Key.NOW, Key.HANGUL, Key.REFIT, Key.TASK, Key.ZOOM,
                    Key.LEFT, Key.DOWN, Key.RIGHT, Key.KEYBOARD}
                    : new Key[]{Key.KEYBOARD, Key.LEFT, Key.DOWN, Key.RIGHT, Key.ZOOM, Key.TASK, Key.REFIT,
                    Key.HANGUL, Key.NOW, Key.CTRL, Key.SHIFT, Key.ALT};
            for (int i = 0; i < 12; i++) {
                cells.add(new Cell(upper[i], new Box(left + i * w, y, w, h / 2f)));
                cells.add(new Cell(lower[i], new Box(left + i * w, y + h / 2f, w, h / 2f)));
            }
        } else {
            // 두 줄이 들어가지 않는다. 키보드 칸만 고정하고 나머지는 스크롤한다.
            float rowHeight = big ? 64f : MIN_TOUCH;
            h = clamp(room, rowHeight, 132f);
            float y = visible - h;
            float w = big ? 94f : usable / 12f;
            cell(Key.KEYBOARD, width - near - w, y, w, h);
            Key[] keys = new Key[ALL.length + 1];
            System.arraycopy(ALL, 0, keys, 0, 14);
            keys[14] = Key.NOW;
            System.arraycopy(ALL, 14, keys, 15, ALL.length - 14);
            grid(keys, far, y, usable - w, h, big ? 7 : 11, rowHeight);
        }
        float y = visible - h;
        plates.add(new Box(0f, Math.min(y, view.bottom()), width, visible - Math.min(y, view.bottom())));
        bottomInset = Math.max(0f, view.bottom() - y);
    }

    private void status(float x, float y, float w, float h, boolean row) {
        if (w >= 72f) {
            status = new Box(mirror(x, w), y, w, h);
            statusRow = row;
        }
    }
}
