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

public class GlitchService extends Service {

    private static final String CHANNEL_ID = "glitch_service_channel";
    private SpeechRecognizer speechRecognizer;
    private Intent recognizerIntent;
    private Handler handler = new Handler(Looper.getMainLooper());
    private boolean isDestroyed = false;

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
        String lower = text.toLowerCase(Locale.GERMAN);
        return lower.contains("glitch")
                || lower.contains("glitsch")
                || lower.contains("gitsch")
                || lower.contains("kitsch")
                || lower.contains("glick")
                || lower.contains("klich")
                || lower.contains("glits")
                || lower.contains("hey glitch")
                || lower.contains("hey glitsch");
    }

    private void initRecognizer() {
        if (speechRecognizer != null) speechRecognizer.destroy();
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);

        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}

            @Override
            public void onError(int error) {
                if (!isDestroyed) handler.postDelayed(GlitchService.this::restartListening, 300);
            }

            @Override
            public void onResults(Bundle results) {
                if (isDestroyed) return;
                ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    checkForWakeWord(matches.get(0));
                } else {
                    handler.postDelayed(GlitchService.this::restartListening, 200);
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                if (isDestroyed) return;
                ArrayList<String> matches = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    if (containsWakeWord(matches.get(0))) {
                        wakeUpApp(matches.get(0));
                    }
                }
            }

            @Override public void onEvent(int eventType, Bundle params) {}
        });
    }

    private void checkForWakeWord(String text) {
        if (containsWakeWord(text)) {
            wakeUpApp(text);
        } else {
            handler.postDelayed(this::restartListening, 200);
        }
    }

    @SuppressWarnings("deprecation")
    private void wakeUpApp(String spokenText) {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            PowerManager.WakeLock wl = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "Glitch:WakeLock");
            wl.acquire(5000);
        }

        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra("wake_text", spokenText);
        startActivity(intent);
        stopSelf();
    }

    private void restartListening() {
        if (isDestroyed || speechRecognizer == null) return;
        handler.post(() -> {
            try {
                speechRecognizer.cancel();
                speechRecognizer.startListening(recognizerIntent);
            } catch (Exception e) {
                handler.postDelayed(this::restartListening, 600);
            }
        });
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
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
