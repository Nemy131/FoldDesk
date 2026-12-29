package com.limelight.folddesk;

import android.graphics.Bitmap;

import java.util.EnumSet;

/** 화면 크기가 바뀌어 다시 접속할 때 새 액티비티에 넘기는 것. 메모리에만 두고 저장하지 않는다. */
public final class StreamState {
    /** 이전 화면 전체. 잡지 못했으면 null. */
    public Bitmap picture;
    /** 잡았을 때 화면에서 그림 1px이 차지하던 크기(px). */
    public float pictureScale = 1f;
    /** 잡았을 때 영상 틀 안에서 그림의 왼쪽 위 자리와 틀의 크기(px). */
    public float pictureLeft, pictureTop;
    public int frameWidth, frameHeight;

    public ToolLayout.Shape shape;
    /** 마지막으로 누른 곳(영상에서의 비율). */
    public float focusX = 0.5f, focusY = 0.5f;
    public float zoom = 1f;
    /** 확대했을 때 가운데에 보이던 곳(영상에서의 비율). */
    public float centerX = 0.5f, centerY = 0.5f;
    public boolean keyboard;
    public EnumSet<StreamToolbar.Modifier> modifiers = EnumSet.noneOf(StreamToolbar.Modifier.class);
    /** 보내지 못하고 붙잡아 둔 글. */
    public HeldInput held = new HeldInput();
}
