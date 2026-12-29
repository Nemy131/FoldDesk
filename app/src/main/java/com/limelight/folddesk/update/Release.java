package com.limelight.folddesk.update;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 배포 저장소에 올라온 새 버전 하나. 받을 파일의 크기와 SHA-256은 GitHub가 알려 준 값이다. */
final class Release {
    static final long MAX_SIZE = 200L << 20;

    private static final Pattern VERSION = Pattern.compile("v(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})");
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-f]{64}");

    final String version, url, sha;
    final long size;

    Release(String version, String url, String sha, long size) {
        this.version = version;
        this.url = url;
        this.sha = sha;
        this.size = size;
    }

    /** 이 배포가 설치된 버전보다 새것인지. 초안과 시험판은 새것으로 보지 않는다. */
    static boolean isNew(JSONObject json, String installed) throws JSONException {
        return !json.optBoolean("draft") && !json.optBoolean("prerelease")
                && newer(json.getString("tag_name"), "v" + installed);
    }

    /** 믿고 받을 수 있는 파일. 없으면 null. */
    static Release pick(JSONObject json, String files) throws JSONException {
        JSONArray assets = json.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String url = asset.optString("browser_download_url"), digest = asset.optString("digest");
            long size = asset.optLong("size");
            if (asset.optString("name").endsWith(".apk") && url.startsWith(files) && !url.contains("..")
                    && DIGEST.matcher(digest).matches() && size > 0 && size <= MAX_SIZE) {
                return new Release(json.getString("tag_name").substring(1), url, digest.substring(7), size);
            }
        }
        return null;
    }

    /** 둘 다 vX.Y.Z 꼴이고 앞의 것이 더 높은지 */
    static boolean newer(String tag, String than) {
        Matcher a = VERSION.matcher(tag), b = VERSION.matcher(than);
        if (!a.matches() || !b.matches()) {
            return false;
        }
        for (int i = 1; i <= 3; i++) {
            int difference = Integer.parseInt(a.group(i)) - Integer.parseInt(b.group(i));
            if (difference != 0) {
                return difference > 0;
            }
        }
        return false;
    }
}
