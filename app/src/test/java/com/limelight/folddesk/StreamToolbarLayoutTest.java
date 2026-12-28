package com.limelight.folddesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.ParameterizedRobolectricTestRunner;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** 대상 기기의 화면 크기마다 도구 막대를 실제로 그려, 잘리는 버튼이 없는지 본다. 그림은 build/toolbar-shots에 남는다. */
@RunWith(ParameterizedRobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StreamToolbarLayoutTest {
    @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
    public static Collection<Object[]> screens() {
        List<Object[]> out = new ArrayList<>();
        Object[][] sizes = {
                {"fold7-cover-port", 1080, 2520, 420}, {"fold7-cover-land", 2520, 1080, 420},
                {"fold7-main-port", 1968, 2184, 420}, {"fold7-main-land", 2184, 1968, 420},
                {"tab-land", 2960, 1848, 280}, {"tab-port", 1848, 2960, 280},
        };
        for (Object[] s : sizes) {
            for (float font : new float[]{1f, 1.5f}) {
                for (int keyboardPercent : new int[]{0, 45}) {
                    out.add(new Object[]{s[0] + "-font" + font + "-kb" + keyboardPercent,
                            s[1], s[2], s[3], font, keyboardPercent});
                }
            }
        }
        return out;
    }

    private final String name;
    private final int width;
    private final int height;
    private final int dpi;
    private final float font;
    private final int keyboardPercent;

    public StreamToolbarLayoutTest(String name, int width, int height, int dpi, float font, int keyboardPercent) {
        this.name = name;
        this.width = width;
        this.height = height;
        this.dpi = dpi;
        this.font = font;
        this.keyboardPercent = keyboardPercent;
    }

    @Test
    public void everyButtonIsReachableAndReadable() throws Exception {
        RuntimeEnvironment.setQualifiers("ko-w" + width * 160 / dpi + "dp-h" + height * 160 / dpi + "dp-"
                + (width > height ? "land" : "port") + "-" + dpi + "dpi");
        RuntimeEnvironment.setFontScale(font);
        Activity activity = Robolectric.buildActivity(Activity.class).get();

        StreamToolbar toolbar = new StreamToolbar(activity, new StreamToolbar.Listener() {
            @Override public void onAction(StreamToolbar.Action action) { }
            @Override public void onModifierChanged(StreamToolbar.Modifier modifier, boolean active) { }
        });
        toolbar.setQualityLabel("데이터 절약");
        toolbar.setPreview("한");
        int keyboard = height * keyboardPercent / 100;
        toolbar.setBottomInset(keyboard);
        toolbar.setCollapsed(false);
        layout(toolbar);

        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.rgb(90, 110, 140));
        toolbar.draw(new Canvas(bitmap));
        File dir = new File("build/toolbar-shots");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }

        List<TextView> texts = new ArrayList<>();
        collect(toolbar, texts);
        assertTrue(texts.size() >= 18);
        for (TextView text : texts) {
            String label = name + " " + text.getText();
            assertTrue(label, text.getWidth() > 0 && text.getHeight() > 0);
            assertEquals(label, 1, text.getLineCount());
            assertEquals(label, 0, text.getLayout().getEllipsisCount(0));
            assertTrue(label, text.getLayout().getHeight() <= text.getHeight());
        }

        View panel = ((ViewGroup) toolbar.getChildAt(0)).getChildAt(1);
        View area = toolbar.getChildAt(0);
        assertTrue(name, area.getTop() + panel.getTop() >= 0);
        assertEquals(name, height - keyboard, area.getTop() + panel.getBottom());
        // 막대가 PC 화면을 절반 넘게 가리지 않는다(키보드로 좁아졌을 때의 두 줄 높이는 예외).
        assertTrue(name, panel.getHeight() <= Math.max((height - keyboard) / 2, 104 * dpi / 160) + 1);

        toolbar.setCollapsed(true);
        layout(toolbar);
        assertFalse(panel.isShown());
        View handle = toolbar.getChildAt(1);
        assertTrue(name, handle.getX() >= 0 && handle.getX() + handle.getWidth() <= width);
        assertTrue(name, handle.getY() >= 0 && handle.getY() + handle.getHeight() <= height - keyboard);
    }

    private void layout(View view) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static void collect(View view, List<TextView> out) {
        if (view instanceof TextView) {
            out.add((TextView) view);
        } else if (view instanceof ViewGroup) {
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
                collect(((ViewGroup) view).getChildAt(i), out);
            }
        }
    }
}
