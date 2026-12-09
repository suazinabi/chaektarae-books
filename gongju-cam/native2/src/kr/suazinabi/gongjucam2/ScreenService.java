package kr.suazinabi.gongjucam2;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;

/** 수아 폰 화면을 공주가 볼 수 있게 계속 비춰 두는 서비스. 마이크도 이 서비스 덕분에 다른 앱 위에서 계속 듣는다. */
public class ScreenService extends Service {
    static volatile ScreenService inst;
    static final String CH = "screen", STOP = "kr.suazinabi.gongjucam2.STOP";

    MediaProjection proj;
    VirtualDisplay vd;
    ImageReader ir;
    HandlerThread ht;
    Handler bh;
    final Object lock = new Object();
    Image latest;
    int w, h;
    boolean ended = false;

    @Override public IBinder onBind(Intent i) { return null; }

    boolean live() { return proj != null && !ended; }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        if (intent != null && STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        inst = this;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH, "공주가 화면 보는 중", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
            new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
            new Intent(this, ScreenService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("공주가 니 화면 보는 중")
            .setContentText("말로 물어보면 대답해. 누르면 공주캠으로 돌아가.")
            .setContentIntent(open)
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "그만 보기", stop).build())
            .setOngoing(true)
            .build();
        int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        try {
            startForeground(1, n, type);
        } catch (Exception e) {
            try { startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION); }
            catch (Exception e2) { MainActivity.screenReady(false); stopSelf(); return START_NOT_STICKY; }
        }
        if (proj != null) { MainActivity.screenReady(true); return START_NOT_STICKY; }

        try {
            int code = intent.getIntExtra("code", 0);
            Intent data = Build.VERSION.SDK_INT >= 33 ? intent.getParcelableExtra("data", Intent.class) : intent.getParcelableExtra("data");
            MediaProjectionManager m = (MediaProjectionManager) getSystemService(Context.MEDIA_PROJECTION_SERVICE);
            proj = m.getMediaProjection(code, data);
            if (proj == null) throw new IllegalStateException("no projection");
            ht = new HandlerThread("screen"); ht.start(); bh = new Handler(ht.getLooper());
            proj.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { bh.post(() -> { if (!ended) { cleanup(); MainActivity.screenEnded(); stopSelf(); } }); }
            }, bh);

            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            int sw, sh, dpi = getResources().getDisplayMetrics().densityDpi;
            if (Build.VERSION.SDK_INT >= 30) { Rect r = wm.getMaximumWindowMetrics().getBounds(); sw = r.width(); sh = r.height(); }
            else { DisplayMetrics dm = new DisplayMetrics(); wm.getDefaultDisplay().getRealMetrics(dm); sw = dm.widthPixels; sh = dm.heightPixels; }
            // 화면 그대로(줄이면 글씨가 뭉개진다). 아주 큰 화면만 긴 쪽 2800px까지
            float sc = Math.min(1f, 2800f / Math.max(sw, sh));
            w = Math.max(2, Math.round(sw * sc) & ~1); h = Math.max(2, Math.round(sh * sc) & ~1);
            ir = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
            ir.setOnImageAvailableListener(r -> {
                Image im = null;
                try { im = r.acquireLatestImage(); } catch (Exception e) {}
                if (im == null) return;
                synchronized (lock) { if (latest != null) latest.close(); latest = im; }
            }, bh);
            vd = proj.createVirtualDisplay("gongju", w, h, Math.max(120, Math.round(dpi * sc)),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, ir.getSurface(), null, bh);
            MainActivity.screenReady(true);
        } catch (Exception e) {
            cleanup();
            MainActivity.screenReady(false);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    /** 지금 화면을 jpeg base64로. 아직 한 장도 안 왔으면 빈 문자열 */
    String shot(int maxSide, int q) {
        Bitmap bmp;
        synchronized (lock) {
            if (latest == null) return "";
            try {
                Image.Plane p = latest.getPlanes()[0];
                ByteBuffer buf = p.getBuffer();
                int ps = p.getPixelStride(), rs = p.getRowStride();
                Bitmap raw = Bitmap.createBitmap(rs / ps, h, Bitmap.Config.ARGB_8888);
                buf.rewind();
                raw.copyPixelsFromBuffer(buf);
                bmp = raw.getWidth() == w ? raw : Bitmap.createBitmap(raw, 0, 0, w, h);
            } catch (Exception e) { return ""; }
        }
        if (maxSide <= 0) maxSide = 1568;
        float sc = Math.min(1f, (float) maxSide / Math.max(w, h));
        if (sc < 1f) bmp = Bitmap.createScaledBitmap(bmp, Math.round(w * sc), Math.round(h * sc), true);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, q <= 0 || q > 100 ? 90 : q, o);
        return Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
    }

    void cleanup() {
        ended = true;
        try { if (vd != null) vd.release(); } catch (Exception e) {}
        vd = null;
        synchronized (lock) { if (latest != null) { try { latest.close(); } catch (Exception e) {} latest = null; } }
        try { if (ir != null) ir.close(); } catch (Exception e) {}
        ir = null;
        MediaProjection p = proj; proj = null;
        try { if (p != null) p.stop(); } catch (Exception e) {}
    }

    @Override
    public void onDestroy() {
        boolean wasLive = !ended && proj != null;
        cleanup();
        if (ht != null) ht.quitSafely();
        if (inst == this) inst = null;
        if (wasLive) MainActivity.screenEnded();
        super.onDestroy();
    }
}
