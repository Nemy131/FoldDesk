package com.limelight;

import com.limelight.folddesk.front.HomeActivity;
import com.limelight.nvstream.http.ComputerDetails;

/** 런처와 바로가기가 여는 첫 화면. 이름은 전부터 쓰던 것이라 그대로 두고, 내용은 HomeActivity에 있다. */
public class PcView extends HomeActivity {
    public static class ComputerObject {
        public ComputerDetails details;

        public ComputerObject(ComputerDetails details) {
            if (details == null) {
                throw new IllegalArgumentException("details must not be null");
            }
            this.details = details;
        }

        @Override
        public String toString() {
            return details.name;
        }
    }
}
