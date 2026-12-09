package kr.suazinabi.gongjucam2;

import android.content.Intent;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;

/** 버튼 없이 계속 듣는다. 공주가 말하는 동안은 잠깐 귀를 막는다(자기 목소리를 듣지 않게). */
class Speech implements RecognitionListener {
    final MainActivity a;
    final Handler h = new Handler(Looper.getMainLooper());
    SpeechRecognizer rec;
    boolean want = false, active = false, hold = false, muted = false;
    int fails = 0;
    final Runnable again = this::begin;

    Speech(MainActivity a) { this.a = a; }

    void start() {
        want = true;
        if (!hold && !active) begin();
    }

    void stop() {
        want = false;
        h.removeCallbacks(again);
        if (rec != null) try { rec.cancel(); } catch (Exception e) {}
        if (active) { active = false; a.js("onListenState", false); }
        unmute();
    }

    /** 공주가 말하기 시작할 때 */
    void hold() {
        if (a.barge && a.headphonesOn()) return; // 이어폰이면 공주 목소리가 마이크에 안 들어가니 계속 듣는다(끼어들기)
        hold = true;
        h.removeCallbacks(again);
        if (active) {
            try { rec.cancel(); } catch (Exception e) {}
            active = false;
            a.js("onListenState", false);
        }
    }

    /** 공주가 다 말했을 때 */
    void release() {
        hold = false;
        if (want) { h.removeCallbacks(again); h.postDelayed(again, 300); }
    }

    void begin() {
        if (!want || hold || active) return;
        if (!SpeechRecognizer.isRecognitionAvailable(a)) { a.js("onNativeError", "이 폰에 음성 인식이 없어. 구글 앱을 켜 줘."); return; }
        if (rec == null) {
            rec = SpeechRecognizer.createSpeechRecognizer(a);
            rec.setRecognitionListener(this);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR");
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, a.getPackageName());
        mute();
        try {
            rec.startListening(i);
            active = true;
            a.js("onListenState", true);
        } catch (Exception e) {
            active = false;
            retry(800, true);
        }
    }

    void retry(long ms, boolean fresh) {
        if (fresh && rec != null) { try { rec.destroy(); } catch (Exception e) {} rec = null; }
        h.removeCallbacks(again);
        if (want && !hold) h.postDelayed(again, ms);
    }

    // 다시 들을 때마다 나는 '띵' 소리를 막는다
    void mute() {
        if (muted) return;
        try {
            AudioManager am = (AudioManager) a.getSystemService(MainActivity.AUDIO_SERVICE);
            am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0);
            am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0);
            muted = true;
        } catch (Exception e) {}
    }

    void unmute() {
        if (!muted) return;
        try {
            AudioManager am = (AudioManager) a.getSystemService(MainActivity.AUDIO_SERVICE);
            am.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0);
            am.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0);
        } catch (Exception e) {}
        muted = false;
    }

    void destroy() {
        stop();
        if (rec != null) { try { rec.destroy(); } catch (Exception e) {} rec = null; }
    }

    @Override public void onReadyForSpeech(Bundle b) { fails = 0; }
    @Override public void onBeginningOfSpeech() { a.js("onSpeechBegin"); }
    @Override public void onRmsChanged(float v) {}
    @Override public void onBufferReceived(byte[] b) {}
    @Override public void onEndOfSpeech() {}
    @Override public void onEvent(int t, Bundle b) {}

    @Override public void onPartialResults(Bundle b) {
        String t = first(b);
        if (t != null && !t.isEmpty()) a.js("onPartial", t);
    }

    @Override public void onResults(Bundle b) {
        active = false;
        String t = first(b);
        if (t != null && !t.trim().isEmpty()) a.js("onFinal", t.trim());
        retry(80, false);
    }

    @Override public void onError(int e) {
        active = false;
        if (e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            want = false; a.js("onListenState", false);
            a.js("onNativeError", "마이크 권한이 없으면 니 말을 못 들어.");
            return;
        }
        if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { retry(60, false); return; }
        fails++;
        // 바쁨·연결 문제는 잠깐 쉬었다가 새로 만든다. 계속 실패하면 점점 천천히
        retry(Math.min(5000, 400L * fails), true);
    }

    static String first(Bundle b) {
        if (b == null) return null;
        ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return r == null || r.isEmpty() ? null : r.get(0);
    }
}
