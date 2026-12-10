package com.xuxiake.goldminer.tv;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * 黄金矿工（4399 中文版 Flash 原版 + swf2js 纯 JS 模拟）Android TV 入口。
 * 一键打开即是游戏，无登录、无额外菜单。
 * 遥控器：方向键移动焦点 / 游戏内操作，OK 确认 / 放钩，返回切回菜单。
 * 按钮坐标见 assets/buttons.json，可单独调，不用改代码。
 *
 * 资源加载：优先用内置的本机 HTTP 服务器（127.0.0.1 固定端口）提供 assets，
 * 页面 origin 是 http://127.0.0.1，swf2js.load() 在任何 WebView 版本下都能
 * 正常工作；如果本机服务器起不来，再回退到 https 虚拟域 +
 * shouldInterceptRequest（等价于 AndroidX WebViewAssetLoader，零依赖）。
 * 不走 file://，因为 Chromium 的 fetch() 不支持 file: scheme。
 *
 * swf2js 替代 Ruffle/WASM 的原因：电视上冷启动 50 秒全是 wasm 编译时间；
 * swf2js 是纯 JS（785KB），桌面 Chrome 实测加载 <1 秒。
 *
 * 关键设定——UA 覆盖（见 onCreate 里的 setUserAgentString）：
 * swf2js 检测到 UA 含 "Android" 时把页面当触屏处理，根本不注册 window
 * keydown 监听，导致遥控器按键进不了游戏（桌面实测：Android UA 下发
 * keydown 无效、点空地不放钩，证据见 test-evidence/swf2js-tv-shell-1/
 * test-a/）。改成桌面 Chrome 70 UA 后 swf2js 走鼠标+键盘分支：
 * JS 发的 KeyboardEvent 能驱动游戏，真实触摸经 Chrome 兼容鼠标事件
 * 也能点中 Flash 按钮（桌面实测 Test B）。代价：swf2js 内部
 * isAndroid 相关的 workaround（alpha 混合检测、canvas 临时画布）
 * 被跳过，电视 Mali/Chrome 70 上的实际渲染效果需电视实测确认。
 */
public class MainActivity extends Activity {
    /** 虚拟资源域名：回退路径下页面 origin 变成 https://appassets.androidplatform.net/ */
    private static final String ASSET_HOST = "appassets.androidplatform.net";
    private static final String ASSET_ORIGIN = "https://" + ASSET_HOST + "/";

