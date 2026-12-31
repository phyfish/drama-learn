package com.fongmi.android.tv.study;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;

import com.fongmi.android.tv.R;
import com.fongmi.android.tv.utils.Notify;

import java.util.Locale;

/**
 * 单词发音朗读器（仅 mobile 源集使用）：基于系统 TextToSpeech 的 en-US 优先朗读。
 * <p>
 * 与阅读 TTS 分离：不复用只挑中文音色的 SystemTtsEngine，直接用 en-US / en-GB / en 语言回退；
 * 支持首次点击时引擎异步初始化完成后自动补播最后一次点击的词，连续点词只保留最新请求（QUEUE_FLUSH）。
 */
public final class WordSpeaker {

    private static final String UTTERANCE_ID = "webhtv-word-pronounce";

    private static volatile WordSpeaker shared;

    public static void speak(Context context, String rawWord) {
        if (context == null) return;
        String clean = WordSpeechPolicy.sanitizeForSpeech(rawWord);
        if (clean.isEmpty()) return;
        WordSpeaker speaker = shared(context.getApplicationContext());
        speaker.request(clean);
    }

    private static WordSpeaker shared(Context appContext) {
        if (shared == null) {
            synchronized (WordSpeaker.class) {
                if (shared == null) shared = new WordSpeaker(appContext);
            }
        }
        return shared;
    }

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private TextToSpeech tts;
    private boolean ready;
    private boolean initFailed;
    private String pendingWord;
    private String speakingWord;

    private WordSpeaker(Context appContext) {
        this.appContext = appContext;
    }

    private void request(String word) {
        if (initFailed) {
            Notify.show(R.string.player_study_tts_unavailable);
            return;
        }
        if (ready && tts != null) {
            speakNow(word);
            return;
        }
        pendingWord = word;
        if (tts != null) return;
        try {
            tts = new TextToSpeech(appContext, status -> mainHandler.post(() -> onInitResult(status)));
        } catch (Throwable e) {
            initFailed = true;
            tts = null;
            Notify.show(R.string.player_study_tts_unavailable);
        }
    }

    private void onInitResult(int status) {
        if (status != TextToSpeech.SUCCESS) {
            initFailed = true;
            ready = false;
            pendingWord = null;
            Notify.show(R.string.player_study_tts_unavailable);
            return;
        }
        ready = true;
        String target = pendingWord;
        pendingWord = null;
        if (target != null && !target.isEmpty()) speakNow(target);
    }

    private void speakNow(String word) {
        TextToSpeech engine = tts;
        if (!ready || engine == null) return;
        try {
            engine.stop();
            boolean langOk = false;
            for (Locale locale : WordSpeechPolicy.localeCandidates()) {
                int res = engine.setLanguage(locale);
                if (WordSpeechPolicy.isLanguageUsable(res)) {
                    langOk = true;
                    break;
                }
            }
            if (!langOk) {
                Notify.show(R.string.player_study_tts_unavailable);
                return;
            }
            engine.setSpeechRate(0.92f);
            Bundle params = new Bundle();
            int res = engine.speak(word, TextToSpeech.QUEUE_FLUSH, params, UTTERANCE_ID + "-" + System.nanoTime());
            if (res == TextToSpeech.ERROR) {
                Notify.show(R.string.player_study_tts_failed);
                return;
            }
            speakingWord = word;
        } catch (Throwable e) {
            Notify.show(R.string.player_study_tts_failed);
        }
    }

    /** 停止当前朗读并丢弃初始化期间排队的词（用于切换单词、关闭词卡或改播在线音频前清场）。 */
    public static void stop() {
        WordSpeaker speaker = shared;
        if (speaker != null) speaker.stopInternal();
    }

    private void stopInternal() {
        pendingWord = null;
        speakingWord = null;
        try {
            if (ready && tts != null) tts.stop();
        } catch (Throwable ignored) {
        }
    }

    public String currentSpeakingWord() {
        return speakingWord;
    }
}
