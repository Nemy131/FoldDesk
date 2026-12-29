package com.limelight.folddesk.front;

import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.nvstream.jni.MoonBridge;

/** 실패를 안내 화면의 종류와 짝짓는다. 구분할 수 없는 것은 구분하지 않는다. 화면 없이 시험한다. */
public final class Failure {
    private Failure() { }

    public enum Kind {
        /** PC가 응답하지 않음 */
        OFFLINE,
        /** 숫자를 넣기 전에 등록이 거절됨 */
        PAIR_REJECTED,
        /** 등록 숫자가 다름 */
        PAIR_WRONG_PIN,
        /** 다른 기기나 앱의 등록이 진행 중 */
        PAIR_BUSY,
        /** 등록이 끝나지 않았고 까닭을 모름 */
        PAIR_FAILED,
        /** 쓰는 중에 끊김 */
        DROPPED,
        /** PC가 이 기기를 등록된 기기로 받아들이지 않음 */
        UNPAIRED,
        /** PC는 응답했지만 화면을 열지 못함 */
        NO_START,
        /** 화면을 요청하다 통신이 끊겨 PC가 응답했는지 모름 */
        UNSURE
    }

    /** 등록이 끝난 결과. PAIRED면 null, 모르는 값은 PAIR_FAILED. */
    public static Kind ofPairing(PairState state) {
        if (state == null) {
            return Kind.PAIR_FAILED;
        }
        switch (state) {
            case PAIRED: return null;
            case PIN_WRONG: return Kind.PAIR_WRONG_PIN;
            case REJECTED_IMMEDIATELY: return Kind.PAIR_REJECTED;
            case ALREADY_IN_PROGRESS: return Kind.PAIR_BUSY;
            default: return Kind.PAIR_FAILED;
        }
    }

    /**
     * 연결을 시작하다 실패했을 때 (Game.stageFailed).
     * NvConnection은 PC에 요청하다 난 통신 오류만 TCP 47984와 47989를 함께 적고 번호를 0으로 준다.
     *
     * @param usedBefore 이 원격 화면이 이미 연결된 적이 있어, 쓰다가 다시 접속하던 중인지
     */
    public static Kind ofStage(int portFlags, int errorCode, String message, boolean usedBefore) {
        if (message != null && message.startsWith("Device not paired")) {
            return Kind.UNPAIRED;
        }
        if (usedBefore) {
            return Kind.DROPPED;
        }
        int request = MoonBridge.ML_PORT_FLAG_TCP_47984 | MoonBridge.ML_PORT_FLAG_TCP_47989;
        if (portFlags == request && errorCode == 0) {
            return isBrokenAnswer(message) ? Kind.NO_START : isUnreachable(message) ? Kind.OFFLINE
                    : isCertificateError(message) ? Kind.NO_START : Kind.UNSURE;
        }
        return Kind.NO_START;
    }

    /**
     * PC의 답을 받았지만 읽을 수 없을 때 NvHTTP가 내는 문장.
     * PC가 보낸 낱말이나 주소가 섞여 있으므로 다른 문장보다 먼저 본다.
     */
    private static boolean isBrokenAnswer(String message) {
        return message != null && (message.startsWith("Missing mandatory field in host response")
                || message.startsWith("Missing status_code attribute")
                || message.startsWith("Malformed ")
                || message.startsWith("HTTP response body ")
                // XML 해석기의 문장은 정해져 있지 않지만, 예외가 읽던 자리를 늘 이렇게 붙인다
                || message.contains("(position:")
                // 해석 오류를 IOException으로 감싼 것
                || message.startsWith("org.xmlpull.v1.XmlPullParserException")
                // 404(FileNotFoundException)는 요청한 주소만 적혀 온다
                || message.startsWith("http://") || message.startsWith("https://"));
    }

    /** 인증서를 받아야 날 수 있는 오류. PC가 답한 것이다. */
    private static boolean isCertificateError(String message) {
        return message != null && message.toLowerCase(java.util.Locale.ROOT).contains("certificate");
    }

    /** 주소로 가지 못했거나 답이 없었다는 뜻이 분명한 문장만 고른다. */
    static boolean isUnreachable(String message) {
        if (message == null) {
            return false;
        }
        String m = message.toLowerCase(java.util.Locale.ROOT);
        return m.contains("failed to connect") || m.contains("timeout") || m.contains("timed out")
                || m.contains("unable to resolve host") || m.contains("unreachable")
                || m.contains("refused") || m.contains("no route to host");
    }

    /**
     * 연결이 끝났을 때 (Game.connectionTerminated). 정상 종료는 null.
     *
     * @param wasConnected 연결이 맺어진 뒤인지. 첫 장면이 나왔다는 뜻은 아니다.
     * @param usedBefore   이 원격 화면을 그 전에 이미 쓰고 있었는지 (다시 접속한 연결)
     */
    public static Kind ofTermination(int errorCode, boolean wasConnected, boolean usedBefore) {
        switch (errorCode) {
            case MoonBridge.ML_ERROR_GRACEFUL_TERMINATION:
                return null;
            case MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC:
            case MoonBridge.ML_ERROR_NO_VIDEO_FRAME:
            case MoonBridge.ML_ERROR_UNEXPECTED_EARLY_TERMINATION:
                // moonlight-common-c는 이 연결에서 화면이 한 장도 나오지 않았을 때만 이 셋을 준다
                return usedBefore ? Kind.DROPPED : Kind.NO_START;
            default:
                return wasConnected || usedBefore ? Kind.DROPPED : Kind.NO_START;
        }
    }

    /** 오류 번호를 적는 방식. 큰 값은 16진수로 본다 (전부터 쓰던 규칙). */
    public static String codeText(int errorCode) {
        return Math.abs(errorCode) > 1000 ? Integer.toHexString(errorCode) : Integer.toString(errorCode);
    }
}
