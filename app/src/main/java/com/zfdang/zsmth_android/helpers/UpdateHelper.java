package com.zfdang.zsmth_android.helpers;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import com.zfdang.zsmth_android.BuildConfig;
import com.zfdang.zsmth_android.R;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.reactivex.Observable;
import io.reactivex.ObservableOnSubscribe;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.schedulers.Schedulers;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * 自动更新: 查 Gitee 最新 release, 版本比当前新则下载 APK 并提示安装。
 * Gitee 最新 release API 公开可用(无需 token):
 *   https://gitee.com/api/v5/repos/kasimir821115/Remastered-zSMTH-Android/releases/latest
 */
public final class UpdateHelper {
    private static final String TAG = "UpdateHelper";
    private static final String LATEST_URL =
        "https://gitee.com/api/v5/repos/kasimir821115/Remastered-zSMTH-Android/releases/latest";
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder().build();
    private static final Gson GSON = new Gson();
    /** Gitee releases/download 走 CDN，模拟 Chrome UA 更保险（实测 okhttp UA 也能下，但 CDN 策略可能变） */
    private static final String CHROME_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
        + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private UpdateHelper() {}

    private static class Release {
        @SerializedName("tag_name") String tagName;
        @SerializedName("name") String name;
        @SerializedName("body") String body;
        List<Asset> assets;
    }
    private static class Asset {
        @SerializedName("name") String name;
        @SerializedName("browser_download_url") String downloadUrl;
    }

