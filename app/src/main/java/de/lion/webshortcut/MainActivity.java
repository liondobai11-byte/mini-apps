package de.lion.webshortcut;

import android.Manifest;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends Activity {

    private static final int REQ_AUDIO = 100;
    private static final String PREFS = "GlitchPrefs";
    private static final String KEY_API = "gemini_api_key";

    private static final int COLOR_STANDBY = Color.BLACK;
    private static final int COLOR_LISTENING = Color.parseColor("#00FF66");
    private static final int COLOR_THINKING = Color.parseColor("#0088FF");
    private static final int COLOR_SPEAKING = Color.parseColor("#FF2222");

    private static final long LISTEN_TIMEOUT_MS = 5000; // 5 Sekunden warten

    private FrameLayout rootLayout;
    private TextView statusText;
    private GradientDrawable borderDrawable;
    private int currentBorderColor = COLOR_STANDBY;
    private ValueAnimator colorAnimator;

    private SpeechRecognizer speechRecognizer;
    private Intent recognizerIntent;
    private TextToSpeech tts;
    private Handler handler = new Handler(Looper.getMainLooper());

    private boolean isAwake = false;
    private boolean isBusy = false;

    private final Runnable listenTimeoutRunnable = () -> {
        if (isAwake && !isBusy) {
            isAwake = false;
            setStatus(COLOR_STANDBY, "");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            );
        }
        hideSystemUI();

        rootLayout = new FrameLayout(this);
        borderDrawable = new GradientDrawable();
        borderDrawable.setColor(Color.BLACK);
        borderDrawable.setCornerRadius(dp(36));
        borderDrawable.setStroke(dp(14), COLOR_STANDBY);
        rootLayout.setBackground(borderDrawable);

        statusText = new TextView(this);
        statusText.setText("");
        statusText.setTextColor(Color.WHITE);
        statusText.setTextSize(22);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(dp(48), dp(48), dp(48), dp(48));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        );
        rootLayout.addView(statusText, lp);
        setContentView(rootLayout);

        rootLayout.setOnClickListener(v -> {
            if (!isBusy) {
                stopService(new Intent(this, GlitchService.class));
                startListeningWindow();
            }
        });

        rootLayout.setOnLongClickListener(v -> {
            showModernSettingsDialog();
            return true;
        });

        initTTS();
        checkPermissionsAndStart();
        handleIntentWake(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntentWake(intent);
    }

    private void handleIntentWake(Intent intent) {
        if (intent != null && intent.hasExtra("wake_text")) {
            String wakeText = intent.getStringExtra("wake_text");
            intent.removeExtra("wake_text");
            if (wakeText != null && !isBusy) {
                isAwake = true;
                setStatus(COLOR_LISTENING, "");
                handleSpokenText(wakeText);
            }
        }
    }

    private void startListeningWindow() {
        isAwake = true;
        setStatus(COLOR_LISTENING, "");
        resetListenTimeout();
        restartListening();
    }

    private void resetListenTimeout() {
        handler.removeCallbacks(listenTimeoutRunnable);
        handler.postDelayed(listenTimeoutRunnable, LISTEN_TIMEOUT_MS);
    }

    private void cancelListenTimeout() {
        handler.removeCallbacks(listenTimeoutRunnable);
    }

    private void hideSystemUI() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
        );
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
    }

    private void setScreenBrightness(float brightness) {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = brightness;
        getWindow().setAttributes(lp);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void animateBorderColor(int targetColor) {
        if (colorAnimator != null && colorAnimator.isRunning()) {
            colorAnimator.cancel();
        }
        colorAnimator = ValueAnimator.ofObject(new ArgbEvaluator(), currentBorderColor, targetColor);
        colorAnimator.setDuration(600);
        colorAnimator.addUpdateListener(animator -> {
            int animatedColor = (int) animator.getAnimatedValue();
            borderDrawable.setStroke(dp(14), animatedColor);
            currentBorderColor = animatedColor;
        });
        colorAnimator.start();
    }

    private void setStatus(int borderColor, String text) {
        runOnUiThread(() -> {
            animateBorderColor(borderColor);
            if (borderColor == COLOR_STANDBY) {
                cancelListenTimeout();
                statusText.setText("");
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                setScreenBrightness(0.01f);
                startBackgroundService();
            } else {
                stopService(new Intent(this, GlitchService.class));
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
                statusText.setText(text);
                statusText.setTextColor(Color.WHITE);
            }
        });
    }

    private void startBackgroundService() {
        Intent serviceIntent = new Intent(this, GlitchService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
    }

    private void initTTS() {
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                tts.setLanguage(Locale.GERMAN);
                tts.setSpeechRate(1.05f);
                tts.setPitch(0.95f);

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    Set<Voice> voices = tts.getVoices();
                    if (voices != null) {
                        Voice bestVoice = null;
                        for (Voice v : voices) {
                            if (v.getLocale().getLanguage().equals("de")) {
                                if (bestVoice == null || v.getQuality() > bestVoice.getQuality()) {
                                    bestVoice = v;
                                }
                            }
                        }
                        if (bestVoice != null) {
                            tts.setVoice(bestVoice);
                        }
                    }
                }

                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                        setStatus(COLOR_SPEAKING, statusText.getText().toString());
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        finishSpeaking();
                    }

                    @Override
                    public void onError(String utteranceId) {
                        finishSpeaking();
                    }
                });
            }
        });
    }

    private void finishSpeaking() {
        isBusy = false;
        isAwake = false;
        setStatus(COLOR_STANDBY, "");
    }

    private void checkPermissionsAndStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_AUDIO);
        } else {
            startAppFlow();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_AUDIO && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startAppFlow();
        } else {
            setStatus(COLOR_SPEAKING, "Mikrofon-Berechtigung fehlt!");
        }
    }

    private void startAppFlow() {
        String key = getApiKey();
        if (key == null || key.isEmpty()) {
            setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
            showModernSettingsDialog();
        } else {
            initSpeechRecognizer();
            if (!isBusy && !isAwake) {
                setStatus(COLOR_STANDBY, "");
            }
        }
    }

    private String getApiKey() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        return prefs.getString(KEY_API, "");
    }

    private void showModernSettingsDialog() {
        cancelListenTimeout();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);

        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(28), dp(24), dp(28), dp(24));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#141414"));
        cardBg.setCornerRadius(dp(28));
        cardBg.setStroke(dp(2), Color.parseColor("#2A2A2A"));
        card.setBackground(cardBg);

        TextView title = new TextView(this);
        title.setText("Glitch Einstellungen");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Gemini API-Schlüssel");
        subtitle.setTextColor(Color.parseColor("#888888"));
        subtitle.setTextSize(13);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(4), 0, dp(16));
        card.addView(subtitle);

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setText(getApiKey());
        input.setHint("API-Key hier einfügen...");
        input.setHintTextColor(Color.parseColor("#555555"));
        input.setTextColor(Color.WHITE);
        input.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#222222"));
        inputBg.setCornerRadius(dp(16));
        input.setBackground(inputBg);
        card.addView(input);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);
        buttons.setPadding(0, dp(20), 0, 0);

        Button cancelBtn = new Button(this);
        cancelBtn.setText("Abbrechen");
        cancelBtn.setTextColor(Color.parseColor("#AAAAAA"));
        cancelBtn.setAllCaps(false);
        GradientDrawable cancelBg = new GradientDrawable();
        cancelBg.setColor(Color.parseColor("#262626"));
        cancelBg.setCornerRadius(dp(20));
        cancelBtn.setBackground(cancelBg);
        cancelBtn.setPadding(dp(18), dp(10), dp(18), dp(10));
        cancelBtn.setOnClickListener(v -> {
            dialog.dismiss();
            setStatus(COLOR_STANDBY, "");
        });

        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        cancelLp.setMargins(0, 0, dp(12), 0);
        buttons.addView(cancelBtn, cancelLp);

        Button saveBtn = new Button(this);
        saveBtn.setText("Speichern");
        saveBtn.setTextColor(Color.BLACK);
        saveBtn.setTypeface(null, Typeface.BOLD);
        saveBtn.setAllCaps(false);
        GradientDrawable saveBg = new GradientDrawable();
        saveBg.setColor(COLOR_LISTENING);
        saveBg.setCornerRadius(dp(20));
        saveBtn.setBackground(saveBg);
        saveBtn.setPadding(dp(22), dp(10), dp(22), dp(10));
        saveBtn.setOnClickListener(v -> {
            String key = input.getText().toString().trim();
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_API, key).apply();
            dialog.dismiss();
            initSpeechRecognizer();
            setStatus(COLOR_STANDBY, "");
        });
        buttons.addView(saveBtn);

        card.addView(buttons);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                dp(360),
                FrameLayout.LayoutParams.WRAP_CONTENT
        );
        dialog.setContentView(card, cardLp);
        dialog.show();
    }

    private void initSpeechRecognizer() {
        if (speechRecognizer != null) {
            speechRecognizer.destroy();
        }
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
        recognizerIntent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE");
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L);
        recognizerIntent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L);

        speechRecognizer.setRecognitionListener(new RecognitionListener() {
            @Override public void onReadyForSpeech(Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}

            @Override
            public void onError(int error) {
                if (!isBusy && isAwake) {
                    // Während des 5-Sekunden-Fensters weiter zuhören
                    handler.postDelayed(MainActivity.this::restartListening, 300);
                }
            }

            @Override
            public void onResults(Bundle results) {
                if (isBusy) return;
                ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    handleSpokenText(matches.get(0));
                } else if (isAwake) {
                    handler.postDelayed(MainActivity.this::restartListening, 300);
                }
            }

            @Override public void onPartialResults(Bundle partialResults) {}
            @Override public void onEvent(int eventType, Bundle params) {}
        });
    }

    private void restartListening() {
        runOnUiThread(() -> {
            if (isBusy || !isAwake || speechRecognizer == null) return;
            try {
                speechRecognizer.cancel();
                speechRecognizer.startListening(recognizerIntent);
            } catch (Exception e) {
                handler.postDelayed(this::restartListening, 500);
            }
        });
    }

    private void handleSpokenText(String spoken) {
        String lower = spoken.toLowerCase(Locale.GERMAN);
        if (isAwake || lower.contains("glitch")) {
            // Wake-Word und Füllwörter wie "hey" / "hallo" entfernen, um zu prüfen, ob noch eine Frage kam
            String prompt = spoken
                    .replaceAll("(?i)\\b(hey|hallo|hi|ok|okay)\\b", "")
                    .replaceAll("(?i)\\bglitch\\b", "")
                    .trim();

            if (prompt.isEmpty()) {
                // Nur der Name wurde genannt -> still bleiben & 5 Sekunden weiter zuhören
                isAwake = true;
                setStatus(COLOR_LISTENING, "");
                resetListenTimeout();
                restartListening();
                return;
            }

            // Es wurde noch etwas gesagt -> Timer stoppen & antworten!
            cancelListenTimeout();
            isBusy = true;
            isAwake = false;
            setStatus(COLOR_THINKING, "");
            askGemini(prompt);
        } else {
            isAwake = false;
            setStatus(COLOR_STANDBY, "");
        }
    }

    private void askGemini(String prompt) {
        new Thread(() -> {
            try {
                String apiKey = getApiKey();
                URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-lite-latest:generateContent?key=" + apiKey);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setDoOutput(true);

                JSONObject part = new JSONObject();
                part.put("text", "Antworte kurz, freundlich und auf Deutsch (maximal 2 Sätze): " + prompt);
                JSONArray parts = new JSONArray().put(part);
                JSONObject content = new JSONObject().put("parts", parts);
                JSONObject body = new JSONObject().put("contents", new JSONArray().put(content));

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream(),
                        StandardCharsets.UTF_8
                ));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();

                if (code >= 200 && code < 300) {
                    JSONObject json = new JSONObject(sb.toString());
                    String reply = json.getJSONArray("candidates")
                            .getJSONObject(0)
                            .getJSONObject("content")
                            .getJSONArray("parts")
                            .getJSONObject(0)
                            .getString("text");
                    speak(reply.trim());
                } else {
                    speak("Fehler " + code);
                }
            } catch (Exception e) {
                speak("Verbindungsfehler.");
            }
        }).start();
    }

    private void speak(String text) {
        runOnUiThread(() -> {
            setStatus(COLOR_SPEAKING, "");
            if (tts != null) {
                Bundle params = new Bundle();
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "glitch_utt");
            } else {
                handler.postDelayed(this::finishSpeaking, 3000);
            }
        });
    }

    @Override
    protected void onDestroy() {
        cancelListenTimeout();
        if (colorAnimator != null) colorAnimator.cancel();
        if (speechRecognizer != null) speechRecognizer.destroy();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        super.onDestroy();
    }
}
