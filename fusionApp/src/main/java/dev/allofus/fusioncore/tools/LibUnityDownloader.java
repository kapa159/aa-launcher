package dev.allofus.fusioncore.tools;

import android.content.Context;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

import dev.allofus.fusioncore.FusionSettings;

/**
 * 「未剥离的 libunity」取用器。三条路，按设置里的来源走：
 *   1. 随包内置（assets/libunity/<abi>/，最省事，国内不用等下载）
 *   2. 镜像下载（ghfast / gh-proxy / ghproxy，失败自动换下一个）
 *   3. 官方直连（GitHub 原地址）
 * 下载支持断点续传：失败留下的 .download 文件下次接着下。
 */
public final class LibUnityDownloader {
    private static final String TAG = "FusionCore";

    /** GitHub 原始发布地址（按 Unity 版本打 tag，资产带 ABI 后缀）。 */
    private static final String OFFICIAL_BASE =
            "https://github.com/All-Of-Us-Mods/FusionCore.UnityDependencies/releases/download/";

    /** 国内加速前缀，按顺序试。 */
    private static final String[] MIRROR_PREFIXES = {
            "https://ghfast.top/",
            "https://gh-proxy.com/",
            "https://ghproxy.net/"
    };

    private static final String LIBUNITY_CACHE_META_FILE = "libunity.cache.properties";
    private static final String BUNDLED_VERSION_ASSET = "libunity/version.txt";

    public interface DownloadProgressListener {
        void onDownloadStarted(String url, long totalBytes);
        void onDownloadProgress(long downloadedBytes, long totalBytes);
        void onDownloadFinished(boolean success, boolean usedCache);
    }

    private LibUnityDownloader() {
    }

    public static boolean downloadAndCacheSafely(Context context,
                                                 File outputDir,
                                                 String version,
                                                 String targetGameAbi,
                                                 DownloadProgressListener progressListener) {
        FutureTask<Boolean> task = new FutureTask<>(
                () -> downloadAndCache(context, outputDir, version, targetGameAbi, progressListener));
        Thread worker = new Thread(task, "FusionCore-LibUnityDownload");
        worker.start();

        try {
            return task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            Log.e(TAG, "Libunity download thread was interrupted", e);
            return false;
        } catch (ExecutionException e) {
            Log.e(TAG, "Libunity download failed", e.getCause() != null ? e.getCause() : e);
            return false;
        }
    }

    public static boolean downloadAndCache(Context context,
                                           File outputDir,
                                           String version,
                                           String targetGameAbi,
                                           DownloadProgressListener progressListener) {
        if (outputDir == null || version == null || version.trim().isEmpty()) {
            Log.e(TAG, "downloadAndCache called with invalid arguments");
            notifyDownloadFinished(progressListener, false, false);
            return false;
        }

        if (!outputDir.exists() && !outputDir.mkdirs()) {
            Log.e(TAG, "Failed to create output directory: " + outputDir.getAbsolutePath());
            notifyDownloadFinished(progressListener, false, false);
            return false;
        }

        String abi = normalizeAbiForDownload(targetGameAbi);
        if (abi == null) {
            Log.e(TAG, "Target game ABI is missing or unsupported: " + targetGameAbi);
            notifyDownloadFinished(progressListener, false, false);
            return false;
        }

        File lib = new File(outputDir, "libunity.so");
        File sym = new File(outputDir, "libunity.sym.so");
        File meta = new File(outputDir, LIBUNITY_CACHE_META_FILE);
        String cacheKey = version.trim() + "|" + abi;

        if (isCachedLibUnityValid(lib, sym, meta, cacheKey)) {
            Log.i(TAG, "Using cached libunity for " + cacheKey);
            notifyDownloadFinished(progressListener, true, true);
            return true;
        }

        String source = FusionSettings.getLibUnitySource(context);
        boolean wantBundled = !"online".equals(source) && !"official".equals(source);

        if (wantBundled && copyBundled(context, version.trim(), abi, lib, sym)) {
            writeLibUnityCacheMeta(meta, cacheKey, lib.length(), sym.length());
            Log.i(TAG, "使用随包的 libunity：" + cacheKey);
            notifyDownloadFinished(progressListener, true, false);
            return true;
        }

        List<String> bases = new ArrayList<>();
        if ("official".equals(source)) {
            bases.add(OFFICIAL_BASE);
        } else {
            for (String prefix : MIRROR_PREFIXES) {
                bases.add(prefix + OFFICIAL_BASE);
            }
            bases.add(OFFICIAL_BASE);
        }

        for (String base : bases) {
            String libUrl = base + version.trim() + "/libunity.so." + abi;
            String symUrl = base + version.trim() + "/libunity.sym.so." + abi;
            Log.i(TAG, "Trying libunity source: " + base);
            if (fetchToFile(libUrl, lib, progressListener) && fetchToFile(symUrl, sym, progressListener)) {
                writeLibUnityCacheMeta(meta, cacheKey, lib.length(), sym.length());
                Log.i(TAG, "Successfully fetched libunity from " + base);
                notifyDownloadFinished(progressListener, true, false);
                return true;
            }
        }

        Log.e(TAG, "All libunity sources failed for " + cacheKey);
        notifyDownloadFinished(progressListener, false, false);
        return false;
    }

