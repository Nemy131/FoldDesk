package com.limelight.folddesk;

/**
 * 스트림 화면(콘텐츠)의 확대 배율과 이동량을 계산한다. 안드로이드 API에 의존하지 않는다.
 *
 * <p>화면 좌표 = left + translation + content * scale (pivot은 0,0).
 */
public final class ViewportTransform {
    public static final float MIN_SCALE = 1f;
    /** 넓은 화면의 최대 배율. 좁은 화면에서는 {@link #setDetailWidth}가 더 늘린다. */
    public static final float MAX_SCALE = 6f;

    /** 이보다 작은 배율은 손 떨림으로 보고 확대되지 않은 것으로 친다. */
    private static final float ZOOMED_THRESHOLD = 1.01f;

    private float viewportWidth, viewportHeight;
    private float left, top, contentWidth, contentHeight;
    private float bottomInset;
    private float leftInset;
    private float detailWidth;
    private float scale = MIN_SCALE;
    private float translationX, translationY;

    public void setViewport(float width, float height) {
        if (width == viewportWidth && height == viewportHeight) {
            return;
        }
        viewportWidth = width;
        viewportHeight = height;
        onLayoutChanged();
    }

    /** 배율 1일 때 부모 안에서의 레이아웃 위치와 크기. */
    public void setContent(float left, float top, float width, float height) {
        if (left == this.left && top == this.top
                && width == contentWidth && height == contentHeight) {
            return;
        }
        this.left = left;
        this.top = top;
        contentWidth = width;
        contentHeight = height;
        onLayoutChanged();
    }

    /**
     * 뷰포트와 콘텐츠의 자리를 한꺼번에 바꾼다. 확대 중이면 가운데 보이던 내용을 가운데에 둔다.
     * 도구를 여닫거나 창이 바뀔 때 쓴다. 가리는 폭과 높이도 함께 받아, 보이던 가운데는 옛 자리와 옛 가림으로
     * 구한다. 자리가 그대로면 가림만 바꾼다.
     */
    public void setLayout(float viewportWidth, float viewportHeight,
                          float left, float top, float width, float height,
                          float bottomInset, float leftInset) {
        boolean keep = isZoomed() && contentWidth > 0f && contentHeight > 0f
                && this.viewportWidth > 0f && this.viewportHeight > 0f;
        float centerX = keep ? toContentX(this.viewportWidth / 2f) / contentWidth : 0f;
        float centerY = keep ? toContentY(visibleHeight() / 2f) / contentHeight : 0f;
        boolean changed = viewportWidth != this.viewportWidth || viewportHeight != this.viewportHeight
                || left != this.left || top != this.top || width != contentWidth || height != contentHeight;
        if (!changed) {
            setBottomInset(bottomInset);
            setLeftInset(leftInset);
            return;
        }
        this.bottomInset = Math.max(0f, bottomInset);
        this.leftInset = Math.max(0f, leftInset);
        this.viewportWidth = viewportWidth;
        this.viewportHeight = viewportHeight;
        this.left = left;
        this.top = top;
        contentWidth = width;
        contentHeight = height;
        // 넓어진 자리에서는 최대 배율이 줄 수 있다.
        scale = Math.min(scale, getMaxScale());
        if (keep) {
            centerOn(centerX, centerY);
        } else {
            onLayoutChanged();
        }
    }

    /** 배율을 정하고, 콘텐츠의 한 점(0~1 비율)을 보이는 영역의 가운데에 놓는다. */
    public void restore(float newScale, float centerX, float centerY) {
        scale = clamp(newScale, MIN_SCALE, getMaxScale());
        centerOn(centerX, centerY);
    }

    private void centerOn(float centerX, float centerY) {
        translationX = viewportWidth / 2f - left - centerX * contentWidth * scale;
        translationY = visibleHeight() / 2f - top - centerY * contentHeight * scale;
        constrain();
    }

    /**
     * 왼쪽에 서 있는 띠가 가리는 폭. 이만큼 내용을 오른쪽으로 밀 수 있게만 하고 저절로 움직이지는 않는다.
     * 0으로 되돌리면 제자리로 온다.
     */
    public void setLeftInset(float inset) {
        leftInset = Math.max(0f, inset);
        constrain();
    }

    public float getLeftInset() {
        return leftInset;
    }

    /** 키보드처럼 화면 아래를 가리는 영역의 높이. 이 호출만으로 배율 1의 화면이 움직이지는 않는다. */
    public void setBottomInset(float inset) {
        bottomInset = Math.max(0f, inset);
        constrain();
    }

    public float getBottomInset() {
        return bottomInset;
    }

    public float getScale() {
        return scale;
    }

    /**
     * 콘텐츠가 이 폭(px)이 될 때까지는 {@link #MAX_SCALE}을 넘어서도 확대하게 한다. 세로로 든 휴대폰에서는
     * 넓은 PC 화면이 아주 작게 놓여, 6배로도 글자가 작다.
     */
    public void setDetailWidth(float width) {
        detailWidth = width;
    }

