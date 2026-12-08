package dev.allofus.fusioncore;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 启动器自更新：从 GitHub 读 update.json → 比版本号 → 下载 APK → 交给系统安装器。
 *
 * 加速：GitHub 直连在国内经常不通，raw 文件和 release 下载都走镜像前缀。
 * 检查更新时几个镜像**并发抢**，谁先答应用谁；下载时按顺序试（带 Range 续传）。
 */
public final class Updater {

    // ==================== 发版时只改这一段 ====================
    /** GitHub 用户名/组织（发版前必须填）。 */
    static final String REPO_OWNER = "kapa159";
    /** 仓库名（发版前必须填）。 */
    static final String REPO_NAME = "aa-launcher";
    /** update.json 所在分支。 */
    static final String BRANCH = "main";
    // =========================================================

    private static final String UPDATE_FILE = "update.json";

    private static final String[] MIRRORS = {
            "",                                 // 直连
            "https://ghfast.top/",
            "https://gh-proxy.com/",
            "https://ghproxy.net/",
    };

    private Updater() {
    }

    // ------------------------------------------------------------------ 版本

    static String quoted(String s) {
        return JSONObject.quote(s == null ? "" : s);
    }

    public static String currentName(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    public static int currentCode(Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ 检查

    /** 检查更新：返回给界面的 JSON。 */
    static String check(Context ctx) {
        String cur = currentName(ctx);
        int curCode = currentCode(ctx);
        if (REPO_OWNER.isEmpty() || REPO_NAME.isEmpty()) {
            return "{\"ok\":false,\"message\":\"还没配置发布仓库（REPO_OWNER / REPO_NAME）\",\"current\":"
                    + JSONObject.quote(cur) + "}";
        }
        String raw = "https://raw.githubusercontent.com/" + REPO_OWNER + "/" + REPO_NAME
                + "/" + BRANCH + "/" + UPDATE_FILE;
        List<String> urls = new ArrayList<>();
        for (String m : MIRRORS) urls.add(m + raw);

        String body = raceFetch(urls, 6000);
        if (body == null) {
            return "{\"ok\":false,\"message\":\"连不上更新服务器（镜像都试过了）\",\"current\":"
                    + JSONObject.quote(cur) + "}";
        }
        try {
            JSONObject o = new JSONObject(body.replace("\uFEFF", "").trim());
            String latest = o.optString("version", cur);
            int latestCode = o.optInt("versionCode", 0);
            boolean newer = latestCode > curCode;
            StringBuilder sb = new StringBuilder(512);
            sb.append("{\"ok\":true");
            sb.append(",\"hasUpdate\":").append(newer);
            sb.append(",\"current\":").append(JSONObject.quote(cur));
            sb.append(",\"currentCode\":").append(curCode);
            sb.append(",\"latest\":").append(JSONObject.quote(latest));
            sb.append(",\"latestCode\":").append(latestCode);
            sb.append(",\"notes\":").append(JSONObject.quote(o.optString("notes", "")));
            sb.append(",\"size\":").append(o.optLong("size", 0));
            sb.append(",\"apk\":").append(JSONObject.quote(o.optString("apk", "")));
            sb.append(",\"sha256\":").append(JSONObject.quote(o.optString("sha256", "")));
            sb.append(",\"message\":").append(JSONObject.quote(
                    newer ? ("发现新版 " + latest) : ("已是最新（" + cur + "）")));
            sb.append("}");
            return sb.toString();
        } catch (Throwable t) {
            return "{\"ok\":false,\"message\":\"更新文件读不懂：" + esc(t.getMessage()) + "\",\"current\":"
                    + JSONObject.quote(cur) + "}";
        }
    }

    /** 几个 URL 并发抢，谁先返回可用文本用谁。 */
    private static String raceFetch(List<String> urls, int timeoutMs) {
        if (urls.isEmpty()) return null;
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(urls.size(), 4));
        try {
            List<Future<String>> fs = new ArrayList<>();
            for (final String u : urls) {
                fs.add(pool.submit(new Callable<String>() {
                    @Override
                    public String call() {
                        return httpGet(u, timeoutMs);
                    }
                }));
            }
            long deadline = System.currentTimeMillis() + timeoutMs + 1500L;
            while (System.currentTimeMillis() < deadline) {
                boolean allDone = true;
                for (Future<String> f : fs) {
                    if (f.isDone()) {
                        try {
                            String s = f.get();
                            if (s != null && s.contains("versionCode")) return s;
                        } catch (Throwable ignored) {
                        }
                    } else {
                        allDone = false;
                    }
                }
                if (allDone) break;
                try {
                    Thread.sleep(80);
                } catch (InterruptedException ignored) {
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return null;
    }

    private static String httpGet(String url, int timeoutMs) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "AA-Launcher");
            int code = c.getResponseCode();
            if (code != 200) return null;
            InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(4096);
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 256 * 1024) break;
            }
            in.close();
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------------ 下载

    static volatile boolean running = false;
    static volatile boolean cancelled = false;
    static volatile boolean done = false;
    static volatile boolean success = false;
    static volatile long got = 0;
    static volatile long total = 0;
    static volatile String phase = "";
    static volatile String message = "";

    static File apkFile(Context ctx) {
        File dir = new File(ctx.getCacheDir(), "update");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return new File(dir, "update.apk");
    }

    static String progressJson() {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"running\":").append(running);
        sb.append(",\"done\":").append(done);
        sb.append(",\"success\":").append(success);
        sb.append(",\"got\":").append(got);
        sb.append(",\"total\":").append(total);
        sb.append(",\"phase\":").append(JSONObject.quote(phase == null ? "" : phase));
        sb.append(",\"message\":").append(JSONObject.quote(message == null ? "" : message));
        sb.append("}");
        return sb.toString();
    }