    private WebView webView;
    private boolean pageReady = false;
    private AssetServer assetServer;
    private int assetPort = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        // 输入法双保险之一：窗口级声明永不主动弹输入法。
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);

        // 自定义 WebView：onCreateInputConnection 返回 null（输入法修复的核心）。
        // 本游戏没有任何文本输入框；WebView 默认实现会返回一个非空连接，系统据此
        // 弹输入法。OK/开始/商店确定都会经 AndroidBridge.tap 向 WebView 注入一次
        // 真实触摸，WebView 一拿焦点输入法就出来。返回 null 从源头上杜绝。
        // swf2js 的键盘走 window keydown 监听，不走 InputConnection，不受影响。
        // onCheckIsTextEditor 也要返回 false：框架靠它判断当前 View 是不是文本
        // 编辑器，WebView 默认返回 true，光靠 onCreateInputConnection 不够。
        webView = new WebView(this) {
            @Override
            public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
                return null;
            }
            @Override
            public boolean onCheckIsTextEditor() {
                return false;
            }
        };
        // 输入法双保险之二：焦点变化时万一输入法还是被唤起，立刻藏起来。
        // 注意：Chromium 的 show 请求是异步的（渲染进程 IPC 回到浏览器进程
        // 才调 showSoftInput），同步的 hide 跑在它前面，等于白藏。游戏内
        // 实测：开始画面按 OK 后输入法照样弹出来（mInputShown=true），就是
        // 这个竞态。所以焦点变化时也要补一次延时藏。
        webView.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) { hideIme(); hideImeDelayed(500); }
            }
        });
        webView.setFocusable(true);
        // WebView 在触摸模式下不要抢焦点：焦点是输入法弹出的框架层触发条件
        // 之一。游戏的操作不靠 Android 焦点——方向键走 Activity.onKeyDown
        // → js()，点按走 dispatchTouchEvent 直接发给 WebView，都不依赖
        // WebView 自己拿到焦点。关掉触摸聚焦后，点按不再让 WebView 拿焦点。
        webView.setFocusableInTouchMode(false);
        // 硬件层：WebGL 必须走硬件加速路径。LAYER_TYPE_HARDWARE 确保 WebView
        // 走 GPU 合成；LAYER_TYPE_SOFTWARE 会直接杀掉 WebGL，绝不能用
        // （Chromium 已废弃软件绘制，<video> / <webgl> 在软件层下是已知
        // 缺失功能；见 2026-12-06 调研报告 §4）。
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            WebView.setWebContentsDebuggingEnabled(false);
        }
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage cm) {
                Log.d("GMWeb", cm.message() + " @" + cm.sourceId() + ":" + cm.lineNumber());
                return true;
            }
        });
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        // UA 覆盖（强制，见类注释）：swf2js 只在 UA 不含 "Android" 时注册
        // window keydown 监听。电视默认 UA 含 Android，swf2js 会走触屏分支，
        // 遥控器按键全部失效。改成桌面 Chrome 70 UA（与电视 WebView 同代
        // 内核，避免 swf2js 走现代 Chrome 专属分支）后，JS 发键和真实触摸
        // 都能驱动游戏。桌面实测：Android UA 下按键全死（test-a），桌面 UA
        // 下按键+点按全通（test-b / risk）。注意：这会跳过 swf2js 内部的
        // isAndroid workaround（alpha 检测等），电视渲染效果待实测确认。
        s.setUserAgentString("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/70.0.3538.67 Safari/537.36");
        // swf2js 版没有 IndexedDB wasm 缓存。DOM 存储保持开启（无害，页面其它逻辑可能依赖）。
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri == null || !ASSET_HOST.equals(uri.getHost())) {
                    return null;
                }
                String path = uri.getPath();
                if (path == null || path.isEmpty() || "/".equals(path)) {
                    path = "index.html";
                } else if (path.startsWith("/")) {
                    path = path.substring(1);
                }
                try {
                    InputStream is = getAssets().open(path);
                    Map<String, String> headers = new HashMap<>();
                    headers.put("Access-Control-Allow-Origin", "*");
                    // 与 AssetServer 一致：swf2js 版没有 wasm，全部 no-store。
                    headers.put("Cache-Control", "no-store");
                    return new WebResourceResponse(guessMime(path), null, 200, "OK", headers, is);
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                            new HashMap<String, String>(), null);
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                Log.i("GMWeb", "page finished, isHardwareAccelerated=" + view.isHardwareAccelerated());
            }
        });
        setContentView(webView);
        webView.addJavascriptInterface(new Bridge(this), "AndroidBridge");

        // 版本查询串：WebView 的 HTTP 缓存存在应用数据目录里，覆盖安装 APK 也不会清。
        // 如果启动 URL 不变，装上新版本后可能仍跑缓存里的旧 index.html / game.swf。
        // 用 versionName 当查询串，每次升级 URL 都变，必定重新取；所有资源同时
        // 走 no-store，双保险。
        String vn = "0";
        try {
            vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        final String versionQuery = "?v=" + vn;

        // 优先走本机 HTTP 服务器；起不来或自检不通时回退到虚拟域拦截。
        // 自检是网络 I/O，必须放后台线程做——放主线程会被系统抛
        // NetworkOnMainThreadException，直接回退到虚拟域。
        new Thread(new Runnable() {
            @Override public void run() {
                String startUrl = ASSET_ORIGIN + "index.html" + versionQuery;
                try {
                    assetServer = new AssetServer();
                    assetPort = assetServer.start();
                    if (assetPort > 0 && assetServer.selfCheck(assetPort)) {
                        startUrl = "http://127.0.0.1:" + assetPort + "/index.html" + versionQuery;
                        Log.i("GMServer", "asset server on 127.0.0.1:" + assetPort);
                    } else {
                        Log.w("GMServer", "asset server self-check failed, fallback to virtual host");
                        stopAssetServer();
                    }
                } catch (Exception e) {
                    Log.w("GMServer", "asset server failed to start, fallback to virtual host: " + e);
                    stopAssetServer();
                }
                final String url = startUrl;
                runOnUiThread(new Runnable() {
                    @Override public void run() { webView.loadUrl(url); }
                });
            }
        }).start();
    }

    /** 输入法双保险之三：万一输入法还是被唤起，立刻藏起来。 */
    private void hideIme() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && webView != null) imm.hideSoftInputFromWindow(webView.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }

    /** 延时藏输入法：Chromium 的 show 是异步 IPC，同步 hide 跑在它前面会落空，
     *  必须在 show 到达之后再藏一次。500ms 覆盖真机上的 IPC 往返，2000ms 再
     *  兜一次慢设备（模拟器 TCG 上渲染进程很慢，show 可能 1 秒多才到）。 */
    private void hideImeDelayed(final long delayMs) {
        try {
            if (webView == null) return;
            webView.postDelayed(new Runnable() {
                @Override public void run() { hideIme(); }
            }, delayMs);
        } catch (Exception ignored) {
        }
    }

    // ---- 输入法看门狗：Chromium 的 ImeAdapter 在画布拿到 DOM 焦点被点按时，
    // 可能直接调 showSoftInput 弹输入法，绕过 onCreateInputConnection /
    // onCheckIsTextEditor，也跑赢同步和延时 hide。游戏里没有任何文本输入，所以
    // 最稳的兜底是每秒检查一次、弹出来就藏掉；JS 侧同时禁了画布的焦点
    // （见 index.html），两者配合。onResume 启动，onPause 停止。
    private android.os.Handler imeWatchdog;
    private final Runnable imeWatchdogTask = new Runnable() {
        @Override public void run() {
            hideIme();
            if (imeWatchdog != null) imeWatchdog.postDelayed(this, 1000);
        }
    };

    private void startImeWatchdog() {
        if (imeWatchdog == null) imeWatchdog = new android.os.Handler();
        imeWatchdog.removeCallbacks(imeWatchdogTask);
        imeWatchdog.post(imeWatchdogTask);
    }

    private void stopImeWatchdog() {
        if (imeWatchdog != null) imeWatchdog.removeCallbacks(imeWatchdogTask);
    }

    @Override
    protected void onResume() {
        super.onResume();
        startImeWatchdog();
    }

    @Override
    protected void onPause() {
        stopImeWatchdog();
        super.onPause();
    }

    private void stopAssetServer() {
        if (assetServer != null) {
            assetServer.stop();
            assetServer = null;
        }
        assetPort = -1;
    }

    /**
     * 极简本机 HTTP 服务器：只服务 APK assets 里的文件，零依赖。
     * 每个连接一个线程；只处理 GET；Content-Length 齐全。
     * 只绑 127.0.0.1，不对外暴露。
     */
    private class AssetServer {
        private ServerSocket serverSocket;
        private Thread acceptThread;

        /** 绑定 127.0.0.1 并启动，返回端口号。
         *  固定端口 8931（被占时才回退随机端口）：origin 每次启动都一样，
         *  URL 稳定，页面缓存行为可预期。 */
        int start() throws IOException {
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            try {
                serverSocket.bind(new InetSocketAddress("127.0.0.1", 8931));
            } catch (IOException e) {
                serverSocket.bind(new InetSocketAddress("127.0.0.1", 0));
            }
            final int port = serverSocket.getLocalPort();
            acceptThread = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (!serverSocket.isClosed()) {
                        try {
                            final Socket sock = serverSocket.accept();
                            Thread t = new Thread(new Runnable() {
                                @Override
                                public void run() {
                                    handle(sock);
                                }
                            });
                            t.setDaemon(true);
                            t.start();
                        } catch (IOException e) {
                            break; // server socket closed
                        }
                    }
                }
            });
            acceptThread.setDaemon(true);
            acceptThread.start();
            return port;
        }

        /** 向本机发一次真实请求确认服务器能用（直连，不走代理）。 */
        boolean selfCheck(int port) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL("http://127.0.0.1:" + port + "/index.html");
                conn = (HttpURLConnection) url.openConnection(Proxy.NO_PROXY);
                conn.setConnectTimeout(1000);
                conn.setReadTimeout(1000);
                conn.setRequestMethod("GET");
                int code = conn.getResponseCode();
                if (code != 200) return false;
                InputStream in = conn.getInputStream();
                byte[] buf = new byte[512];
                int n = in.read(buf);
                in.close();
                return n > 0;
            } catch (Exception e) {
                Log.w("GMServer", "self-check failed: " + e);
                return false;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }

        void stop() {
            try {
                if (serverSocket != null) serverSocket.close();
            } catch (IOException ignored) {
            }
        }

        private void handle(Socket sock) {
            try {
                InputStream in = sock.getInputStream();
                OutputStream out = sock.getOutputStream();
                byte[] reqBuf = new byte[8192];
                int read = in.read(reqBuf);
                if (read <= 0) return;
                String reqLine = new String(reqBuf, 0, read, "UTF-8").split("\r\n")[0];
                String[] parts = reqLine.split(" ");
                if (parts.length < 2 || !"GET".equals(parts[0])) {
                    writeStatus(out, 405, "Method Not Allowed", "text/plain", "only GET".getBytes("UTF-8"), null);
                    return;
                }
                String rawPath = parts[1].split("\\?")[0];
                String path = URLDecoder.decode(rawPath, "UTF-8");
                if (path.isEmpty() || "/".equals(path)) path = "index.html";
                else if (path.startsWith("/")) path = path.substring(1);
                if (path.contains("..")) {
                    writeStatus(out, 403, "Forbidden", "text/plain", "no ..".getBytes("UTF-8"), null);
                    return;
                }
                byte[] body;
                try {
                    body = readAsset(path);
                } catch (IOException e) {
                    writeStatus(out, 404, "Not Found", "text/plain",
                            ("not found: " + path).getBytes("UTF-8"), null);
                    return;
                }
                writeStatus(out, 200, "OK", guessMime(path), body,
                        "\"" + path + "-" + body.length + "\"");
            } catch (Exception ignored) {
            } finally {
                try {
                    sock.close();
                } catch (IOException ignored) {
                }
            }
        }

        private byte[] readAsset(String path) throws IOException {
            InputStream is = getAssets().open(path);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            is.close();
            return bos.toByteArray();
        }

        private String httpDate(long millis) {
            SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("GMT"));
            return f.format(new Date(millis));
        }

        private void writeStatus(OutputStream out, int code, String reason,
                                 String mime, byte[] body, String etag) throws IOException {
            String head = "HTTP/1.1 " + code + " " + reason + "\r\n"
                    + "Content-Type: " + mime + "\r\n"
                    + "Content-Length: " + body.length + "\r\n"
                    + "Access-Control-Allow-Origin: *\r\n"
                    /* Date / ETag 让响应头完整；swf2js 版没有 wasm 文件，所有资
                       源都走 no-store（版本查询串 ?v= 保证升级后必取新文件）。 */
                    + "Date: " + httpDate(System.currentTimeMillis()) + "\r\n"
                    + (etag != null ? "ETag: " + etag + "\r\n" : "")
                    + "Cache-Control: no-store\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(head.getBytes("UTF-8"));
            out.write(body);
            out.flush();
        }
    }

    /** JS 回调桥：页面算出舞台坐标对应的屏幕像素后，让原生层注入真实触摸事件。 */
    private static class Bridge {
        private final MainActivity activity;

        Bridge(MainActivity activity) {
            this.activity = activity;
        }

        @JavascriptInterface
        public void tap(final float x, final float y) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    activity.syntheticTap(x, y);
                }
            });
        }

        // 2026-12-10 去掉假退出保活（E）：电视只有 2GB 内存，后台常驻约 300MB
        // 会被系统频繁杀掉，保活基本无效，还多一套长按/双击返回交互。
        // 恢复 1.6 的行为：退出即 finish()。swf2js 版没有 wasm，启动本来就快，
        // 更不需要保活。
        @JavascriptInterface
        public void exit() {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    activity.finish();
                }
            });
        }
    }

    /** 在 WebView 上注入一次真实的按下/抬起：swf2js 在桌面 UA 下认鼠标事件；
     *  真实 MotionEvent 经 Chrome 转成兼容鼠标事件后能点中 Flash 按钮（桌面实测）。 */
    private void syntheticTap(float x, float y) {
        if (webView == null) return;
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_UP, x, y, 0);
        webView.dispatchTouchEvent(down);
        webView.dispatchTouchEvent(up);
        down.recycle();
        up.recycle();
        // 触摸是输入法弹出的直接诱因：点完立刻再藏一次输入法。
        // 同步藏不够（Chromium 的 show 是异步 IPC，会后到），再补两次延时藏。
        hideIme();
        hideImeDelayed(500);
        hideImeDelayed(2000);
    }

    /** 按扩展名给 MIME。swf2js 版没有 wasm 文件，保留 .wasm 分支以防万一。 */
    private static String guessMime(String path) {
        String lower = path.toLowerCase();
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html";
        if (lower.endsWith(".js")) return "application/javascript";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".wasm")) return "application/wasm";
        if (lower.endsWith(".swf")) return "application/x-shockwave-flash";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".css")) return "text/css";
        return "application/octet-stream";
    }

    private void js(String action) {
        if (!pageReady) return;
        webView.evaluateJavascript("window.tvKey && window.tvKey('" + action + "')", null);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:  js("left");  return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: js("right"); return true;
            case KeyEvent.KEYCODE_DPAD_UP:    js("up");    return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:  js("down");  return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                js("ok"); return true;
            case KeyEvent.KEYCODE_MENU:
                js("cycle_screen"); return true;
            case KeyEvent.KEYCODE_BACK:
                js("back"); return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    @Override
    public void onBackPressed() {
        // 返回键已在 onKeyDown 里交给页面处理；只有焦点模式且已在开始画面时才退出。
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        stopAssetServer();
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