    public float getMaxScale() {
        return contentWidth > 0f ? Math.max(MAX_SCALE, detailWidth / contentWidth) : MAX_SCALE;
    }

    public float getTranslationX() {
        return translationX;
    }

    public float getTranslationY() {
        return translationY;
    }

    public float getContentWidth() {
        return contentWidth;
    }

    public float getContentHeight() {
        return contentHeight;
    }

    public boolean isZoomed() {
        return scale > ZOOMED_THRESHOLD;
    }

    public boolean canPan() {
        return isZoomed() || bottomInset > 0f;
    }

    public void zoomBy(float factor, float focusX, float focusY) {
        if (!(factor > 0f) || Float.isInfinite(factor)) {
            return;
        }
        float newScale = clamp(scale * factor, MIN_SCALE, getMaxScale());
        float ratio = newScale / scale;
        translationX = focusX - (focusX - left - translationX) * ratio - left;
        translationY = focusY - (focusY - top - translationY) * ratio - top;
        scale = newScale;
        constrain();
    }

    public void panBy(float dx, float dy) {
        translationX += dx;
        translationY += dy;
        constrain();
    }

    /** 콘텐츠의 한 점이 가려지지 않은 영역의 margin 안쪽에 들어오도록 최소로 이동한다. */
    public void ensureVisible(float contentX, float contentY, float margin) {
        panBy(shiftInto(left + translationX + contentX * scale - leftInset,
                        viewportWidth - leftInset, margin),
                shiftInto(top + translationY + contentY * scale, visibleHeight(), margin));
    }

    public void reset() {
        scale = MIN_SCALE;
        translationX = 0f;
        translationY = 0f;
        constrain();
    }

    public float toContentX(float screenX) {
        return clamp((screenX - left - translationX) / scale, 0f, contentWidth);
    }

    public float toContentY(float screenY) {
        return clamp((screenY - top - translationY) / scale, 0f, contentHeight);
    }

    public float toScreenX(float contentX) {
        return left + translationX + contentX * scale;
    }

    public float toScreenY(float contentY) {
        return top + translationY + contentY * scale;
    }

    /** 화면의 한 점이 콘텐츠 밖으로 margin보다 멀리 떨어져 있는가. */
    public boolean isOutside(float screenX, float screenY, float margin) {
        return contentWidth > 0f && contentHeight > 0f
                && (screenX < toScreenX(0f) - margin || screenX > toScreenX(contentWidth) + margin
                || screenY < toScreenY(0f) - margin || screenY > toScreenY(contentHeight) + margin);
    }

    /**
     * 커서 위치를 보낼 때 곱할 정수. 줄어든 화면의 1px이 PC의 여러 픽셀이어도 그 사이를 가리킬 수 있게
     * 하면서, 기준 크기가 규약의 16비트를 넘지 않게 한다.
     */
    public static int positionScale(float width, float height) {
        float longest = Math.max(1f, Math.max(width, height));
        return Math.max(1, Math.min(8, (int) (Short.MAX_VALUE / longest)));
    }

    private float visibleHeight() {
        return Math.max(0f, viewportHeight - bottomInset);
    }

    private void onLayoutChanged() {
        if (!isZoomed()) {
            // 뷰포트와 콘텐츠가 차례로 바뀌는 중간 상태의 이동량이 남지 않게 한다.
            translationX = 0f;
            translationY = 0f;
        }
        constrain();
    }

    private void constrain() {
        if (viewportWidth <= 0f || viewportHeight <= 0f
                || contentWidth <= 0f || contentHeight <= 0f) {
            return; // 레이아웃 전
        }
        translationX = constrainAxis(left + translationX, left, contentWidth,
                viewportWidth, viewportWidth, leftInset) - left;
        translationY = constrainAxis(top + translationY, top, contentHeight,
                viewportHeight, visibleHeight(), 0f) - top;
    }

    /**
     * 한 축에서 콘텐츠 시작 위치를 제한한다.
     *
     * <p>위쪽 한계는 가림이 없을 때의 자리, 아래쪽 한계는 콘텐츠 끝이 가려지지 않은 영역의
     * 끝에 닿는 자리다. 그래서 가림이 생겨도 저절로 움직이지 않고, 없어지면 제자리로 온다.
     */
    private float constrainAxis(float position, float layoutStart, float layoutSize,
                                float viewport, float visible, float lead) {
        float size = layoutSize * scale;
        if (size > viewport) {
            return clamp(position, visible - size, lead);
        }
        float rest = clamp(layoutStart + (layoutSize - size) / 2f, 0f, viewport - size);
        return clamp(position, Math.min(rest, visible - size), Math.max(rest, lead));
    }

    private static float shiftInto(float position, float extent, float margin) {
        float m = clamp(margin, 0f, extent / 2f);
        return clamp(position, m, extent - m) - position;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
