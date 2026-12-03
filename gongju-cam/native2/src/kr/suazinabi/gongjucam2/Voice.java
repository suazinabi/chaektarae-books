package kr.suazinabi.gongjucam2;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/** 공주 목소리: 타입캐스트 미오, 안 되면 폰 기본 목소리. */
class Voice {
    final MainActivity a;
    final Handler h = new Handler(Looper.getMainLooper());
    final ExecutorService net = Executors.newFixedThreadPool(2);
    TextToSpeech tts;
    volatile boolean ttsOk = false, speaking = false;
    float pitch = 1f, rate = 1.05f;
    volatile int gen = 0;
    volatile MediaPlayer mp;
    int utt = 0;

    Voice(MainActivity a) {
        this.a = a;
        tts = new TextToSpeech(a, st -> {
            boolean ok = st == TextToSpeech.SUCCESS;
            if (ok) { int r = tts.setLanguage(Locale.KOREAN); ok = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED; }
            ttsOk = ok;
            a.js("onTts", ok);
        });
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { h.post(() -> begun()); }
            @Override public void onDone(String id) { h.post(() -> { if (id.equals("u" + utt)) ended(); }); }
            @Override public void onError(String id) { h.post(() -> { if (id.equals("u" + utt)) ended(); }); }
            @Override public void onStop(String id, boolean interrupted) {}
        });
    }

    void begun() {
        if (speaking) return;
        speaking = true;
        a.speech.hold();
        a.js("onSpeakStart");
    }

    void ended() {
        if (!speaking) return;
        speaking = false;
        a.js("onSpeakDone");
        a.speech.release();
    }

    void speakTts(String text) {
        if (!ttsOk || text == null || text.trim().isEmpty()) { a.js("onSpeakDone"); return; }
        gen++;
        stopPlayer();
        tts.setPitch(pitch);
        tts.setSpeechRate(rate);
        Bundle p = new Bundle();
        utt++;
        begun();
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, p, "u" + utt);
    }

    void stop() {
        gen++;
        try { tts.stop(); } catch (Exception e) {}
        stopPlayer();
        ended();
    }

    void stopPlayer() {
        MediaPlayer m = mp; mp = null;
        if (m != null) { try { m.stop(); } catch (Exception e) {} try { m.release(); } catch (Exception e) {} }
    }

    /* ---------- 타입캐스트 ---------- */
    void speakTc(String key, String voiceId, String model, String chunksJson, String prev, double semis, double tempo, double pause) {
        final String[] ch;
        try {
            JSONArray arr = new JSONArray(chunksJson);
            ch = new String[arr.length()];
            for (int i = 0; i < ch.length; i++) ch[i] = arr.getString(i);
        } catch (Exception e) { a.js("onSpeakDone"); return; }
        if (ch.length == 0) { a.js("onSpeakDone"); return; }
        try { tts.stop(); } catch (Exception e) {}
        stopPlayer();
        final int my = ++gen;
        begun();
        new Thread(() -> {
            Future<Object> next = net.submit(() -> fetch(key, voiceId, model, ch, 0, prev, semis, tempo, my));
            for (int i = 0; i < ch.length; i++) {
                Object got;
                try { got = next.get(40, TimeUnit.SECONDS); } catch (Exception e) { got = new Fail(0, "시간 초과"); }
                if (my != gen) return;
                if (i + 1 < ch.length) {
                    final int k = i + 1;
                    next = net.submit(() -> fetch(key, voiceId, model, ch, k, prev, semis, tempo, my));
                }
                if (!(got instanceof File)) {
                    int code = got instanceof Fail ? ((Fail) got).code : 0;
                    String why = got instanceof Fail ? ((Fail) got).why : "응답 없음";
                    a.js("onTcError", code, why);
                    // 남은 말은 폰 목소리로
                    StringBuilder rest = new StringBuilder();
                    for (int j = i; j < ch.length; j++) rest.append(ch[j]).append(' ');
                    final String r = rest.toString().trim();
                    h.post(() -> {
                        if (my != gen) return;
                        if (ttsOk) { tts.setPitch(1f); tts.setSpeechRate(1.05f); utt++; tts.speak(r, TextToSpeech.QUEUE_FLUSH, new Bundle(), "u" + utt); }
                        else ended();
                    });
                    return;
                }
                if (!play((File) got, my)) return;
                ((File) got).delete();
                if (my != gen) return;
                if (i + 1 < ch.length && pause > 0) { try { Thread.sleep((long) (pause * 1000)); } catch (Exception e) {} }
            }
            h.post(() -> { if (my == gen) ended(); });
        }).start();
    }

    static class Fail { final int code; final String why; Fail(int c, String w) { code = c; why = w == null ? "" : w; } }

    /** 성공하면 소리 파일, 실패하면 Fail. 거절당하면 감정 프롬프트 없이, 연결이 끊기면 그냥 한 번 더 */
    Object fetch(String key, String voiceId, String model, String[] ch, int i, String prev, double semis, double tempo, int my) {
        Object r = fetch1(key, voiceId, model, ch, i, prev, semis, tempo, my, true);
        if (r instanceof Fail && my == gen) {
            Fail f = (Fail) r;
            if (f.code == 400 || f.code == 422) r = fetch1(key, voiceId, model, ch, i, prev, semis, tempo, my, false);
            else if (f.code == 0 || f.code >= 500) { try { Thread.sleep(600); } catch (Exception e) {} r = fetch1(key, voiceId, model, ch, i, prev, semis, tempo, my, true); }
        }
        return r;
    }

    Object fetch1(String key, String voiceId, String model, String[] ch, int i, String prev, double semis, double tempo, int my, boolean smart) {
        if (my != gen) return new Fail(0, "취소");
        try {
            JSONObject b = new JSONObject();
            b.put("voice_id", voiceId);
            b.put("text", ch[i]);
            b.put("model", model == null || model.isEmpty() ? "ssfm-v30" : model);
            b.put("language", "kor");
            if (smart && (model == null || !model.contains("v21"))) {
                StringBuilder before = new StringBuilder(prev == null ? "" : prev);
                for (int j = 0; j < i; j++) before.append(' ').append(ch[j]);
                StringBuilder after = new StringBuilder();
                for (int j = i + 1; j < ch.length; j++) after.append(ch[j]).append(' ');
                JSONObject pr = new JSONObject();
                pr.put("emotion_type", "smart");
                String bf = before.toString().trim(), af = after.toString().trim();
                if (bf.length() > 1900) bf = bf.substring(bf.length() - 1900);
                if (af.length() > 1900) af = af.substring(0, 1900);
                if (!bf.isEmpty()) pr.put("previous_text", bf);
                if (!af.isEmpty()) pr.put("next_text", af);
                b.put("prompt", pr);
            }
            JSONObject out = new JSONObject();
            out.put("audio_pitch", (int) Math.round(semis));
            out.put("audio_tempo", tempo <= 0 ? 1.0 : tempo);
            out.put("audio_format", "wav");
            b.put("output", out);

            HttpURLConnection c = (HttpURLConnection) new URL("https://api.typecast.ai/v1/text-to-speech").openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(25000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("X-API-KEY", key);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) { o.write(b.toString().getBytes("UTF-8")); }
            int code = c.getResponseCode();
            if (code != 200) {
                String body = "";
                try { InputStream es = c.getErrorStream(); if (es != null) body = MainActivity.readAll(es); } catch (Exception e) {}
                if (body.length() > 160) body = body.substring(0, 160);
                return new Fail(code, body);
            }
            File f = File.createTempFile("tc", ".wav", a.getCacheDir());
            try (InputStream in = c.getInputStream(); FileOutputStream fo = new FileOutputStream(f)) {
                byte[] buf = new byte[16384]; int n;
                while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            }
            if (f.length() < 100) { f.delete(); return new Fail(code, "빈 소리 파일"); }
            return f;
        } catch (Exception e) {
            return new Fail(0, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    boolean play(File f, int my) {
        CountDownLatch done = new CountDownLatch(1);
        MediaPlayer m = new MediaPlayer();
        try {
            m.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
            m.setDataSource(f.getAbsolutePath());
            m.setOnCompletionListener(x -> done.countDown());
            m.setOnErrorListener((x, w, e) -> { done.countDown(); return true; });
            m.prepare();
            if (my != gen) { m.release(); return false; }
            mp = m;
            m.start();
            while (!done.await(200, TimeUnit.MILLISECONDS)) { if (my != gen) return false; }
        } catch (Exception e) {
            a.js("onTcError", -1, "재생 실패 " + e.getClass().getSimpleName());
            return my == gen;
        } finally {
            if (mp == m) { mp = null; try { m.release(); } catch (Exception e) {} }
            f.delete();
        }
        return my == gen;
    }

    void tcGet(String id, String path, String key) {
        net.submit(() -> {
            int code = 0; String body = "";
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("https://api.typecast.ai" + path).openConnection();
                c.setConnectTimeout(8000); c.setReadTimeout(15000);
                c.setRequestProperty("X-API-KEY", key);
                code = c.getResponseCode();
                InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
                if (in != null) body = MainActivity.readAll(in);
            } catch (Exception e) {}
            a.js("onTc", id, code, body);
        });
    }

    void destroy() {
        gen++;
        stopPlayer();
        try { tts.shutdown(); } catch (Exception e) {}
        net.shutdownNow();
    }
}
