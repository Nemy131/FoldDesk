package com.limelight.folddesk.front;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;

import com.limelight.LimeLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * 첫 화면에 보여 줄 마지막 PC 화면 한 장. 설정을 켰을 때만 PC마다 하나씩 앱 전용 저장소에 둔다.
 * 백업에서는 res/xml/backup_rules*.xml이 뺀다.
 */
public final class LastScreen {
    static final String DIR = "last_screen";
    private static final int MAX_WIDTH = 1280;

    private LastScreen() { }

    static File dir(Context context) {
        return new File(context.getFilesDir(), DIR);
    }

    static File file(Context context, String uuid) {
        return new File(dir(context), uuid.replaceAll("[^A-Za-z0-9-]", "_") + ".jpg");
    }

    public static boolean isEnabled(Context context) {
        return FrontPrefs.main(context).getBoolean(FrontPrefs.LAST_SCREEN, false);
    }

    /** 연결을 끊기 직전에 부른다. 보호된 화면처럼 읽을 수 없으면 조용히 넘어간다. */
    public static void capture(SurfaceView view, String uuid) {
        if (view == null || uuid == null || !isEnabled(view.getContext())
                || !view.getHolder().getSurface().isValid() || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return;
        }
        Context context = view.getContext().getApplicationContext();
        float scale = Math.min(1f, MAX_WIDTH / (float) Math.max(view.getWidth(), view.getHeight()));
        try {
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(view.getWidth() * scale)),
                    Math.max(1, Math.round(view.getHeight() * scale)), Bitmap.Config.ARGB_8888);
            PixelCopy.request(view, bitmap, result -> {
                if (result == PixelCopy.SUCCESS) {
                    new Thread(() -> save(context, uuid, bitmap), "Last screen").start();
                }
            }, new Handler(Looper.getMainLooper()));
        } catch (IllegalArgumentException | OutOfMemoryError e) {
            LimeLog.info("Last screen was not saved: " + e);
        }
    }

    static synchronized void save(Context context, String uuid, Bitmap bitmap) {
        // 그림을 만드는 사이에 설정을 껐을 수 있다
        if (!isEnabled(context)) {
            return;
        }
        File target = file(context, uuid);
        File partial = new File(target.getPath() + ".part");
        dir(context).mkdirs();
        try (FileOutputStream out = new FileOutputStream(partial)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)) {
                throw new IOException("compress failed");
            }
        } catch (IOException e) {
            LimeLog.info("Last screen was not saved: " + e);
            partial.delete();
            return;
        }
        if (!partial.renameTo(target)) {
            partial.delete();
        }
    }

    /** 저장된 시각. 꺼져 있거나 그림이 없으면 0. */
    public static long time(Context context, String uuid) {
        return isEnabled(context) ? file(context, uuid).lastModified() : 0;
    }

    public static Bitmap load(Context context, String uuid) {
        return isEnabled(context) ? BitmapFactory.decodeFile(file(context, uuid).getPath()) : null;
    }

    public static synchronized void delete(Context context, String uuid) {
        file(context, uuid).delete();
    }

    /** 설정을 껐을 때 모두 지운다. */
    public static synchronized void deleteAll(Context context) {
        File[] files = dir(context).listFiles();
        if (files != null) {
            for (File file : files) {
                file.delete();
            }
        }
        dir(context).delete();
    }
}
