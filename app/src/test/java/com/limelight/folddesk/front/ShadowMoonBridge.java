package com.limelight.folddesk.front;

import com.limelight.nvstream.jni.MoonBridge;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;

/** PC에는 안드로이드용 네이티브 라이브러리가 없다. 상수만 채우고 라이브러리는 없는 채로 둔다. */
@Implements(MoonBridge.class)
public class ShadowMoonBridge {
    @Implementation
    protected static void __staticInitializer__() {
        try {
            Shadow.directInitialize(MoonBridge.class);
        } catch (UnsatisfiedLinkError expected) {
            // 상수는 라이브러리를 부르기 전에 이미 채워졌다
        }
    }

    @Implementation
    protected static String stringifyPortFlags(int portFlags, String separator) {
        return "0x" + Integer.toHexString(portFlags);
    }
}
