package com.limelight.folddesk;

import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import com.limelight.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** 모든 fdi_ 그림이 비어 있지 않은지 보고, 한 장에 모아 build/icon-sheet.png로 남긴다. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IconSheetTest {
    @Test
    public void everyIconDraws() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).get();
        List<Field> icons = new ArrayList<>();
        for (Field f : R.drawable.class.getFields()) {
            if (f.getName().startsWith("fdi_")) {
                icons.add(f);
            }
        }
        assertTrue("icons: " + icons.size(), icons.size() >= 50);
        int cell = 96, columns = 11;
        Bitmap sheet = Bitmap.createBitmap(cell * columns, cell * ((icons.size() + columns - 1) / columns),
                Bitmap.Config.ARGB_8888);
        sheet.eraseColor(0xFF161922);
        for (int i = 0; i < icons.size(); i++) {
            Bitmap one = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888);
            Drawable d = activity.getDrawable(icons.get(i).getInt(null));
            d.setBounds(0, 0, 72, 72);
            d.draw(new Canvas(one));
            int filled = 0;
            for (int p = 0; p < 72 * 72; p++) {
                if (one.getPixel(p % 72, p / 72) != 0) {
                    filled++;
                }
            }
            assertTrue(icons.get(i).getName() + " is empty", filled > 60);
            new Canvas(sheet).drawBitmap(one, i % columns * cell + 12, i / columns * cell + 12, null);
        }
        try (FileOutputStream out = new FileOutputStream(new File("build/icon-sheet.png"))) {
            sheet.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
}
