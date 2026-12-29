package com.limelight.folddesk.front;

import android.app.Activity;
import android.content.Intent;

import com.limelight.Game;
import com.limelight.R;
import com.limelight.nvstream.jni.MoonBridge;

import java.util.ArrayList;

/** 원격 화면(Game)에서 난 실패를 안내 화면으로 넘긴다. */
public final class GameFailure {
    private GameFailure() { }

    /**
     * 연결을 시작하다 실패했을 때
     *
     * @param unsent 다시 접속하는 동안 쳤지만 PC에 보내지 못한 글. 없으면 null.
     */
    public static void start(Activity game, String stage, int portFlags, int errorCode, int portTest, String message,
                             String unsent) {
        start(game, stage, portFlags, errorCode, portTest, message, unsent, false);
    }

    /** @param usedBefore 이미 쓰던 원격 화면이 다시 접속하던 중인지. 참이면 쓰는 중에 끊긴 것으로 안내한다. */
    public static void start(Activity game, String stage, int portFlags, int errorCode, int portTest, String message,
                             String unsent, boolean usedBefore) {
        Failure.Kind kind = Failure.ofStage(portFlags, errorCode, message, usedBefore);
        ArrayList<String> known = new ArrayList<>();
        if (kind == Failure.Kind.NO_START || kind == Failure.Kind.DROPPED) {
            known.add(game.getString(R.string.ff_known_stage, stage));
            if (errorCode != 0) {
                known.add(game.getString(R.string.ff_known_code, Failure.codeText(errorCode)));
            }
        }
        // 등록을 PC가 모르는 경우의 문장은 제목과 같은 말이라 다시 적지 않는다
        if (message != null && kind != Failure.Kind.UNPAIRED) {
            known.add(game.getString(R.string.ff_known_message, message));
        }
        addPorts(game, known, portFlags, portTest);
        show(game, kind, known, unsent);
    }

    /** 연결된 뒤에 끝났을 때. 정상 종료면 false를 돌려주고 아무것도 하지 않는다. */
    public static boolean terminated(Activity game, int errorCode, boolean wasConnected, int portFlags, int portTest,
                                     String unsent) {
        return terminated(game, errorCode, wasConnected, portFlags, portTest, unsent, false);
    }

    /** @param usedBefore 이 연결 전에도 쓰던 원격 화면인지. 참이면 쓰는 중에 끊긴 것으로 안내한다. */
    public static boolean terminated(Activity game, int errorCode, boolean wasConnected, int portFlags, int portTest,
                                     String unsent, boolean usedBefore) {
        Failure.Kind kind = Failure.ofTermination(errorCode, wasConnected, usedBefore);
        if (kind == null) {
            return false;
        }
        ArrayList<String> known = new ArrayList<>();
        switch (errorCode) {
            case MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC:
                known.add(game.getString(R.string.ff_known_no_video));
                break;
            case MoonBridge.ML_ERROR_NO_VIDEO_FRAME:
                known.add(game.getString(R.string.ff_known_no_frame));
                break;
            case MoonBridge.ML_ERROR_UNEXPECTED_EARLY_TERMINATION:
                known.add(game.getString(R.string.ff_known_early_end));
                break;
            case MoonBridge.ML_ERROR_PROTECTED_CONTENT:
                known.add(game.getString(R.string.ff_known_protected));
                break;
            case MoonBridge.ML_ERROR_FRAME_CONVERSION:
                known.add(game.getString(R.string.ff_known_encoder));
                break;
            default:
                known.add(game.getString(R.string.ff_known_code, Failure.codeText(errorCode)));
                break;
        }
        addPorts(game, known, portFlags, portTest);
        show(game, kind, known, unsent);
        return true;
    }

    /** 쓰던 화면이 다시 접속했지만 새 화면이 제때 오지 않았을 때 */
    public static void noFirstFrame(Activity game, String unsent) {
        ArrayList<String> known = new ArrayList<>();
        known.add(game.getString(R.string.ff_known_no_first_frame));
        show(game, Failure.Kind.DROPPED, known, unsent);
    }

    private static void addPorts(Activity game, ArrayList<String> known, int portFlags, int portTest) {
        if (portFlags != 0) {
            known.add(game.getString(R.string.ff_known_ports, MoonBridge.stringifyPortFlags(portFlags, ", ")));
        }
        if (portTest != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTest != 0) {
            known.add(game.getString(R.string.ff_known_blocked));
        }
    }

    private static void show(Activity game, Failure.Kind kind, ArrayList<String> known, String unsent) {
        Intent from = game.getIntent();
        Intent intent = StatusActivity.intent(game, kind, from.getStringExtra(Game.EXTRA_PC_NAME),
                from.getStringExtra(Game.EXTRA_PC_UUID), known);
        intent.putExtra(StatusActivity.EXTRA_APP_ID, from.getIntExtra(Game.EXTRA_APP_ID, 0));
        intent.putExtra(StatusActivity.EXTRA_APP_NAME, from.getStringExtra(Game.EXTRA_APP_NAME));
        intent.putExtra(StatusActivity.EXTRA_APP_HDR, from.getBooleanExtra(Game.EXTRA_APP_HDR, false));
        if (game.isInPictureInPictureMode()) {
            // 작은 창 안에 뜨지 않게 앱의 원래 화면 쪽에서 연다
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        StatusActivity.handOver(unsent);
        game.startActivity(intent);
        game.finish();
    }
}
