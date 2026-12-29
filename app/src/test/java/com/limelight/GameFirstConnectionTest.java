package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.preference.PreferenceManager;
import android.view.PixelCopy;
import android.view.SurfaceHolder;

import com.limelight.folddesk.update.FakeGitHub;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.NvConnectionListener;
import com.limelight.nvstream.av.audio.AudioRenderer;
import com.limelight.nvstream.av.video.VideoDecoderRenderer;

import org.junit.Before;
import org.junit.Test;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.MediaCodecInfoBuilder;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowMediaCodecList;

import java.util.ArrayList;

/** 첫 연결 중에 나갔다 오거나 접어도 연결 중 화면이 다시 뜨고, 연결은 한 번씩만 시작되는지 본다. */
@Config(shadows = GameFirstConnectionTest.FakeConnection.class)
public class GameFirstConnectionTest extends GameTestBase {
    /** 네트워크를 쓰지 않고 시작과 끝만 센다. */
    @Implements(NvConnection.class)
    public static class FakeConnection {
        static int starts;
        static int running;
        private boolean started;

        @Implementation
        protected void start(AudioRenderer audio, VideoDecoderRenderer video, NvConnectionListener listener) {
            starts++;
            running++;
            started = true;
        }

        @Implementation
        protected void stop() {
            if (started) {
                started = false;
                running--;
            }
        }
    }

