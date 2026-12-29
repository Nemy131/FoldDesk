package com.limelight.folddesk.update;

import android.content.pm.PackageInstaller;

import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPackageInstaller;

import java.util.ArrayList;
import java.util.List;

/** 맡긴 설치를 바로 끝내지 않는 가짜 시스템. 진짜처럼 결과가 나오거나 버릴 때까지 세션이 남는다. */
@Implements(PackageInstaller.class)
public class LiveInstaller extends ShadowPackageInstaller {
    static final List<Integer> committed = new ArrayList<>(), abandoned = new ArrayList<>();

    /** 원래 것은 맡기자마자 이것을 불러 세션을 없앤다. */
    @Override
    public void setSessionSucceeds(int id) {
        committed.add(id);
    }

    @Implementation
    @Override
    protected void abandonSession(int id) {
        abandoned.add(id);
        super.abandonSession(id);
    }
}
