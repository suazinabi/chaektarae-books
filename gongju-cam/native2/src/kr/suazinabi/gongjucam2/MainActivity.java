package kr.suazinabi.gongjucam2;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.view.WindowManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {
    static final int NATIVE_VER = 30;
    static final String REMOTE = "https://raw.githubusercontent.com/suazinabi/chaektarae-books/main/gongju-cam/index.html";
    static final String BASE = "https://gongju-cam.local/";
    static final int REQ_PERMS = 7, REQ_SCREEN = 42;

    static volatile MainActivity inst;
    final Handler h = new Handler(Looper.getMainLooper());
    WebView web;
    SharedPreferences sp;
    Speech speech;
    volatile boolean barge = false;
    Voice voice;
    volatile boolean readyCalled = false, usingAsset = false, quiet = false;
    String source = "내장";
    PermissionRequest pendingCam;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        inst = this;
        sp = getSharedPreferences("gc", MODE_PRIVATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.parseColor("#1d1622"));
        getWindow().setNavigationBarColor(Color.parseColor("#1d1622"));

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#1d1622"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setTextZoom(100);
        web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                if (url.startsWith(BASE)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest r) {
                h.post(() -> {
                    if (has(Manifest.permission.CAMERA)) r.grant(r.getResources());
                    else { pendingCam = r; askPerms(); }
                });
            }
        });
        web.addJavascriptInterface(new Bridge(), "Native");
        // 안드로이드 15+(target 35/36)는 화면이 상태바·내비바 밑까지 깔린다 → 그만큼 안쪽으로 밀어 둔다(키보드도)
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#1d1622"));
        root.addView(web);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, ins) -> {
                android.graphics.Insets i = ins.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime() | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return android.view.WindowInsets.CONSUMED;
            });
        }
        setContentView(root);

        speech = new Speech(this);
        voice = new Voice(this);
        if (!has(Manifest.permission.RECORD_AUDIO) || !has(Manifest.permission.CAMERA)) askPerms();
        loadPage();
    }

    boolean has(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    void askPerms() {
        ArrayList<String> a = new ArrayList<>();
        a.add(Manifest.permission.CAMERA);
        a.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33) a.add(Manifest.permission.POST_NOTIFICATIONS);
        requestPermissions(a.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] g) {
        boolean cam = has(Manifest.permission.CAMERA), mic = has(Manifest.permission.RECORD_AUDIO);
        if (pendingCam != null) {
            if (cam) pendingCam.grant(pendingCam.getResources()); else pendingCam.deny();
            pendingCam = null;
        }
        js("onPerms", cam, mic);
    }

    /* ---------- 화면 불러오기: 깃허브 최신 → 받아 둔 것 → 앱 안에 든 것 ---------- */
    void loadPage() {
        new Thread(() -> {
            String html = null;
            File f = new File(getFilesDir(), "web.html");
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(REMOTE + "?t=" + System.currentTimeMillis()).openConnection();
                c.setConnectTimeout(4000); c.setReadTimeout(6000);
                c.setRequestProperty("Cache-Control", "no-cache");
                if (c.getResponseCode() == 200) {
                    String t = readAll(c.getInputStream());
                    if (okWeb(t)) {
                        html = t;
                        try (FileOutputStream o = new FileOutputStream(f)) { o.write(t.getBytes("UTF-8")); }
                    }
                }
            } catch (Exception e) {}
            if (html == null && f.exists()) {
                try { String t = readAll(new java.io.FileInputStream(f)); if (okWeb(t)) html = t; } catch (Exception e) {}
            }
            final String page = html;
            h.post(() -> {
                if (page != null) { source = "자동 업데이트"; usingAsset = false; show(page); }
                else loadAsset();
            });
        }).start();
    }

    void loadAsset() {
        try {
            usingAsset = true; source = "내장";
            show(readAll(getAssets().open("index.html")));
        } catch (Exception e) {}
    }

    void show(String html) {
        readyCalled = false;
        web.loadDataWithBaseURL(BASE, html, "text/html", "utf-8", null);
        // 받아 온 화면이 고장 나서 10초 안에 안 뜨면 앱 안에 든 걸로
        h.postDelayed(() -> { if (!readyCalled && !usingAsset) loadAsset(); }, 10000);
    }

    static boolean okWeb(String t) {
        if (t == null || !t.contains("<html") || !t.contains("gc-build")) return false;
        Matcher m = Pattern.compile("name=\"gc-native\" content=\"(\\d+)\"").matcher(t);
        return !m.find() || Integer.parseInt(m.group(1)) <= NATIVE_VER;
    }

    static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[16384]; int n;
        while ((n = in.read(b)) > 0) o.write(b, 0, n);
        in.close();
        return o.toString("UTF-8");
    }

    /* ---------- 자바스크립트로 알리기 ---------- */
    void js(String fn, Object... args) {
        StringBuilder sb = new StringBuilder("window.").append(fn).append("&&window.").append(fn).append("(");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) sb.append(',');
            Object a = args[i];
            if (a == null) sb.append("null");
            else if (a instanceof String) sb.append(JSONObject.quote((String) a));
            else sb.append(a.toString());
        }
        sb.append(")");
        final String code = sb.toString();
        h.post(() -> { if (web != null) web.evaluateJavascript(code, null); });
    }

    /* ---------- 폰 화면 보기 ---------- */
    void requestScreen() {
        MediaProjectionManager m = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
        Intent i = Build.VERSION.SDK_INT >= 34
            ? m.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay()) // '앱 하나만' 말고 전체 화면만
            : m.createScreenCaptureIntent();
        try { startActivityForResult(i, REQ_SCREEN); } catch (Exception e) { js("onScreen", false); }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req != REQ_SCREEN) return;
        if (res != RESULT_OK || data == null) { js("onScreen", false); return; }
        Intent s = new Intent(this, ScreenService.class);
        s.putExtra("code", res);
        s.putExtra("data", data);
        try { startForegroundService(s); } catch (Exception e) { js("onNativeError", "화면 보기를 못 켰어: " + e.getMessage()); js("onScreen", false); }
    }

    static void screenReady(boolean ok) { MainActivity a = inst; if (a != null) a.js("onScreen", ok); }
    static void screenEnded() { MainActivity a = inst; if (a != null) a.js("onScreenEnded"); }

    /* ---------- 다른 공주캠에서 옮긴 설정 받기 ---------- */
    @Override
    public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (!f || !readyCalled) return;
        tryImport();
    }

    void tryImport() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            ClipData c = cm.getPrimaryClip();
            if (c == null || c.getItemCount() == 0) return;
            CharSequence t = c.getItemAt(0).getText();
            if (t == null) return;
            String s = t.toString().trim();
            if (!s.startsWith("GCSET:")) return;
            js("onImport", s.substring(6));
            if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip();
            else cm.setPrimaryClip(ClipData.newPlainText("", ""));
        } catch (Exception e) {}
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.onBack?!!window.onBack():false", v -> {
            if (!"true".equals(v)) moveTaskToBack(true); // 끄지 않고 뒤로 숨는다. 공주는 계속 듣는다
        });
    }

    @Override
    protected void onDestroy() {
        if (inst == this) inst = null;
        try { speech.destroy(); } catch (Exception e) {}
        try { voice.destroy(); } catch (Exception e) {}
        try { stopService(new Intent(this, ScreenService.class)); } catch (Exception e) {}
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    /* ---------- window.Native ---------- */
    class Bridge {
        @JavascriptInterface public String loadSettings() { return sp.getString("s", ""); }
        @JavascriptInterface public void saveSettings(String j) { sp.edit().putString("s", j).apply(); }
        @JavascriptInterface public void ready() {
            readyCalled = true;
            h.postDelayed(() -> { if (hasWindowFocus()) tryImport(); }, 300);
        }
        @JavascriptInterface public String webSource() { return source + " · 화면 보기"; }
        @JavascriptInterface public boolean perms() { return has(Manifest.permission.CAMERA) && has(Manifest.permission.RECORD_AUDIO); }
        @JavascriptInterface public void askPerms() { h.post(MainActivity.this::askPerms); }

        @JavascriptInterface public void startListening() { h.post(() -> speech.start()); }
        @JavascriptInterface public void stopListening() { h.post(() -> speech.stop()); }
        @JavascriptInterface public void setQuiet(boolean q) { quiet = q; }

        @JavascriptInterface public boolean ttsReady() { return voice.ttsOk; }
        @JavascriptInterface public void speak(String t) { h.post(() -> voice.speakTts(t)); }
        @JavascriptInterface public void stopSpeaking() { h.post(() -> voice.stop()); }
        @JavascriptInterface public void setVoice(String a, String b) {}
        @JavascriptInterface public void setPitch(double p) { voice.pitch = (float) p; }
        @JavascriptInterface public void setRate(double r) { voice.rate = (float) r; }
        @JavascriptInterface public void tcSpeak2(String key, String voiceId, String model, String chunks, String prev, double semis, double tempo, double pause) {
            h.post(() -> voice.speakTc(key, voiceId, model, chunks, prev, semis, tempo, pause));
        }
        @JavascriptInterface public void tcGet(String id, String path, String key) { voice.tcGet(id, path, key); }

        @JavascriptInterface public boolean hasHeadphones() { return headphonesOn(); }
        /** 이어폰 끼고 있을 때 공주가 말하는 중에도 계속 듣기(끼어들기) */
        @JavascriptInterface public void setBargeIn(boolean b) { barge = b; }
        @JavascriptInterface public void buzz() {
            try {
                Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
                v.vibrate(VibrationEffect.createWaveform(new long[]{0, 60, 80, 60}, -1));
            } catch (Exception e) {}
        }

        @JavascriptInterface public void screenStart() { h.post(MainActivity.this::requestScreen); }
        @JavascriptInterface public void screenStop() { h.post(() -> stopService(new Intent(MainActivity.this, ScreenService.class))); }
        @JavascriptInterface public boolean screenOn() { return ScreenService.inst != null && ScreenService.inst.live(); }
        @JavascriptInterface public String screenShot(double maxSide, double q) {
            ScreenService s = ScreenService.inst;
            return s == null ? "" : s.shot((int) maxSide, (int) q);
        }
    }

    boolean headphonesOn() {
        AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int t = d.getType();
            if (t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_USB_HEADSET
                || (Build.VERSION.SDK_INT >= 31 && t == AudioDeviceInfo.TYPE_BLE_HEADSET)) return true;
        }
        return false;
    }
}