    static void cancel() {
        cancelled = true;
    }

    static synchronized void startDownload(final Context ctx, final String url, final String sha256) {
        if (running) return;
        running = true;
        cancelled = false;
        done = false;
        success = false;
        got = 0;
        total = 0;
        phase = "连接中";
        message = "";
        final File out = apkFile(ctx);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    boolean ok = downloadWithMirrors(url, out, sha256);
                    success = ok;
                    if (ok) phase = "下载完成";
                    else if (cancelled) { phase = "已取消"; message = "已取消"; }
                    else phase = "失败";
                } catch (Throwable t) {
                    success = false;
                    phase = "失败";
                    message = "下载失败：" + t.getMessage();
                } finally {
                    done = true;
                    running = false;
                }
            }
        }, "aa-updater").start();
    }

    private static boolean downloadWithMirrors(String rawUrl, File out, String sha256) throws Exception {
        // 已经下过一半就续传
        long existing = out.isFile() ? out.length() : 0;
        for (String m : MIRRORS) {
            if (cancelled) return false;
            String url = m + rawUrl;
            try {
                if (downloadOne(url, out, existing, sha256)) return true;
            } catch (Throwable t) {
                message = String.valueOf(t.getMessage());
            }
            existing = out.isFile() ? out.length() : 0;
        }
        // 全都失败：删掉半截文件，别让用户下次续传到一个坏包
        //noinspection ResultOfMethodCallIgnored
        out.delete();
        return false;
    }

    private static boolean downloadOne(String url, File out, long existing, String sha256) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "AA-Launcher");
        if (existing > 0) c.setRequestProperty("Range", "bytes=" + existing + "-");
        int code = c.getResponseCode();
        boolean resume = (code == 206 && existing > 0);
        if (code != 200 && code != 206) {
            c.disconnect();
            return false;
        }
        long len = c.getContentLengthLong();
        total = resume ? existing + len : len;
        if (!resume) {
            existing = 0;
            //noinspection ResultOfMethodCallIgnored
            out.delete();
        }
        got = existing;
        phase = "下载中";
        FileOutputStream fo = new FileOutputStream(out, resume);
        InputStream in = c.getInputStream();
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        if (resume) {
            // 续传：先把已有部分喂给摘要
            FileInputStream fi = new FileInputStream(out);
            byte[] b0 = new byte[8192];
            int r0;
            while ((r0 = fi.read(b0)) > 0) md.update(b0, 0, r0);
            fi.close();
        }
        byte[] buf = new byte[16384];
        int n;
        long lastTick = 0;
        try {
            while ((n = in.read(buf)) > 0) {
                if (cancelled) {
                    message = "已取消";
                    return false;
                }
                fo.write(buf, 0, n);
                md.update(buf, 0, n);
                got += n;
                long now = System.currentTimeMillis();
                if (now - lastTick > 300) {
                    lastTick = now;
                }
            }
        } finally {
            try { fo.flush(); } catch (Throwable ignored) { }
            try { fo.close(); } catch (Throwable ignored) { }
            try { in.close(); } catch (Throwable ignored) { }
            c.disconnect();
        }
        if (total > 0 && got < total) {
            return false;   // 断流，留给下一个镜像续传
        }
        if (sha256 != null && !sha256.isEmpty()) {
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format(Locale.US, "%02x", b));
            if (!hex.toString().equalsIgnoreCase(sha256.trim())) {
                message = "校验失败（文件可能不完整）";
                //noinspection ResultOfMethodCallIgnored
                out.delete();
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ 安装

    /** 把下载好的 APK 交给系统安装器。返回错误说明或空串。 */
    static String install(Context ctx) {
        File apk = apkFile(ctx);
        if (!apk.isFile() || apk.length() == 0) return "还没下载更新包";
        if (Build.VERSION.SDK_INT >= 26 && !ctx.getPackageManager().canRequestPackageInstalls()) {
            // 引导去开「安装未知应用」权限
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + ctx.getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Throwable ignored) {
            }
            return "需要先允许「安装未知应用」，已跳到设置";
        }
        try {
            Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    ctx, ctx.getPackageName() + ".fileprovider", apk);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return "";
        } catch (Throwable t) {
            return "打不开安装器：" + t.getMessage();
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}
