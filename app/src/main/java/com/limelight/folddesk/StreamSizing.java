package com.limelight.folddesk;

import android.media.MediaCodecInfo;
import android.util.Range;

import com.limelight.LimeLog;
import com.limelight.binding.video.MediaCodecHelper;

/** PC에 요청할 화면 크기. PC는 실제 모니터를 그대로 보내므로 기기나 접힘과 상관없이 모니터 크기다. */
public final class StreamSizing {
    public static final int MONITOR_WIDTH = 3840, MONITOR_HEIGHT = 2160;

    private StreamSizing() {
    }

    /** 모니터 크기를 {w, h}로 돌려준다. 디코더가 그 폭을 받지 못하면 1920×1080이다. 0은 폭을 모른다는 뜻이다. */
    public static int[] monitor(int decoderWidth) {
        return decoderWidth > 0 && decoderWidth < MONITOR_WIDTH ? new int[]{1920, 1080}
                : new int[]{MONITOR_WIDTH, MONITOR_HEIGHT};
    }

    /**
     * 디코더가 받는 가장 넓은 폭(3840, 1920, 1280). 알 수 없으면 0. MediaCodecHelper를 먼저 준비해 두어야 한다.
     *
     * @param h264Only H.264만 쓰도록 설정했으면 HEVC 디코더가 더 넓어도 소용이 없다
     */
    public static int decoderWidth(boolean h264Only) {
        int avc = decoderWidth("video/avc");
        return h264Only ? avc : Math.max(avc, decoderWidth("video/hevc"));
    }

    private static int decoderWidth(String type) {
        MediaCodecInfo decoder = MediaCodecHelper.findProbableSafeDecoder(type, -1);
        if (decoder == null) {
            return 0;
        }
        Range<Integer> widths;
        try {
            widths = decoder.getCapabilitiesForType(type).getVideoCapabilities().getSupportedWidths();
        } catch (RuntimeException e) {
            // 이 물음에 예외를 내는 기기가 있다
            LimeLog.warning(type + ": " + e);
            return 0;
        }
        LimeLog.info(type + " supported width range: " + widths.getLower() + " - " + widths.getUpper());
        // 720p도 못 한다고 하면 이 정보는 믿지 않는다
        return !widths.contains(1280) ? 0 : widths.contains(3840) ? 3840 : widths.contains(1920) ? 1920 : 1280;
    }
}
