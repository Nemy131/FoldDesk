package com.limelight.folddesk;

import static org.junit.Assert.assertFalse;

import com.limelight.BuildConfig;

import org.junit.Test;

public class SmokeTest {
    @Test
    public void nonRootBuild() {
        assertFalse(BuildConfig.ROOT_BUILD);
    }
}
