package com.limelight.folddesk;

/**
 * 스트림 화면(콘텐츠)의 확대 배율과 이동량을 계산한다. 안드로이드 API에 의존하지 않는다.
 *
 * <p>화면 좌표 = left + translation + content * scale (pivot은 0,0).
 */
public final class ViewportTransform {
    public static final float MIN_SCALE = 1f, MAX_SCALE = 6f;

    /** 이보다 작은 배율은 손 떨림으로 보고 확대되지 않은 것으로 친다. */
    private static final float ZOOMED_THRESHOLD = 1.01f;

    private float viewportWidth, viewportHeight;
    private float left, top, contentWidth, contentHeight;
    private float bottomInset;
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
        float newScale = clamp(scale * factor, MIN_SCALE, MAX_SCALE);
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
        panBy(shiftInto(left + translationX + contentX * scale, viewportWidth, margin),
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
                viewportWidth, viewportWidth) - left;
        translationY = constrainAxis(top + translationY, top, contentHeight,
                viewportHeight, visibleHeight()) - top;
    }

    /**
     * 한 축에서 콘텐츠 시작 위치를 제한한다.
     *
     * <p>위쪽 한계는 가림이 없을 때의 자리, 아래쪽 한계는 콘텐츠 끝이 가려지지 않은 영역의
     * 끝에 닿는 자리다. 그래서 가림이 생겨도 저절로 움직이지 않고, 없어지면 제자리로 온다.
     */
    private float constrainAxis(float position, float layoutStart, float layoutSize,
                                float viewport, float visible) {
        float size = layoutSize * scale;
        if (size > viewport) {
            return clamp(position, visible - size, 0f);
        }
        float rest = clamp(layoutStart + (layoutSize - size) / 2f, 0f, viewport - size);
        return clamp(position, Math.min(rest, visible - size), rest);
    }

    private static float shiftInto(float position, float extent, float margin) {
        float m = clamp(margin, 0f, extent / 2f);
        return clamp(position, m, extent - m) - position;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
