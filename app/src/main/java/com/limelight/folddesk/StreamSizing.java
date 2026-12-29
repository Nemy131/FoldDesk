package com.limelight.folddesk;

/** 창 크기에 맞춰 호스트에 요청할 해상도를 고른다. 가상 모니터에 등록된 크기만 돌려준다. */
public final class StreamSizing {
    private static final int[][] SIZES = {
            {2184, 1968}, {1968, 2184}, // 폴드7 메인
            {2520, 1080}, {1080, 2520}, // 폴드7 커버
            {2960, 1848}, {1848, 2960}, // 탭 S8 울트라
    };

    /** 펼친 폴드에서 요청할 크기를 고르는 설정(기본 SharedPreferences). */
    public static final String PREF_FOLD_SIZE = "folddesk_fold_size";
    public static final String FOLD_SIZE_MONITOR = "monitor";
    public static final String FOLD_SIZE_LARGE = "large";

    private StreamSizing() {
    }

    /** 창 모양까지 보고 고른다. 펼친 폴드의 영상 자리는 늘 16:9라서 창 비율 대신 설정한 크기를 쓴다. */
    public static int[] chooseForWindow(int windowWidth, int windowHeight, float density, String foldSize) {
        if (density > 0f && ToolLayout.shapeOf(windowWidth / density, windowHeight / density)
                == ToolLayout.Shape.FOLD) {
            return FOLD_SIZE_LARGE.equals(foldSize) ? new int[]{1920, 1080} : new int[]{3840, 2160};
        }
        return choose(windowWidth, windowHeight);
    }

    /** 같은 크기가 있으면 그것을, 없으면 방향이 같은 것 중 화면비가 가장 가까운 것을 {w, h}로 돌려준다. */
    public static int[] choose(int windowWidth, int windowHeight) {
        int width = Math.max(1, windowWidth);
        int height = Math.max(1, windowHeight);
        boolean landscape = width >= height;
        double target = Math.log((double) width / height);

        int[] best = null;
        double bestDiff = Double.MAX_VALUE;
        for (int[] size : SIZES) {
            if ((size[0] >= size[1]) != landscape) {
                continue;
            }
            if (size[0] == width && size[1] == height) {
                return size.clone();
            }
            double diff = Math.abs(Math.log((double) size[0] / size[1]) - target);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = size;
            }
        }
        return best.clone();
    }
}
