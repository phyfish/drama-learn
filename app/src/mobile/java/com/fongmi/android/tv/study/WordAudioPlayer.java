package com.fongmi.android.tv.study;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;

import java.util.HashSet;
import java.util.Set;

/**
 * 词卡发音播放器（仅 mobile 源集使用）：优先在线 mp3（词典 phonetics[].audio），播放失败或音源为空时静默回退系统 TTS（{@link WordSpeaker}）。
 * 与网页优先播 dictAudioUrl、失败回退 speechSynthesis 的行为一致。
 * 使用 prepareAsync 异步加载网络音频；同一音源在本次进程内已失败后直接走 TTS，避免反复等待网络超时。
 */
public final class WordAudioPlayer {

    private static volatile WordAudioPlayer shared;

    /** 在线音源朗读入口；audioUrl 为空或非法时直接回退 TTS。 */
    public static void speak(Context context, String rawWord, String audioUrl) {
        if (context == null) return;
        String clean = WordSpeechPolicy.sanitizeForSpeech(rawWord);
        if (clean.isEmpty()) return;
        WordAudioPlayer player = shared(context.getApplicationContext());
        player.request(clean, WordSpeechPolicy.normalizeAudioUrl(audioUrl));
    }

    /** 停止当前在线音频与系统 TTS 发音（切换查询词或关闭词卡时调用）。 */
    public static void stop() {
        WordAudioPlayer player = shared;
        if (player != null) player.stopInternal();
        WordSpeaker.stop();
    }

    private static WordAudioPlayer shared(Context appContext) {
        if (shared == null) {
            synchronized (WordAudioPlayer.class) {
                if (shared == null) shared = new WordAudioPlayer(appContext);
            }
        }
        return shared;
    }

    private final Context appContext;
    private final Set<String> failedUrls = new HashSet<>();
    private MediaPlayer player;
    private int generation;

    private WordAudioPlayer(Context appContext) {
        this.appContext = appContext;
    }

    private synchronized void request(String word, String url) {
        releasePlayer();
        WordSpeaker.stop();
        if (url.isEmpty() || failedUrls.contains(url)) {
            WordSpeaker.speak(appContext, word);
            return;
        }
        final int myGen = ++generation;
        try {
            MediaPlayer mp = new MediaPlayer();
            player = mp;
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            mp.setDataSource(appContext, Uri.parse(url));
            mp.setOnPreparedListener(p -> {
                synchronized (WordAudioPlayer.this) {
                    if (myGen != generation) return;
                }
                try {
                    p.start();
                } catch (Throwable t) {
                    onAudioFailed(p, url, word, myGen);
                }
            });
            mp.setOnCompletionListener(this::releaseSpecific);
            mp.setOnErrorListener((p, what, extra) -> {
                onAudioFailed(p, url, word, myGen);
                return true;
            });
            mp.prepareAsync();
        } catch (Throwable t) {
            markFailed(url);
            generation++;
            releasePlayer();
            WordSpeaker.speak(appContext, word);
        }
    }

    private void onAudioFailed(MediaPlayer target, String url, String word, int myGen) {
        boolean current;
        synchronized (this) {
            markFailed(url);
            releaseSpecific(target);
            current = myGen == generation;
        }
        if (current) WordSpeaker.speak(appContext, word);
    }

    private synchronized void markFailed(String url) {
        if (failedUrls.size() >= 64) failedUrls.clear();
        failedUrls.add(url);
    }

    private synchronized void stopInternal() {
        generation++;
        releasePlayer();
    }

    private void releasePlayer() {
        releaseSpecific(player);
    }

    private synchronized void releaseSpecific(MediaPlayer target) {
        if (target == null) return;
        if (player == target) player = null;
        try {
            target.reset();
        } catch (Throwable ignored) {
        }
        try {
            target.release();
        } catch (Throwable ignored) {
        }
    }
}
