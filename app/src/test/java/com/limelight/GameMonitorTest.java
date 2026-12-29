package com.limelight;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.preference.PreferenceManager;
import android.view.MotionEvent;

import com.limelight.folddesk.StreamToolbar;
import com.limelight.folddesk.ToolLayout;
import com.limelight.folddesk.ViewportTransform;
import com.limelight.preferences.PreferenceConfiguration;

import org.junit.After;
import org.junit.Test;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.MediaCodecInfoBuilder;
import org.robolectric.shadows.ShadowMediaCodecList;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;

/** PC의 실제 모니터(16:9)를 그대로 받는다. 접고, 돌리고, 나눠도 연결은 그대로이고 놓는 자리만 바뀐다. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GameMonitorTest extends GameTestBase {
    private static final String COVER = "w411dp-h960dp-port-420dpi", COVER_LAND = "w960dp-h411dp-land-420dpi",
            FOLD = "w750dp-h832dp-port-420dpi", FOLD_LAND = "w832dp-h750dp-land-420dpi",
            SPLIT = "w372dp-h832dp-port-420dpi", SPLIT_TOP = "w411dp-h470dp-port-420dpi",
            TAB = "w1480dp-h924dp-land-320dpi", TAB_PORT = "w924dp-h1480dp-port-320dpi";
    private static final String[] WINDOWS = {COVER, FOLD, COVER_LAND, SPLIT, FOLD_LAND, SPLIT_TOP, COVER};

    @After
    public void forgetDecoders() {
        ShadowMediaCodecList.reset();
    }

    private void assertSize(int width, int height) throws Exception {
        PreferenceConfiguration config = get("prefConfig");
        assertEquals(width + "x" + height, config.width + "x" + config.height);
    }

    private void tap(float x, float y) {
        FakeBridge.log.clear();
        touch(MotionEvent.ACTION_DOWN, x, y);
        touch(MotionEvent.ACTION_UP, x, y);
        settle();
    }

    private void assertTap(String name, float x, float y, float fx, float fy) {
        tap(x, y);
        assertEquals(name, "[move, down1, up1]", log());
        assertEquals(name, fx, FakeBridge.x, 0.004f);
        assertEquals(name, fy, FakeBridge.y, 0.004f);
    }

    /** 영상이 찌그러지지 않고 창 안에 다 보이며, 모서리와 안쪽 한 점이 PC의 같은 곳을 누른다. */
    private void assertWholeVideo(String name) {
        float left = frame.getLeft() + video.getLeft(), top = frame.getTop() + video.getTop();
        float w = video.getWidth(), h = video.getHeight();
        assertEquals(name, 16f / 9f, w / h, 0.01f);
        assertEquals(name, 1f, video.getScaleX(), 0f);
        assertTrue(name, left >= 0 && top >= 0 && left + w <= toolbar.getWidth() && top + h <= toolbar.getHeight());
        assertTrue(name + " 한 변은 꽉 찬다", w >= frame.getWidth() - 2 || h >= frame.getHeight() - 2);
        assertTap(name, left + w * 0.3f, top + h * 0.6f, 0.3f, 0.6f);
        assertTap(name, left + 1, top + 1, 0f, 0f);
        assertTap(name, left + 1, top + h - 2, 0f, 1f);
        assertTap(name, left + w * 0.7f, top + h - 2, 0.7f, 1f);
    }

    // ---- 크기 ----

    @Test
    public void everyWindowAsksForTheMonitor() throws Exception {
        for (String window : new String[]{COVER, COVER_LAND, FOLD, TAB, SPLIT}) {
            open(window);
            assertSize(3840, 2160);
        }
        // 실제 모니터의 해상도를 바꾸게 하지 않는다.
        assertFalse(this.<PreferenceConfiguration>get("prefConfig").enableSops);
    }

    @Test
    public void largerTextFromAnOldVersionIsIgnored() throws Exception {
        PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication()).edit()
                .putString("folddesk_fold_size", "large").commit();
        open(FOLD);
        assertSize(3840, 2160);
    }

    @Test
    public void aFixedSizeStaysAsChosen() throws Exception {
        PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication()).edit()
                .putString("list_resolution", "1280x720").commit();
        open(COVER);
        assertSize(1280, 720);
        assertTrue(this.<PreferenceConfiguration>get("prefConfig").enableSops);
    }

    private static void decoder(int width, int height) {
        decoder("avc", MediaCodecInfo.CodecProfileLevel.AVCProfileHigh, width, height);
    }

    private static void decoder(String type, int profile, int width, int height) {
        MediaFormat format = MediaFormat.createVideoFormat("video/" + type, width, height);
        format.setString("size-range", "64x64-" + width + "x" + height);
        MediaCodecInfo.CodecProfileLevel level = new MediaCodecInfo.CodecProfileLevel();
        level.profile = profile;
        level.level = MediaCodecInfo.CodecProfileLevel.AVCLevel52;
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName("test." + type + ".decoder").setCapabilities(
                MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format)
                        .setProfileLevels(new MediaCodecInfo.CodecProfileLevel[]{level})
                        .setColorFormats(new int[]{MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible})
                        .build()).build());
    }

    @Test
    public void aSmallDecoderGetsFullHd() throws Exception {
        decoder(1920, 1088);
        open(COVER);
        assertSize(1920, 1080);
        assertFalse(this.<PreferenceConfiguration>get("prefConfig").enableSops);
    }

    @Test
    public void aLargeDecoderGetsTheMonitor() throws Exception {
        decoder(4096, 2304);
        open(COVER);
        assertSize(3840, 2160);
    }

    @Test
    public void onlyTheH264DecoderCountsIfTheSettingAllowsNothingElse() throws Exception {
        decoder(1920, 1088);
        decoder("hevc", MediaCodecInfo.CodecProfileLevel.HEVCProfileMain, 4096, 2304);
        open(COVER);
        assertSize(3840, 2160);
        PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication()).edit()
                .putString("video_format", "neverh265").commit();
        open(COVER);
        assertSize(1920, 1080);
    }

    // ---- 접고, 돌리고, 나누기 ----

    @Test
    public void foldingRotatingAndSplittingKeepTheConnection() throws Exception {
        changeWindows(3840, 2160);
    }

    @Test
    public void aChosenSizeKeepsTheConnectionToo() throws Exception {
        PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication()).edit()
                .putString("list_resolution", "1920x1080").commit();
        changeWindows(1920, 1080);
    }

    private void changeWindows(int width, int height) throws Exception {
        open(COVER);
        connect();
        assertWholeVideo("처음");
        Game first = game;
        Object connection = get("conn");
        for (String window : WINDOWS) {
            resize(window);
            settle();
            idle(3000);
            assertFalse(window, this.<Boolean>get("restarting"));
            assertTrue(window, this.<Boolean>get("connected"));
            assertSame(window, first, controller.get());
            assertSame(window, connection, get("conn"));
            assertSize(width, height);
            assertWholeVideo(window);
        }
        assertEquals(null, get("beforeResize"));
    }

    @Test
    public void zoomAndModifiersSurviveTheNewWindow() throws Exception {
        open(COVER);
        connect();
        toolbar.restoreModifiers(Arrays.asList(StreamToolbar.Modifier.CTRL));
        ViewportTransform viewport = get("viewport");
        viewport.restore(5f, 0.3f, 0.55f);
        call("applyViewportTransform");
        for (String window : new String[]{FOLD, COVER_LAND, COVER, SPLIT}) {
            resize(window);
            settle();
            assertEquals(window, 5f, video.getScaleX(), 0.001f);
            assertTrue(window, toolbar.isActive(StreamToolbar.Modifier.CTRL));
            // 가운데 보이던 곳이 새 창에서도 가운데다.
            assertEquals(window, 0.3f, viewport.toContentX(frame.getWidth() / 2f) / viewport.getContentWidth(), 0.01f);
            assertEquals(window, 0.55f, viewport.toContentY(frame.getHeight() / 2f) / viewport.getContentHeight(), 0.01f);
        }
        toolbar.clearModifiers();
        settle();
        float x = frame.getWidth() * 0.8f, y = frame.getHeight() / 2f;
        assertTap("확대한 채", frame.getLeft() + x, frame.getTop() + y,
                viewport.toContentX(x) / viewport.getContentWidth(), viewport.toContentY(y) / viewport.getContentHeight());
    }

    @Test
    public void typingLineStaysAboveTheKeyboardInTheNewWindow() throws Exception {
        open(COVER);
        connect();
        tap(200, video.getTop() + video.getHeight() * 0.9f);
        insets(0, 0, Math.round(300 * density()));
        for (String window : new String[]{COVER_LAND, FOLD, COVER}) {
            int dp = window.equals(COVER_LAND) ? 200 : 316;
            resize(window);
            insets(0, 0, Math.round(dp * density()));
            float line = frame.getTop() + video.getTop() + video.getTranslationY() + video.getHeight() * 0.9f;
            assertTrue(window + " " + line, line > 0 && line < toolbar.getHeight() - dp * density());
        }
    }

    @Test
    public void openToolsCloseWhenTheShapeChangesButTheConnectionStays() throws Exception {
        open(COVER);
        connect();
        toolbar.setOpen(true);
        settle();
        assertWholeVideo("도구를 연 접은 화면");
        resize(COVER_LAND);
        settle();
        assertFalse(toolbar.isOpen());
        assertWholeVideo("돌린 뒤");
        toolbar.setOpen(true);
        settle();
        assertWholeVideo("도구를 연 가로 화면");
        // 낮은 창에서도 영상이 창 폭의 2/3 이상을 쓴다.
        assertTrue(video.getWidth() + " / " + toolbar.getWidth(), video.getWidth() * 3 >= toolbar.getWidth() * 2);
        assertFalse(this.<Boolean>get("restarting"));
    }

    // ---- 도구에 가리지 않는 자리 ----

    private boolean hidden() {
        ToolLayout layout = toolbar.getToolLayout();
        float d = density(), top = (frame.getTop() + video.getTop()) / d, bottom = top + video.getHeight() / d;
        float end = layout.view.bottom() - layout.bottomInset;
        return bottom > end + 1 || layout.strip != null && layout.strip.y < bottom - 1 && layout.strip.bottom() > top + 1;
    }

    @Test
    public void uprightVideoIsNotBehindTheToolsOrTheKeyboard() throws Exception {
        for (String window : new String[]{COVER, SPLIT, TAB_PORT}) {
            open(window);
            connect();
            assertFalse(window, hidden());
            toolbar.setOpen(true);
            settle();
            assertFalse(window + " 열림", hidden());
            toolbar.setOpen(false);
            insets(0, 100, Math.round(300 * density()));
            assertFalse(window + " 키보드", hidden());
            assertTrue(window, frame.getTop() + video.getTop() >= 100);
            assertWholeVideo(window + " 키보드");
        }
    }

    @Test
    public void blackAroundTheVideoClicksNothing() throws Exception {
        open(COVER);
        connect();
        float below = video.getBottom() + 60 * density();
        tap(500, below);
        assertEquals("[]", log());
        touch(MotionEvent.ACTION_DOWN, 500, below);
        settle();
        touch(MotionEvent.ACTION_MOVE, 500, video.getTop() + 50);
        touch(MotionEvent.ACTION_UP, 500, video.getTop() + 50);
        settle();
        assertEquals("길게 누르기와 끌기도 하지 않는다", "[]", log());
        // 가장자리를 조금 벗어난 손가락은 가장자리를 누른다.
        assertTap("아래 끝", 500, video.getBottom() + 10 * density(), 500f / video.getWidth(), 1f);
    }

    // ---- 확대 ----

    private void pinch(float x, float y, float times) {
        float from = 60, to = from * times;
        int[] ids = {0, 1};
        fingers(MotionEvent.ACTION_DOWN, 0, new int[]{0}, x - from, y);
        fingers(MotionEvent.ACTION_POINTER_DOWN, 1, ids, x - from, y, x + from, y);
        for (int i = 1; i <= 20; i++) {
            float at = from + (to - from) * i / 20;
            fingers(MotionEvent.ACTION_MOVE, 0, ids, x - at, y, x + at, y);
        }
        fingers(MotionEvent.ACTION_POINTER_UP, 1, ids, x - to, y, x + to, y);
        fingers(MotionEvent.ACTION_UP, 0, new int[]{0}, x - to, y);
        settle();
    }

    @Test
    public void pinchReachesTheWholeHeightAndReadableText() throws Exception {
        open(COVER);
        connect();
        float w = video.getWidth();
        // 검은 자리에서 벌려도 확대된다.
        for (int i = 0; i < 3; i++) {
            pinch(540, frame.getHeight() * 0.8f, 5f);
        }
        ViewportTransform viewport = get("viewport");
        assertEquals("PC 1픽셀이 1dp", 3840 * density(), w * video.getScaleX(), 5f);
        assertTrue(video.getScaleX() > 9f);
        assertTrue(video.getHeight() * video.getScaleY() >= frame.getHeight());
        assertEquals("[]", log());
        // 위아래로 빈 자리가 없다.
        assertTrue(viewport.toScreenY(0) <= 0 && viewport.toScreenY(viewport.getContentHeight()) >= frame.getHeight());

        // 펼치면 전과 같은 최대 배율로 돌아온다.
        resize(FOLD);
        settle();
        assertEquals(6f, video.getScaleX(), 0.001f);
        assertEquals(6f, viewport.getMaxScale(), 0f);
        resize(COVER_LAND);
        settle();
        assertEquals(6f, viewport.getMaxScale(), 0f);
    }

    // ---- 그림 ----

    /** 영상 자리에 가짜 바탕화면을 실제 배치와 배율로 그리고 그 위에 도구를 그린다. */
    private void shoot(String name) throws Exception {
        settle();
        int w = toolbar.getWidth(), h = toolbar.getHeight();
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.BLACK);
        canvas.save();
        canvas.clipRect(frame.getLeft(), frame.getTop(), frame.getRight(), frame.getBottom());
        canvas.translate(frame.getLeft() + video.getLeft() + video.getTranslationX(),
                frame.getTop() + video.getTop() + video.getTranslationY());
        canvas.scale(video.getScaleX() * video.getWidth() / 3840f, video.getScaleY() * video.getHeight() / 2160f);
        desktop(canvas);
        canvas.restore();
        toolbar.draw(canvas);
        File dir = new File("build/ui-shots");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, "remote-" + name + ".png"))) {
            Bitmap.createScaledBitmap(bitmap, Math.round(w / density()), Math.round(h / density()), true)
                    .compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    /** 3840×2160, 배율 150%쯤의 바탕화면. */
    private static void desktop(Canvas canvas) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.rgb(46, 92, 138));
        canvas.drawRect(0, 0, 3840, 2160, paint);
        paint.setColor(Color.WHITE);
        canvas.drawRect(500, 200, 2900, 1700, paint);
        paint.setColor(Color.rgb(214, 224, 236));
        canvas.drawRect(500, 200, 2900, 270, paint);
        paint.setColor(Color.rgb(20, 24, 32));
        paint.setTextSize(26);
        canvas.drawText("보고서.txt - 메모장", 530, 246, paint);
        for (int i = 0; i < 30; i++) {
            canvas.drawText((i + 1) + ". 내일 회의 자료는 오전 10시까지 보내 드리겠습니다. The quick brown fox 0123456789",
                    530, 330 + i * 45, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(12);
        canvas.drawCircle(3400, 700, 240, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.rgb(28, 32, 42));
        canvas.drawRect(0, 2088, 3840, 2160, paint);
        paint.setColor(Color.rgb(120, 180, 250));
        for (int i = 0; i < 9; i++) {
            canvas.drawRect(1600 + i * 72, 2100, 1648 + i * 72, 2148, paint);
        }
        paint.setColor(Color.WHITE);
        canvas.drawText("오후 3:20", 3690, 2134, paint);
    }

    @Test
    public void drawsEveryWindow() throws Exception {
        String[][] windows = {{"cover", COVER, "300"}, {"cover-land", COVER_LAND, "200"}, {"fold", FOLD, "316"},
                {"tab", TAB, "372"}, {"tab-port", TAB_PORT, "372"}, {"split", SPLIT, "316"}, {"split-top", SPLIT_TOP, "0"}};
        for (String[] window : windows) {
            open(window[1]);
            connect();
            shoot(window[0] + "-closed");
            if (toolbar.getShape() != ToolLayout.Shape.FOLD) {
                toolbar.setOpen(true);
                shoot(window[0] + "-open");
                toolbar.setOpen(false);
            }
            if (!window[2].equals("0")) {
                insets(0, 0, Math.round(Integer.parseInt(window[2]) * density()));
                shoot(window[0] + "-keyboard");
                insets(0, 0, 0);
            }
            ViewportTransform viewport = get("viewport");
            viewport.restore(100f, 0.28f, 0.25f);
            call("applyViewportTransform");
            shoot(window[0] + "-zoom");
        }
    }
}
