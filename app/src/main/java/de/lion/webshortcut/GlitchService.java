package de.lion.webshortcut;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Pattern;

public class GlitchService extends Service {

    public static final String ACTION_LIVE_TEXT = "de.lion.glitch.LIVE_TEXT";
    public static final String ACTION_FINAL_TEXT = "de.lion.glitch.FINAL_TEXT";
    public static final String ACTION_WAKE_UI = "de.lion.glitch.WAKE_UI";

    private static final String CHANNEL_ID = "glitch_service_channel";
    private static final Pattern WAKE_PATTERN = Pattern.compile(
            "\\b(glitch|glitsch|glotsch|glatsch|glutsch|gletsch|gitsch|kitsch|klitsch|glits|glick|klich|glig|glitz|blitz)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE
    );

    private SpeechRecognizer speechRecognizer;
    private Intent recognizerIntent;
    private Handler handler = new Handler(Looper.getMainLooper());
    private boolean isDestroyed = false;
    private boolean isAwakeInUtterance = false;

    @Override
    public void onCreate() {
        super.onCreate();
        startForegroundNotification();
        initRecognizer();
        restartListening();
    }

    private void startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Glitch Hintergrund", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
            Notification notification = new Notification.Builder(this, CHANNEL_ID)
                    .setContentTitle("Glitch")
                    .setContentText("Hört im Standby zu...")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .build();
            startForeground(1, notification);
        } else {
            Notification notification = new Notification.Builder(this)
                    .setContentTitle("Glitch")
                    .setContentText("Hört im Standby zu...")
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .build();
            startForeground(1, notification);
        }
    }

    private boolean containsWakeWord(String text) {
        if (text == null) return false;
        return WAKE_PATTERN.matcher(text.toLowerCase(Locale.GERMAN)).find();
    }

    private void initRecognizer() {
        if (speechRecognizer != null) speechRecognizer.destroy();
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L);

        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}

            @Override
            public void onError(int error) {
                isAwakeInUtterance = false;
                if (!isDestroyed) {
                    handler.postDelayed(GlitchService.this::restartListening, 50);
                }
            }

            @Override
            public void onResults(Bundle results) {
                if (isDestroyed) return;
                ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    String text = matches.get(0);
                    if (isAwakeInUtterance || containsWakeWord(text)) {
                        isAwakeInUtterance = false;
                        Intent finalIntent = new Intent(ACTION_FINAL_TEXT).setPackage(getPackageName());
                        finalIntent.putExtra("text", text);
                        sendBroadcast(finalIntent);
                        handler.postDelayed(GlitchService.this::stopSelf, 300);
                        return;
                    }
                }
                isAwakeInUtterance = false;
                handler.postDelayed(GlitchService.this::restartListening, 50);
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                if (isDestroyed) return;
                ArrayList<String> matches = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    String text = matches.get(0);
                    if (!isAwakeInUtterance && containsWakeWord(text)) {
                        isAwakeInUtterance = true;
                        wakeScreenAndOpenUI(text);
                    } else if (isAwakeInUtterance) {
                        Intent liveIntent = new Intent(ACTION_LIVE_TEXT).setPackage(getPackageName());
                        liveIntent.putExtra("text", text);
                        sendBroadcast(liveIntent);
                    }
                }
            }

            @Override public void onEvent(int eventType, Bundle params) {}
        });
    }

    @SuppressWarnings("deprecation")
    private void wakeScreenAndOpenUI(String initialText) {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            PowerManager.WakeLock wl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "Glitch:WakeLock");
            wl.acquire(5000);
        }

        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra("live_wake_text", initialText);
        startActivity(intent);

        Intent wakeBroadcast = new Intent(ACTION_WAKE_UI).setPackage(getPackageName());
        wakeBroadcast.putExtra("text", initialText);
        sendBroadcast(wakeBroadcast);
    }

    private void restartListening() {
        if (isDestroyed || speechRecognizer == null) return;
        handler.post(() -> {
            try {
                speechRecognizer.cancel();
                speechRecognizer.startListening(recognizerIntent);
            } catch (Exception e) {
                handler.postDelayed(this::restartListening, 150);
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }


    @Override
    public void onTaskRemoved(Intent rootIntent) {
        isDestroyed = true;
        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
                speechRecognizer.destroy();
            } catch (Exception ignored) {}
        }
        stopForeground(true);
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        isDestroyed = true;
        if (speechRecognizer != null) speechRecognizer.destroy();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
