package com.limelight.folddesk;

/** 키보드 옆 칸에 무엇을 둘지 정한다. 기본은 늘 창 전환이고, "auto"일 때만 앱이 실제로 아는 신호로 바뀐다. */
public final class NowSlotRule {
    public static final String PREF_KEY = "folddesk_now_slot";
    public static final String AUTO = "auto";
    /** 칸이 바뀐 지 이만큼 지나야 누름을 받는다. */
    public static final long SETTLE_MS = 400;

    public enum Tool { SWAP, UNDO, COPY, PASTE, ZOOM, TASK }

    private NowSlotRule() {
    }

    /**
     * @param open     도구가 펼쳐져 다른 도구가 모두 보이는가
     * @param selected 방금 끌었거나 두 번 눌렀는가
     * @param copied   방금 복사를 눌렀는가
     */
    public static Tool choose(String mode, ToolLayout.Shape shape, boolean open, boolean selected,
                              boolean copied, boolean zoomed, boolean keyboard) {
        if (!AUTO.equals(mode)) {
            return open ? Tool.SWAP : fixed(mode);
        }
        if (open) {
            return Tool.SWAP;
        }
        boolean phone = shape == ToolLayout.Shape.PHONE || shape == ToolLayout.Shape.SHORT;
        if (phone && selected) {
            return Tool.COPY;
        }
        if (phone && copied) {
            return Tool.PASTE;
        }
        if (zoomed) {
            return Tool.ZOOM;
        }
        if (keyboard && shape != ToolLayout.Shape.TAB) {
            return Tool.UNDO;
        }
        return Tool.SWAP;
    }

    private static Tool fixed(String mode) {
        for (Tool tool : Tool.values()) {
            if (tool.name().equalsIgnoreCase(mode)) {
                return tool;
            }
        }
        return Tool.SWAP;
    }
}