    /** 解析 v26.14.43 → [26,14,43]; 解析失败返回 null */
    public static int[] parseVersion(String tag) {
        if (tag == null) return null;
        Matcher m = Pattern.compile("v?(\\d+)\\.(\\d+)\\.(\\d+)").matcher(tag);
        if (!m.find()) return null;
        try {
            return new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 比较版本: a>b 返回正数, a<b 返回负数, 相等返回0; 解析失败按不可比较(返回0) */
    public static int compare(String a, String b) {
        int[] va = parseVersion(a), vb = parseVersion(b);
        if (va == null || vb == null) return 0;
        for (int i = 0; i < 3; i++) {
            if (va[i] != vb[i]) return va[i] - vb[i];
        }
        return 0;
    }

    /** 当前版本 tag(从 BuildConfig.VERSION_NAME) */
    public static String currentVersion() {
        return "v" + BuildConfig.VERSION_NAME;
    }

    /** 供 UI 调用: 检查更新并弹窗 */
    public static void checkAndPrompt(Activity activity) {
        ProgressDialog progress = new ProgressDialog(activity);
        progress.setMessage("正在检查更新…");
        progress.setCancelable(false);
        progress.show();

        Observable.create((ObservableOnSubscribe<Release>) emitter -> {
            try {
                Request req = new Request.Builder().url(LATEST_URL)
                    .header("User-Agent", CHROME_UA)
                    .header("Accept", "application/json").build();
                try (Response resp = CLIENT.newCall(req).execute()) {
                    if (!resp.isSuccessful() || resp.body() == null) {
                        throw new IllegalStateException("HTTP " + resp.code());
                    }
                    Release rel = GSON.fromJson(resp.body().string(), Release.class);
                    if (rel == null || rel.tagName == null) throw new IllegalStateException("空响应");
                    emitter.onNext(rel);
                    emitter.onComplete();
                }
            } catch (Exception e) {
                emitter.onError(e);
            }
        }).subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread()).subscribe(
            rel -> {
                progress.dismiss();
                String remote = rel.tagName;
                String local = currentVersion();
                int cmp = compare(remote, local);
                if (cmp <= 0) {
                    Toast.makeText(activity, "已是最新版本 " + local + "（最新 " + remote + "）", Toast.LENGTH_SHORT).show();
                    return;
                }
                String apkUrl = findApkUrl(rel);
                if (apkUrl == null) {
                    Toast.makeText(activity, "新版 " + remote + " 未找到 APK 附件", Toast.LENGTH_SHORT).show();
                    return;
                }
                new AlertDialog.Builder(activity)
                    .setTitle("发现新版本 " + remote)
                    .setMessage("当前版本 " + local + "\n\n" + (rel.body == null ? "" : rel.body))
                    .setPositiveButton("下载安装", (d, w) -> downloadAndInstall(activity, apkUrl, remote))
                    .setNegativeButton("取消", null)
                    .show();
            },
            e -> {
                progress.dismiss();
                DiagLogger.log("Update", "CHECK_FAIL", DiagLogger.FAIL, String.valueOf(e));
                Toast.makeText(activity, "检查更新失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        );
    }

    private static String findApkUrl(Release rel) {
        if (rel.assets == null) return null;
        for (Asset a : rel.assets) {
            if (a.name != null && a.name.toLowerCase(Locale.ROOT).endsWith(".apk") && a.downloadUrl != null) {
                return a.downloadUrl;
            }
        }
        return null;
    }

    private static void downloadAndInstall(Activity activity, String url, String version) {
        // 安装未知来源权限检查
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity)
                .setTitle("需要安装权限")
                .setMessage("请允许本应用安装未知来源应用，然后返回重试。")
                .setPositiveButton("去设置", (d, w) -> {
                    try {
                        Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + activity.getPackageName()));
                        activity.startActivity(intent);
                    } catch (Exception e) {
                        activity.startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
            return;
        }

        ProgressDialog progress = new ProgressDialog(activity);
        progress.setTitle("下载更新 " + version);
        progress.setMessage("正在下载 APK…");
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(100);
        progress.setProgress(0);
        progress.setCancelable(false);
        progress.show();

        // 下载结果：progress 为 -1 表示失败，0~100 为进度，100 且 apk != null 表示完成
        class DownloadResult {
            int progress;
            File apk;
            DownloadResult(int p, File f) { progress = p; apk = f; }
        }

        Observable.create((ObservableOnSubscribe<DownloadResult>) emitter -> {
            File dir = new File(activity.getCacheDir(), "attachments");
            if (!dir.exists()) dir.mkdirs();
            File apk = new File(dir, "update-" + version + ".apk");
            try {
                Request req = new Request.Builder().url(url)
                    .header("User-Agent", CHROME_UA).build();
                try (Response resp = CLIENT.newCall(req).execute()) {
                    if (!resp.isSuccessful()) throw new IllegalStateException("HTTP " + resp.code());
                    ResponseBody body = resp.body();
                    if (body == null) throw new IllegalStateException("空响应体");
                    long total = body.contentLength(); // CDN 通常带 Content-Length；-1 表示未知
                    long downloaded = 0;
                    int lastPercent = -1;
                    try (InputStream is = body.byteStream(); FileOutputStream fos = new FileOutputStream(apk)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = is.read(buf)) != -1) {
                            fos.write(buf, 0, n);
                            downloaded += n;
                            if (total > 0) {
                                int percent = (int) (downloaded * 100 / total);
                                if (percent != lastPercent) {
                                    lastPercent = percent;
                                    emitter.onNext(new DownloadResult(percent, null));
                                }
                            }
                        }
                        fos.flush();
                    }
                }
                emitter.onNext(new DownloadResult(100, apk));
                emitter.onComplete();
            } catch (Exception e) {
                emitter.onError(e);
            }
        }).subscribeOn(Schedulers.io()).observeOn(AndroidSchedulers.mainThread()).subscribe(
            r -> {
                if (r.apk != null) {
                    progress.dismiss();
                    install(activity, r.apk);
                } else {
                    progress.setProgress(r.progress);
                    progress.setMessage("正在下载 " + r.progress + "%");
                }
            },
            e -> {
                progress.dismiss();
                DiagLogger.log("Update", "DOWNLOAD_FAIL", DiagLogger.FAIL, String.valueOf(e));
                Toast.makeText(activity, "下载失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        );
    }

    private static void install(Activity activity, File apk) {
        try {
            Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".attachments", apk);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Throwable t) {
            DiagLogger.log("Update", "INSTALL_FAIL", DiagLogger.FAIL, String.valueOf(t));
            Toast.makeText(activity, "安装失败：" + t.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