    @Before
    public void launch() {
        FakeConnection.starts = FakeConnection.running = 0;
        PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication()).edit()
                .putBoolean("checkbox_usb_driver", false).commit();
        MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1920, 1080);
        MediaCodecInfo.CodecProfileLevel profile = new MediaCodecInfo.CodecProfileLevel();
        profile.profile = MediaCodecInfo.CodecProfileLevel.AVCProfileHigh;
        profile.level = MediaCodecInfo.CodecProfileLevel.AVCLevel52;
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName("test.avc.decoder").setCapabilities(
                MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format)
                        .setProfileLevels(new MediaCodecInfo.CodecProfileLevel[]{profile})
                        .setColorFormats(new int[]{MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible}).build()).build());
        RuntimeEnvironment.setQualifiers("w411dp-h960dp-port-420dpi");
        controller = Robolectric.buildActivity(Game.class, new Intent()
                .putExtra(Game.EXTRA_HOST, "127.0.0.1").putExtra(Game.EXTRA_PORT, 1)
                .putExtra(Game.EXTRA_PC_UUID, "pc").putExtra(Game.EXTRA_APP_ID, 7).putExtra(Game.EXTRA_UNIQUEID, "x"))
                .create().start().resume().visible();
        game = controller.get();
        findViews();
    }

    private void surface(int width, int height) {
        for (SurfaceHolder.Callback callback : new ArrayList<>(FakeSurfaceView.callbacks)) {
            if (callback == game) {
                callback.surfaceCreated(FakeSurfaceView.holder);
                callback.surfaceChanged(FakeSurfaceView.holder, 0, width, height);
            }
        }
    }

    private void resized(int width, int height) {
        ((SurfaceHolder.Callback) game).surfaceChanged(FakeSurfaceView.holder, 0, width, height);
    }

    /** 화면을 껐다 켜거나 다른 앱에 갔다 온다. */
    private void leaveAndReturn() throws Exception {
        Game old = game;
        controller.pause().stop();
        if (this.<Boolean>get("surfaceCreated")) {
            game.surfaceDestroyed(FakeSurfaceView.holder);
        }
        idle(3000);
        controller.restart().start().resume();
        idle(50);
        if (controller.get() == old) {
            controller.recreate();
        }
        game = controller.get();
        findViews();
        waitForStop();
    }

    /** 끊기는 다른 스레드에서 한다. */
    private static void waitForStop() throws InterruptedException {
        for (int i = 0; i < 100 && FakeConnection.running > 0; i++) {
            Thread.sleep(10);
        }
    }

    @Test
    public void leavingWhileConnectingShowsTheConnectingScreenAgain() throws Exception {
        assertNotNull(get("spinner"));
        surface(1080, 2520);
        idle(500);
        assertEquals(0, FakeConnection.starts);
        for (int i = 0; i < 2; i++) {
            leaveAndReturn();
            assertNotNull("나갔다 온 뒤 " + i, get("spinner"));
            assertTrue(ShadowDialog.getLatestDialog().isShowing());
            surface(1080, 2520);
            idle(500);
            assertEquals("1초 유예", 0, FakeConnection.starts);
        }
        idle(600);
        assertEquals(1, FakeConnection.starts);

        // 이미 시작한 뒤에 나갔다 와도 같다.
        leaveAndReturn();
        assertEquals(0, FakeConnection.running);
        assertNotNull(get("spinner"));
        surface(1080, 2520);
        idle(500);
        assertEquals(1, FakeConnection.starts);
        idle(600);
        assertEquals(2, FakeConnection.starts);
        assertEquals(1, FakeConnection.running);
    }

    @Test
    public void updatesAreBlockedUntilTheScreenIsGone() {
        FakeGitHub.reset(RuntimeEnvironment.getApplication());
        ActivityController<Game> second = Robolectric.buildActivity(Game.class).create();
        assertTrue(FakeGitHub.isHeld());
        second.destroy();
        assertFalse(FakeGitHub.isHeld());
    }

    @Test
    public void foldingAgainAndAgainStartsOnce() {
        surface(1080, 2520);
        for (int i = 0; i < 5; i++) {
            idle(150);
            resized(1968, 2184);
            resized(1080, 2520);
        }
        idle(5000);
        resized(1968, 2184);
        idle(5000);
        assertEquals(1, FakeConnection.starts);
    }

    @Test
    public void cancelDuringTheGraceSendsNothing() throws Exception {
        surface(1080, 2520);
        idle(500);
        ShadowDialog.getLatestDialog().cancel();
        idle(50);
        assertTrue(game.isFinishing());
        resized(1968, 2184);
        idle(5000);
        assertEquals(0, FakeConnection.starts);
    }

    @Test
    public void reconnectAfterAFrameKeepsThePictureInstead() throws Exception {
        surface(1080, 2520);
        idle(1500);
        game.connectionStarted();
        frameRendered();
        idle(500);
        assertNull(get("spinner"));
        leaveAndReturn();
        assertNull(get("spinner"));
        surface(1080, 2520);
        assertEquals("유예 없이 바로", 2, FakeConnection.starts);

        // 새 장면을 받기 전에 또 나갔다 와도 재접속이다.
        FakeCopy.result = PixelCopy.ERROR_SOURCE_NO_DATA;
        game.connectionStarted();
        idle(500);
        leaveAndReturn();
        assertNull(get("spinner"));
        surface(1080, 2520);
        assertEquals(3, FakeConnection.starts);
        assertEquals(1, FakeConnection.running);
    }

    /** 끊긴 까닭이 무엇이든 실패 안내가 뜰 때의 판정. */
    private void assertFailsAsFirst(boolean first, boolean whileConnecting) throws Exception {
        if (whileConnecting) {
            game.stageFailed("RTSP handshake", 0, 110);
        } else {
            game.connectionTerminated(110);
        }
        idle(100);
        assertTrue(game.isFinishing());
        assertEquals(first, call("isFirstConnection"));
    }

    @Test
    public void failureWithoutAnyFrameIsAFirstConnection() throws Exception {
        for (int i = 0; i < 2; i++) {
            surface(1080, 2520);
            idle(1500);
            leaveAndReturn();
        }
        surface(1080, 2520);
        idle(1500);
        assertFailsAsFirst(true, true);
    }

    @Test
    public void failureAfterAFrameIsNot() throws Exception {
        surface(1080, 2520);
        idle(1500);
        game.connectionStarted();
        frameRendered();
        idle(500);
        assertEquals(false, call("isFirstConnection"));
        // 두 번 다시 만들어져도 잊지 않는다. 두 번째는 새 장면을 받지 못한 채로다.
        for (int i = 0; i < 2; i++) {
            leaveAndReturn();
            assertEquals(false, call("isFirstConnection"));
        }
        surface(1080, 2520);
        assertFailsAsFirst(false, true);
    }

    @Test
    public void droppedInTheSameActivityAfterAFrameIsNot() throws Exception {
        surface(1080, 2520);
        idle(1500);
        game.connectionStarted();
        frameRendered();
        idle(500);
        assertFailsAsFirst(false, false);
    }

    @Test
    public void connectedButWithoutAFrameIsStillFirst() throws Exception {
        surface(1080, 2520);
        idle(1500);
        game.connectionStarted();
        idle(500);
        leaveAndReturn();
        assertNotNull(get("spinner"));
        surface(1080, 2520);
        idle(1500);
        game.connectionStarted();
        idle(500);
        assertFailsAsFirst(true, false);
    }
}
