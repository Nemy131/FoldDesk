package com.limelight.folddesk;

import android.graphics.Bitmap;

import java.util.EnumSet;

/** 화면 크기가 바뀌어 다시 접속할 때 새 액티비티에 넘기는 것. 메모리에만 두고 저장하지 않는다. */
public final class StreamState {
    /** 어느 PC의 어느 앱인가. 다른 곳으로 가는 접속에는 아무것도 넘기지 않는다. */
    public String pcUuid;
    public int appId;
    /** 원격 화면을 한 번이라도 보여 주었는가. 아니면 다음 접속도 첫 접속이다. */
    public boolean shown;
    /** 재접속을 시작한 때(elapsedRealtime). */
    public long startedAt;

    /** 이전 화면 전체. 잡지 못했으면 null. */
    public Bitmap picture;
    /** 잡았을 때 화면에서 그림 1px이 차지하던 크기(px). */
    public float pictureScale = 1f;
    /** 잡았을 때 영상 틀 안에서 그림의 왼쪽 위 자리와 틀의 크기(px). */
    public float pictureLeft, pictureTop;
    public int frameWidth, frameHeight;

    public ToolLayout.Shape shape;
    /** 마지막으로 누른 곳(영상에서의 비율). 누른 적이 없으면 hasFocus가 false다. */
    public boolean hasFocus;
    public float focusX = 0.5f, focusY = 0.5f;
    public float zoom = 1f;
    /** 확대했을 때 가운데에 보이던 곳(영상에서의 비율). */
    public float centerX = 0.5f, centerY = 0.5f;
    public boolean keyboard;
    public EnumSet<StreamToolbar.Modifier> modifiers = EnumSet.noneOf(StreamToolbar.Modifier.class);
    /** 보내지 못하고 붙잡아 둔 글. */
    public HeldInput held = new HeldInput();
    /** 오래 자리를 비워 저절로 보내지 않는 글. 사용자에게 보여 주고 묻는다. 없으면 null. */
    public String unsent;
}