    /** 把随包的 .so 拷出来；版本对不上就不算命中（避免游戏更新后喂旧库）。 */
    private static boolean copyBundled(Context context, String version, String abi, File lib, File sym) {
        if (context == null) {
            return false;
        }
        String bundledVersion = readAssetText(context, BUNDLED_VERSION_ASSET);
        if (bundledVersion == null) {
            return false;
        }
        if (!bundledVersion.trim().equals(version)) {
            Log.i(TAG, "Bundled libunity is " + bundledVersion.trim() + ", game wants " + version + " -> 改走下载");
            return false;
        }
        String dir = "libunity/" + abi;
        if (!copyAsset(context, dir + "/libunity.so", lib)) {
            return false;
        }
        if (!copyAsset(context, dir + "/libunity.sym.so", sym)) {
            return false;
        }
        return lib.length() > 0 && sym.length() > 0;
    }

    private static String readAssetText(Context context, String asset) {
        try (InputStream in = context.getAssets().open(asset)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean copyAsset(Context context, String asset, File target) {
        File temp = new File(target.getParentFile(), target.getName() + ".bundled");
        try (InputStream in = context.getAssets().open(asset);
             FileOutputStream out = new FileOutputStream(temp, false)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        } catch (Throwable t) {
            Log.w(TAG, "内置文件读取失败: " + asset, t);
            temp.delete();
            return false;
        }
        if (target.exists() && !target.delete()) {
            temp.delete();
            return false;
        }
        if (!temp.renameTo(target)) {
            temp.delete();
            return false;
        }
        return true;
    }

    /** 下载一个文件到目标路径：支持断点续传，失败保留 .download 供下次接着下。 */
    private static boolean fetchToFile(String urlString, File outputFile, DownloadProgressListener listener) {
        long remoteSize = probeSize(urlString);
        if (remoteSize > 0 && outputFile.isFile() && outputFile.length() == remoteSize) {
            Log.i(TAG, "Already have " + outputFile.getName() + " (" + remoteSize + " bytes), skip");
            return true;
        }

        File tempFile = new File(outputFile.getParentFile(), outputFile.getName() + ".download");
        long existing = tempFile.isFile() ? tempFile.length() : 0L;
        if (remoteSize > 0 && existing > remoteSize) {
            tempFile.delete();
            existing = 0L;
        }

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(urlString).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setInstanceFollowRedirects(true);
            if (existing > 0) {
                connection.setRequestProperty("Range", "bytes=" + existing + "-");
            }

            int statusCode = connection.getResponseCode();
            boolean append = false;
            long totalBytes;
            if (statusCode == 206 && existing > 0) {
                append = true;
                totalBytes = parseTotal(connection.getHeaderField("Content-Range"), remoteSize);
            } else if (statusCode == 200) {
                append = false;
                existing = 0L;
                totalBytes = connection.getContentLengthLong();
            } else {
                Log.e(TAG, "HTTP " + statusCode + " from " + urlString);
                return false;
            }

            notifyDownloadStarted(listener, urlString, totalBytes);

            long downloaded = existing;
            long lastDispatch = 0L;
            byte[] buffer = new byte[32768];
            try (InputStream is = new BufferedInputStream(connection.getInputStream());
                 FileOutputStream fos = new FileOutputStream(tempFile, append)) {
                int count;
                while ((count = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, count);
                    downloaded += count;
                    long now = System.currentTimeMillis();
                    if (now - lastDispatch >= 120L) {
                        notifyDownloadProgress(listener, downloaded, totalBytes);
                        lastDispatch = now;
                    }
                }
            }

            notifyDownloadProgress(listener, downloaded, totalBytes);

            if (totalBytes > 0 && downloaded != totalBytes) {
                Log.w(TAG, "Incomplete download kept for resume: " + downloaded + "/" + totalBytes);
                return false;
            }

            if (outputFile.exists() && !outputFile.delete()) {
                Log.e(TAG, "Failed to replace existing file: " + outputFile.getAbsolutePath());
                return false;
            }
            if (!tempFile.renameTo(outputFile)) {
                Log.e(TAG, "Failed to move downloaded file into place: " + outputFile.getAbsolutePath());
                return false;
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to download " + urlString + " (kept for resume)", e);
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** HEAD 一下拿总大小；拿不到就返回 -1（跳过续传优化也行）。 */
    private static long probeSize(String urlString) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(urlString).openConnection();
            connection.setRequestMethod("HEAD");
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);
            connection.setInstanceFollowRedirects(true);
            int code = connection.getResponseCode();
            if (code >= 200 && code < 400) {
                long len = connection.getContentLengthLong();
                return len > 0 ? len : -1L;
            }
        } catch (Throwable ignored) {
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
        return -1L;
    }

    /** 解析 "bytes 100-999/1000" 里的 1000。 */
    private static long parseTotal(String contentRange, long fallback) {
        if (contentRange != null) {
            try {
                int slash = contentRange.lastIndexOf('/');
                if (slash > 0) {
                    return Long.parseLong(contentRange.substring(slash + 1).trim());
                }
            } catch (Throwable ignored) {
            }
        }
        return fallback;
    }

    private static void notifyDownloadStarted(DownloadProgressListener listener, String url, long totalBytes) {
        if (listener != null) {
            listener.onDownloadStarted(url, totalBytes);
        }
    }

    private static void notifyDownloadProgress(DownloadProgressListener listener, long downloadedBytes, long totalBytes) {
        if (listener != null) {
            listener.onDownloadProgress(downloadedBytes, totalBytes);
        }
    }

    private static void notifyDownloadFinished(DownloadProgressListener listener, boolean success, boolean usedCache) {
        if (listener != null) {
            listener.onDownloadFinished(success, usedCache);
        }
    }

    private static boolean isCachedLibUnityValid(File outputLibUnity, File outputLibUnitySym, File cacheMetaFile, String expectedCacheKey) {
        if (!outputLibUnity.isFile() || outputLibUnity.length() <= 0) {
            return false;
        }
        if (!outputLibUnitySym.isFile() || outputLibUnitySym.length() <= 0) {
            return false;
        }
        if (!cacheMetaFile.isFile()) {
            return false;
        }

        Properties meta = new Properties();
        try (FileInputStream fis = new FileInputStream(cacheMetaFile)) {
            meta.load(fis);
        } catch (IOException e) {
            Log.w(TAG, "Failed reading libunity cache metadata", e);
            return false;
        }

        if (!expectedCacheKey.equals(meta.getProperty("cacheKey", ""))) {
            return false;
        }

        try {
            long expectedSize = Long.parseLong(meta.getProperty("libunitySize", "0"));
            long expectedSymSize = Long.parseLong(meta.getProperty("libunitySymSize", "0"));
            return expectedSize > 0 && expectedSize == outputLibUnity.length()
                    && expectedSymSize > 0 && expectedSymSize == outputLibUnitySym.length();
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean writeLibUnityCacheMeta(File cacheMetaFile, String cacheKey, long libunitySize, long libunitySymSize) {
        Properties meta = new Properties();
        meta.setProperty("cacheKey", cacheKey);
        meta.setProperty("libunitySize", Long.toString(libunitySize));
        meta.setProperty("libunitySymSize", Long.toString(libunitySymSize));

        try (FileOutputStream fos = new FileOutputStream(cacheMetaFile, false)) {
            meta.store(fos, "libunity cache metadata");
            return true;
        } catch (IOException e) {
            Log.w(TAG, "Failed writing libunity cache metadata", e);
            return false;
        }
    }

    private static String normalizeAbiForDownload(String abiValue) {
        if (abiValue == null) {
            return null;
        }

        String normalized = abiValue.trim().toLowerCase();
        if (normalized.isEmpty()) {
            return null;
        }

        int slash = normalized.lastIndexOf('/');
        if (slash >= 0 && slash < normalized.length() - 1) {
            normalized = normalized.substring(slash + 1);
        }

        int backslash = normalized.lastIndexOf('\\');
        if (backslash >= 0 && backslash < normalized.length() - 1) {
            normalized = normalized.substring(backslash + 1);
        }

        return switch (normalized) {
            case "arm64", "aarch64", "arm64-v8a" -> "arm64-v8a";
            case "armeabi-v7a", "armeabi", "armv7" -> "armeabi-v7a";
            case "x86" -> "x86";
            case "x86_64", "x64" -> "x86_64";
            default -> null;
        };
    }
}
