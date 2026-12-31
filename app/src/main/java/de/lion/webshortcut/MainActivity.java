package de.lion.webshortcut;

import android.Manifest;
import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.util.Base64;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.os.BatteryManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import android.os.CountDownTimer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import android.widget.TextClock;
import android.widget.ScrollView;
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
import android.view.KeyEvent;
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
    private static final String KEY_XBOX_API = "xbox_api_key";
    private static final String KEY_VOICE = "gemini_voice";
    private static final String KEY_SYSTEM_PROMPT = "system_prompt";
    private static final String DEFAULT_SYSTEM_PROMPT = "Albert. Antworte extrem kurz (max. 2 Sätze), locker, direkt, ohne Füllwörter.";
    private static final String[] GEMINI_VOICES = {"Lyra", "Leda", "Aoede", "Kore", "Zephyr", "Puck", "Charon", "Fenrir", "Orus", "Callirrhoe", "Autonoe", "Enceladus", "Iapetus", "Umbriel", "Algieba", "Despina", "Erinome", "Algenib", "Rasalgethi", "Laomedeia", "Achernar", "Alnilam", "Schedar", "Gacrux", "Pulcherrima", "Achird", "Zubenelgenubi", "Vindemiatrix", "Sadachbia", "Sadaltager", "Sulafat", "Android-TTS (Offline)"};
    private AudioTrack currentAudioTrack;

    private static final int COLOR_STANDBY = Color.BLACK;
    private static final int COLOR_LISTENING = Color.parseColor("#00FF66");
    private static final int COLOR_THINKING = Color.parseColor("#0088FF");
    private static final int COLOR_SPEAKING = Color.parseColor("#FF2222");

    private static final long LISTEN_TIMEOUT_MS = 5000;
    private static final int MAX_MEMORY_TURNS = 10;

    private FrameLayout rootLayout;
    private TextView statusText;
    private GradientDrawable borderDrawable;
    private int currentBorderColor = COLOR_STANDBY;
    private ValueAnimator colorAnimator;
    private ValueAnimator pulseAnimator;
    private BorderSnakeView snakeBorder;
    private CountDownTimer activeTimer;
    private TextView timerBadge;
    private LinearLayout idleDashboard;
    private TextClock clockView;
    private TextView xboxFriendsView;
    private final Runnable xboxRefreshTask = new Runnable() {
        @Override
        public void run() {
            fetchXboxFriends();
            if (idleDashboard != null) {
                float shiftX = (float) ((Math.random() - 0.5) * dp(12));
                float shiftY = (float) ((Math.random() - 0.5) * dp(12));
                idleDashboard.setTranslationX(shiftX);
                idleDashboard.setTranslationY(shiftY);
            }
            handler.postDelayed(this, 300_000L);
        }
    };

    private SpeechRecognizer speechRecognizer;
    private Intent recognizerIntent;
    private TextToSpeech tts;
    private Handler handler = new Handler(Looper.getMainLooper());

    private boolean isAwake = false;

    private final BroadcastReceiver serviceReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            String text = intent.getStringExtra("text");
            if (text == null || isBusy) return;

            if (GlitchService.ACTION_WAKE_UI.equals(action) || GlitchService.ACTION_LIVE_TEXT.equals(action)) {
                isAwake = true;
                runOnUiThread(() -> {
                    animateBorderColor(COLOR_LISTENING);
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    // setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
                    statusText.setText(text);
                });
            } else if (GlitchService.ACTION_FINAL_TEXT.equals(action)) {
                isAwake = true;
                handleSpokenText(text);
            }
        }
    };

    private boolean isBusy = false;
    private boolean volUpPressed = false;
    private boolean volDownPressed = false;

    // Gedächtnis (speichert die letzten Fragen & Antworten als JSON)
    private JSONArray chatHistory = new JSONArray();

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
        borderDrawable.setStroke(dp(8), COLOR_STANDBY);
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



        timerBadge = new TextView(this);
        timerBadge.setText("");
        timerBadge.setTextColor(Color.parseColor("#CC00FF66"));
        timerBadge.setTextSize(18);
        timerBadge.setTypeface(null, Typeface.BOLD);
        timerBadge.setPadding(dp(26), dp(18), dp(18), dp(18));
        timerBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams timerLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START
        );
        rootLayout.addView(timerBadge, timerLp);


        snakeBorder = new BorderSnakeView(this);
        snakeBorder.setBorderColor(COLOR_STANDBY, false);
        rootLayout.addView(snakeBorder, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));


        idleDashboard = new LinearLayout(this);
        idleDashboard.setOrientation(LinearLayout.VERTICAL);
        idleDashboard.setGravity(Gravity.CENTER);
        idleDashboard.setPadding(dp(24), dp(16), dp(24), dp(16));

        clockView = new TextClock(this);
        clockView.setFormat24Hour("HH:mm");
        clockView.setFormat12Hour("HH:mm");
        clockView.setTextColor(Color.parseColor("#80C4FF"));
        clockView.setShadowLayer(32f, 0f, 0f, Color.parseColor("#3B8FF3"));
        clockView.setShadowLayer(22f, 0f, 0f, Color.parseColor("#3B8FF3"));
        clockView.setTextSize(110);
        clockView.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        clockView.setGravity(Gravity.CENTER);
        idleDashboard.addView(clockView);

        xboxFriendsView = new TextView(this);
        xboxFriendsView.setTextColor(Color.parseColor("#80C4FF"));
        xboxFriendsView.setShadowLayer(12f, 0f, 0f, Color.parseColor("#88FFFFFF"));
        xboxFriendsView.setShadowLayer(10f, 0f, 0f, Color.parseColor("#66FFFFFF"));
        xboxFriendsView.setTextSize(15);
        xboxFriendsView.setGravity(Gravity.CENTER);
        xboxFriendsView.setPadding(0, dp(10), 0, 0);
        xboxFriendsView.setText("");
        xboxFriendsView.setVisibility(View.GONE);
        idleDashboard.addView(xboxFriendsView);

        FrameLayout.LayoutParams dashLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
        );
        idleDashboard.setLayerType(View.LAYER_TYPE_NONE, null);
        rootLayout.addView(idleDashboard, dashLp);

        android.view.WindowManager.LayoutParams lpBright = getWindow().getAttributes();
        lpBright.screenBrightness = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lpBright);
        setContentView(rootLayout);
        
        rootLayout.setOnClickListener(v -> {
            if (isBusy) {
                // Sofort unterbrechen und zurück in den Standby (kein Zuhören per Tipp)
                handler.removeCallbacksAndMessages(null);
                if (currentAudioTrack != null) {
                    try { currentAudioTrack.stop(); currentAudioTrack.release(); } catch (Exception ignored) {}
                    currentAudioTrack = null;
                }
                if (tts != null) tts.stop();
                isBusy = false;
                isAwake = false;
                setStatus(COLOR_STANDBY, "");
            }
        });

        rootLayout.setOnLongClickListener(v -> {
            showModernSettingsDialog();
            return true;
        });


        IntentFilter filter = new IntentFilter();
        filter.addAction(GlitchService.ACTION_WAKE_UI);
        filter.addAction(GlitchService.ACTION_LIVE_TEXT);
        filter.addAction(GlitchService.ACTION_FINAL_TEXT);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(serviceReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(serviceReceiver, filter);
        }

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
        if (intent != null && intent.hasExtra("live_wake_text")) {
            String liveText = intent.getStringExtra("live_wake_text");
            intent.removeExtra("live_wake_text");
            if (liveText != null && !isBusy) {
                isAwake = true;
                runOnUiThread(() -> {
                    animateBorderColor(COLOR_LISTENING);
                    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    // setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
                    statusText.setText(liveText);
                });
            }
        } else if (intent != null && intent.hasExtra("wake_text")) {
            String wakeText = intent.getStringExtra("wake_text");
            intent.removeExtra("wake_text");
            if (wakeText != null && !isBusy) {
                isAwake = true;
                setStatus(COLOR_LISTENING, "Ich höre...");
                handleSpokenText(wakeText);
            }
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
                || lower.contains("glits");
    }

    private String cleanPrompt(String spoken) {
        return spoken
                .replaceAll("(?i)\\b(hey|hallo|hi|ok|okay)\\b", "")
                .replaceAll("(?i)\\b(glitch|glitsch|gitsch|kitsch|glick|klich|glits)\\b", "")
                .trim();
    }

    private void startListeningWindow() {
        isAwake = true;
        setStatus(COLOR_LISTENING, "Ich höre...");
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

    private void // setScreenBrightness(float brightness) {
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
            borderDrawable.setStroke(dp(8), animatedColor);
            currentBorderColor = animatedColor;
        });
        colorAnimator.start();
    }


    private void startPulse() {
        handler.removeCallbacks(xboxRefreshTask);
        stopPulse();
        cancelLocalTimer();
        int dimGreen = Color.parseColor("#005522");
        pulseAnimator = ValueAnimator.ofObject(new ArgbEvaluator(), COLOR_LISTENING, dimGreen);
        pulseAnimator.setDuration(1100);
        pulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnimator.addUpdateListener(anim -> {
            int c = (int) anim.getAnimatedValue();
            borderDrawable.setStroke(dp(8), c);
            currentBorderColor = c;
        });
        pulseAnimator.start();
    }

    private void stopPulse() {
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
            pulseAnimator = null;
        }
    }

    private void setStatus(int borderColor, String text) {
        runOnUiThread(() -> {
            if (idleDashboard != null) {
                idleDashboard.setVisibility(borderColor == COLOR_STANDBY ? View.VISIBLE : View.GONE);
            }
        });
        runOnUiThread(() -> {
            if (borderColor == COLOR_LISTENING) { startPulse(); } else { handler.removeCallbacks(xboxRefreshTask);
        stopPulse();
        cancelLocalTimer(); animateBorderColor(borderColor); }
            if (borderColor == COLOR_STANDBY) {
                cancelListenTimeout();
                statusText.setText("");
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                // setScreenBrightness(0.01f);
                startBackgroundService();
            } else {
                stopService(new Intent(this, GlitchService.class));
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                // setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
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
                        if (bestVoice != null) tts.setVoice(bestVoice);
                    }
                }
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String utteranceId) {}
                    @Override public void onDone(String utteranceId) { finishSpeaking(); }
                    @Override public void onError(String utteranceId) { finishSpeaking(); }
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
            // setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
            showModernSettingsDialog();
        } else {
            initSpeechRecognizer();
            if (!isBusy && !isAwake) setStatus(COLOR_STANDBY, "");
        }
    }

    private String getApiKey() {
        return getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_API, "");
    }

    private void showModernSettingsDialog() {
        cancelListenTimeout();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // setScreenBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        final String[] selectedVoice = { prefs.getString(KEY_VOICE, "Lyra") };

        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(20), dp(24), dp(20));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.parseColor("#161B26"));
        cardBg.setCornerRadius(dp(24));
        cardBg.setStroke(dp(1), Color.parseColor("#2E374A"));
        card.setBackground(cardBg);

        TextView title = new TextView(this);
        title.setText("Albert Einstellungen");
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, 0, 0, dp(12));
        card.addView(title);

        // API-Key
        final EditText apiInput = new EditText(this);
        apiInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        apiInput.setText(getApiKey());
        apiInput.setHint("Gemini API-Key...");
        apiInput.setHintTextColor(Color.parseColor("#666666"));
        apiInput.setTextColor(Color.WHITE);
        apiInput.setTextSize(14);
        apiInput.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable inputBg = new GradientDrawable();
        inputBg.setColor(Color.parseColor("#222938"));
        inputBg.setCornerRadius(dp(14));
        apiInput.setBackground(inputBg);
        card.addView(apiInput);

        // OpenXBL API-Key Eingabefeld
        TextView xboxLabel = new TextView(this);
        xboxLabel.setText("OpenXBL API-Key (für Xbox Freunde)");
        xboxLabel.setTextColor(Color.parseColor("#9BA3B4"));
        xboxLabel.setTextSize(12);
        card.addView(xboxLabel);

        EditText xboxInput = new EditText(this);
        xboxInput.setText(prefs.getString(KEY_XBOX_API, ""));
        xboxInput.setHint("xbl.io API-Key einfügen...");
        xboxInput.setHintTextColor(Color.parseColor("#666D7D"));
        xboxInput.setTextColor(Color.WHITE);
        xboxInput.setTextSize(13);
        xboxInput.setSingleLine(true);
        GradientDrawable xboxBg = new GradientDrawable();
        xboxBg.setColor(Color.parseColor("#222938"));
        xboxBg.setCornerRadius(dp(12));
        xboxInput.setBackground(xboxBg);
        xboxInput.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams xLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        xLp.setMargins(0, dp(4), 0, dp(12));
        xboxInput.setLayoutParams(xLp);
        card.addView(xboxInput);


        // Button "Stimmen" (öffnet eigenes Auswahl-Fenster)
        Button voicesBtn = new Button(this);
        voicesBtn.setText("Stimmen: " + selectedVoice[0]);
        voicesBtn.setTextColor(Color.WHITE);
        voicesBtn.setAllCaps(false);
        voicesBtn.setTextSize(14);
        GradientDrawable voiceBtnBg = new GradientDrawable();
        voiceBtnBg.setColor(Color.parseColor("#262F40"));
        voiceBtnBg.setCornerRadius(dp(14));
        voicesBtn.setBackground(voiceBtnBg);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        vLp.setMargins(0, dp(12), 0, dp(12));
        voicesBtn.setLayoutParams(vLp);
        voicesBtn.setOnClickListener(v -> {
            int checkedIdx = 0;
            for (int i = 0; i < GEMINI_VOICES.length; i++) {
                if (GEMINI_VOICES[i].equals(selectedVoice[0])) {
                    checkedIdx = i;
                    break;
                }
            }
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Stimme wählen")
                    .setSingleChoiceItems(GEMINI_VOICES, checkedIdx, (d, which) -> {
                        selectedVoice[0] = GEMINI_VOICES[which];
                        voicesBtn.setText("Stimmen: " + selectedVoice[0]);
                        d.dismiss();
                    })
                    .setNegativeButton("Abbrechen", null)
                    .show();
        });
        card.addView(voicesBtn);

        // Button "Vorstellen / Testen"
        Button testBtn = new Button(this);
        testBtn.setText("Vorstellen / Testen");
        testBtn.setTextColor(Color.WHITE);
        testBtn.setAllCaps(false);
        testBtn.setTextSize(14);
        GradientDrawable testBtnBg = new GradientDrawable();
        testBtnBg.setColor(Color.parseColor("#1E3A5F"));
        testBtnBg.setCornerRadius(dp(14));
        testBtn.setBackground(testBtnBg);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        tLp.setMargins(0, 0, 0, dp(12));
        testBtn.setLayoutParams(tLp);
        testBtn.setOnClickListener(v -> {
            String chosenVoice = selectedVoice[0];
            prefs.edit()
                    .putString(KEY_API, apiInput.getText().toString().trim())
                    .putString(KEY_XBOX_API, xboxInput.getText().toString().trim())
                    .putString(KEY_VOICE, chosenVoice)
                    .apply();
            fetchXboxFriends();
            dialog.dismiss();
            isBusy = true;
            isAwake = false;
            speak("Test", "Hallo! Ich bin Albert. Ich höre zu und bin bereit.");
        });
        card.addView(testBtn);


        // System-Prompt (token-sparend)
        TextView promptLabel = new TextView(this);
        promptLabel.setText("System-Prompt (token-sparend)");
        promptLabel.setTextColor(Color.parseColor("#888888"));
        promptLabel.setTextSize(12);
        promptLabel.setPadding(dp(2), 0, 0, dp(4));
        card.addView(promptLabel);

        final EditText promptInput = new EditText(this);
        promptInput.setText(prefs.getString(KEY_SYSTEM_PROMPT, DEFAULT_SYSTEM_PROMPT));
        promptInput.setTextColor(Color.WHITE);
        promptInput.setTextSize(13);
        promptInput.setMaxLines(3);
        promptInput.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable promptBg = new GradientDrawable();
        promptBg.setColor(Color.parseColor("#222938"));
        promptBg.setCornerRadius(dp(14));
        promptInput.setBackground(promptBg);
        card.addView(promptInput);

        // Hinweis zum Mikrofon
        TextView micNote = new TextView(this);
        micNote.setText("Hinweis: Wenn die App geschlossen wird, geht das Mikrofon sofort aus.");
        micNote.setTextColor(Color.parseColor("#666666"));
        micNote.setTextSize(11);
        micNote.setGravity(Gravity.CENTER);
        micNote.setPadding(0, dp(10), 0, dp(12));
        card.addView(micNote);

        // Untere Button-Reihe
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.END);

        Button clearBtn = new Button(this);
        clearBtn.setText("Gedächtnis leeren");
        clearBtn.setTextColor(Color.parseColor("#FF6666"));
        clearBtn.setAllCaps(false);
        clearBtn.setBackgroundColor(Color.TRANSPARENT);
        clearBtn.setOnClickListener(v -> chatHistory = new JSONArray());
        buttons.addView(clearBtn);

        Button saveBtn = new Button(this);
        saveBtn.setText("Speichern");
        saveBtn.setTextColor(Color.BLACK);
        saveBtn.setTypeface(null, Typeface.BOLD);
        saveBtn.setAllCaps(false);
        GradientDrawable saveBg = new GradientDrawable();
        saveBg.setColor(COLOR_LISTENING);
        saveBg.setCornerRadius(dp(18));
        saveBtn.setBackground(saveBg);
        saveBtn.setPadding(dp(20), dp(8), dp(20), dp(8));
        saveBtn.setOnClickListener(v -> {
            String newPrompt = promptInput.getText().toString().trim();
            if (newPrompt.isEmpty()) newPrompt = DEFAULT_SYSTEM_PROMPT;
            prefs.edit()
                    .putString(KEY_API, apiInput.getText().toString().trim())
                    .putString(KEY_XBOX_API, xboxInput.getText().toString().trim())
                    .putString(KEY_VOICE, selectedVoice[0])
                    .putString(KEY_SYSTEM_PROMPT, newPrompt)
                    .apply();
            dialog.dismiss();
            initSpeechRecognizer();
            setStatus(COLOR_STANDBY, "");
        });
        buttons.addView(saveBtn);

        card.addView(buttons);

        // Button "Beenden" (stoppt Service, Mikrofon & App komplett)
        Button exitBtn = new Button(this);
        exitBtn.setText("Beenden");
        exitBtn.setTextColor(Color.parseColor("#FF6B6B"));
        exitBtn.setAllCaps(false);
        exitBtn.setTextSize(14);
        exitBtn.setTypeface(null, Typeface.BOLD);
        GradientDrawable exitBtnBg = new GradientDrawable();
        exitBtnBg.setColor(Color.parseColor("#2A161A"));
        exitBtnBg.setCornerRadius(dp(14));
        exitBtnBg.setStroke(dp(1), Color.parseColor("#5C252E"));
        exitBtn.setBackground(exitBtnBg);
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        eLp.setMargins(0, dp(10), 0, 0);
        exitBtn.setLayoutParams(eLp);
        exitBtn.setOnClickListener(v -> {
            dialog.dismiss();
            handler.removeCallbacks(xboxRefreshTask);
        stopPulse();
            cancelLocalTimer();
            stopService(new Intent(this, GlitchService.class));
            finishAffinity();
        });
        card.addView(exitBtn);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.addView(card);
        dialog.setContentView(scrollView, new FrameLayout.LayoutParams(dp(360), FrameLayout.LayoutParams.WRAP_CONTENT));
        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    scrollView.smoothScrollBy(0, dp(90));
                    return true;
                } else if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                    scrollView.smoothScrollBy(0, -dp(90));
                    return true;
                }
            }
            return false;
        });
        dialog.show();
    }

    private void initSpeechRecognizer() {
        if (speechRecognizer != null) speechRecognizer.destroy();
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

            @Override
            public void onPartialResults(Bundle partialResults) {
                if (isBusy || !isAwake) return;
                ArrayList<String> matches = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (matches != null && !matches.isEmpty()) {
                    String live = matches.get(0);
                    runOnUiThread(() -> statusText.setText(live));
                    resetListenTimeout();
                }
            }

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
                handler.postDelayed(this::restartListening, 400);
            }
        });
    }

    private void handleSpokenText(String spoken) {
        if (isAwake || containsWakeWord(spoken)) {
            String prompt = cleanPrompt(spoken);
            if (prompt.isEmpty()) {
                isAwake = true;
                setStatus(COLOR_LISTENING, "Ich höre...");
                resetListenTimeout();
                restartListening();
                return;
            }
            cancelListenTimeout();
            isBusy = true;
            isAwake = false;
            if (handleLocalCommand(prompt)) return;
            setStatus(COLOR_THINKING, prompt);
            askGemini(prompt);
        } else {
            isAwake = false;
            setStatus(COLOR_STANDBY, "");
        }
    }

    private void addMemory(String role, String text) {
        try {
            JSONObject part = new JSONObject().put("text", text);
            JSONObject entry = new JSONObject()
                    .put("role", role)
                    .put("parts", new JSONArray().put(part));
            chatHistory.put(entry);
            while (chatHistory.length() > MAX_MEMORY_TURNS) {
                chatHistory.remove(0);
            }
        } catch (Exception ignored) {}
    }



    private void startLocalTimer(long durationMs, String label) {
        if (activeTimer != null) activeTimer.cancel();
        runOnUiThread(() -> timerBadge.setVisibility(View.VISIBLE));

        activeTimer = new CountDownTimer(durationMs, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                long totalSec = millisUntilFinished / 1000;
                long min = totalSec / 60;
                long sec = totalSec % 60;
                runOnUiThread(() -> timerBadge.setText(String.format(Locale.GERMAN, "⏱ %02d:%02d", min, sec)));
            }

            @Override
            public void onFinish() {
                runOnUiThread(() -> {
                    timerBadge.setText("");
                    timerBadge.setVisibility(View.GONE);
                    isBusy = true;
                    isAwake = false;
                    speakLocal("Timer", "Dein " + label + "-Timer ist abgelaufen!");
                });
            }
        }.start();
    }

    private void cancelLocalTimer() {
        if (activeTimer != null) {
            activeTimer.cancel();
            activeTimer = null;
        }
        runOnUiThread(() -> {
            timerBadge.setText("");
            timerBadge.setVisibility(View.GONE);
        });
    }

    private boolean handleLocalCommand(String prompt) {
        String lower = prompt.toLowerCase(Locale.GERMAN);

        // Stopp / Ruhe
        if (lower.equals("stopp") || lower.equals("stop") || lower.equals("ruhe") || lower.equals("halt") || lower.equals("still") || lower.equals("abbrechen")) {
            isBusy = false;
            isAwake = false;
            setStatus(COLOR_STANDBY, "");
            return true;
        }


        // Timer stoppen / abbrechen
        if (lower.contains("timer") && (lower.contains("stopp") || lower.contains("stop") || lower.contains("abbrechen") || lower.contains("aus") || lower.contains("löschen"))) {
            cancelLocalTimer();
            speakLocal(prompt, "Timer wurde gestoppt.");
            return true;
        }

        // Timer stellen (z.B. "Timer 5 Minuten" oder "Timer 30 Sekunden")
        if (lower.contains("timer")) {
            Matcher m = Pattern.compile("(\\d+)\\s*(sekund|minut|stund)").matcher(lower);
            if (m.find()) {
                int amount = Integer.parseInt(m.group(1));
                String unit = m.group(2);
                long ms = amount * 60_000L;
                String label = amount + "-Minuten";
                if (unit.startsWith("sekund")) {
                    ms = amount * 1000L;
                    label = amount + "-Sekunden";
                } else if (unit.startsWith("stund")) {
                    ms = amount * 3_600_000L;
                    label = amount + "-Stunden";
                }
                startLocalTimer(ms, label);
                speakLocal(prompt, "Timer auf " + label.replace("-", " ") + " gestellt.");
                return true;
            }
        }

        // Uhrzeit
        if (lower.contains("wie spät") || lower.contains("uhrzeit")) {
            String time = new SimpleDateFormat("HH:mm", Locale.GERMAN).format(new Date());
            speakLocal(prompt, "Es ist " + time + " Uhr.");
            return true;
        }

        // Datum / Tag
        if (lower.contains("welcher tag") || lower.contains("welches datum") || lower.contains("heute für ein tag") || lower.contains("datum")) {
            String date = new SimpleDateFormat("EEEE, d. MMMM", Locale.GERMAN).format(new Date());
            speakLocal(prompt, "Heute ist " + date + ".");
            return true;
        }

        // Akkustand
        if (lower.contains("akku") || lower.contains("batterie")) {
            IntentFilter ifilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent batteryStatus = registerReceiver(null, ifilter);
            int level = batteryStatus != null ? batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) : -1;
            int scale = batteryStatus != null ? batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, -1) : -1;
            int pct = (level >= 0 && scale > 0) ? (int) ((level * 100f) / scale) : -1;
            String msg = pct >= 0 ? "Dein Akku ist bei " + pct + " Prozent." : "Ich konnte den Akkustand nicht lesen.";
            speakLocal(prompt, msg);
            return true;
        }

        return false;
    }

    private void speakLocal(String userPrompt, String reply) {
        runOnUiThread(() -> {
            setStatus(COLOR_SPEAKING, userPrompt + "\n\n" + reply);
            if (tts != null) {
                tts.speak(reply, TextToSpeech.QUEUE_FLUSH, new Bundle(), "glitch_utt");
            } else {
                handler.postDelayed(this::finishSpeaking, 2500);
            }
        });
    }


    private void fetchXboxFriends() {
        android.content.SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        String xboxKey = sp.getString(KEY_XBOX_API, "").trim();
        if (xboxKey.isEmpty()) {
            runOnUiThread(() -> {
                if (xboxFriendsView != null) xboxFriendsView.setText("Xbox: OpenXBL-Key in Einstellungen eintragen");
            });
            return;
        }
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL("https://api.xbl.io/v2/friends");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("X-Authorization", xboxKey);
                conn.setRequestProperty("Accept", "application/json");
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);

                int codeResp = conn.getResponseCode();
                if (codeResp != 200) {
                    runOnUiThread(() -> {
                        if (xboxFriendsView != null) xboxFriendsView.setText("Xbox: Fehler (" + codeResp + ")");
                    });
                    return;
                }

                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();

                JSONObject root = new JSONObject(sb.toString());
                JSONArray people = root.optJSONArray("people");
                if (people == null || people.length() == 0) {
                    runOnUiThread(() -> {
                        if (xboxFriendsView != null) {
                            xboxFriendsView.setText("");
                            xboxFriendsView.setVisibility(View.GONE);
                        }
                        if (clockView != null) clockView.setTextSize(110);
                    });
                    return;
                }

                StringBuilder onlineList = new StringBuilder();
                int onlineCount = 0;

                for (int i = 0; i < people.length(); i++) {
                    JSONObject p = people.getJSONObject(i);
                    String name = p.optString("gamertag", "?");
                    String state = p.optString("presenceState", "Offline");
                    String presenceText = p.optString("presenceText", "");

                    if ("Online".equalsIgnoreCase(state)) {
                        onlineCount++;
                        if (onlineCount <= 4) {
                            onlineList.append("🟢 ").append(name);
                            if (!presenceText.isEmpty() && !"Online".equalsIgnoreCase(presenceText)) {
                                onlineList.append(" — ").append(presenceText);
                            }
                            onlineList.append("
");
                        }
                    }
                }

                final int finalOnline = onlineCount;
                final String finalText = onlineList.toString().trim();
                runOnUiThread(() -> {
                    if (finalOnline > 0) {
                        if (xboxFriendsView != null) {
                            xboxFriendsView.setText(finalText);
                            xboxFriendsView.setVisibility(View.VISIBLE);
                        }
                        if (clockView != null) clockView.setTextSize(80);
                    } else {
                        if (xboxFriendsView != null) {
                            xboxFriendsView.setText("");
                            xboxFriendsView.setVisibility(View.GONE);
                        }
                        if (clockView != null) clockView.setTextSize(110);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (xboxFriendsView != null) { xboxFriendsView.setText(""); xboxFriendsView.setVisibility(View.GONE); }
                    if (clockView != null) clockView.setTextSize(110);
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private void askGemini(String prompt) {
        new Thread(() -> {
            try {
                addMemory("user", prompt);

                JSONObject sysPart = new JSONObject().put("text",
                        getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_SYSTEM_PROMPT, DEFAULT_SYSTEM_PROMPT));
                JSONObject sysInst = new JSONObject().put("parts", new JSONArray().put(sysPart));

                JSONObject body = new JSONObject()
                        .put("system_instruction", sysInst)
                        .put("contents", chatHistory);

                URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-lite-latest:generateContent?key=" + getApiKey());
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.setDoOutput(true);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                BufferedReader reader = new BufferedReader(new InputStreamReader(
                        code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream(),
                        StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
                reader.close();

                if (code >= 200 && code < 300) {
                    String reply = new JSONObject(sb.toString())
                            .getJSONArray("candidates").getJSONObject(0)
                            .getJSONObject("content").getJSONArray("parts")
                            .getJSONObject(0).getString("text").trim();
                    addMemory("model", reply);
                    speak(prompt, reply);
                } else {
                    speak(prompt, "Fehler " + code);
                }
            } catch (Exception e) {
                speak(prompt, "Verbindungsfehler.");
            }
        }).start();
    }


    private void playGeminiTTS(String reply, String voiceName) {
        new Thread(() -> {
            try {
                URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-preview-tts:generateContent?key=" + getApiKey());
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(10000);
                conn.setDoOutput(true);

                JSONObject voiceCfg = new JSONObject().put("voiceName", voiceName);
                JSONObject prebuiltCfg = new JSONObject().put("prebuiltVoiceConfig", voiceCfg);
                JSONObject speechCfg = new JSONObject().put("voiceConfig", prebuiltCfg);
                JSONObject genCfg = new JSONObject()
                        .put("responseModalities", new JSONArray().put("AUDIO"))
                        .put("speechConfig", speechCfg);

                JSONObject part = new JSONObject().put("text", reply);
                JSONObject content = new JSONObject().put("parts", new JSONArray().put(part));
                JSONObject body = new JSONObject()
                        .put("contents", new JSONArray().put(content))
                        .put("generationConfig", genCfg);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                    reader.close();

                    String b64 = new JSONObject(sb.toString())
                            .getJSONArray("candidates").getJSONObject(0)
                            .getJSONObject("content").getJSONArray("parts").getJSONObject(0)
                            .getJSONObject("inlineData").getString("data");

                    byte[] pcm = Base64.decode(b64, Base64.DEFAULT);
                    int sampleRate = 24000;
                    int minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    int bufSize = Math.max(minBuf, pcm.length);

                    if (currentAudioTrack != null) {
                        try { currentAudioTrack.stop(); currentAudioTrack.release(); } catch (Exception ignored) {}
                    }
                    currentAudioTrack = new AudioTrack(
                            AudioManager.STREAM_MUSIC,
                            sampleRate,
                            AudioFormat.CHANNEL_OUT_MONO,
                            AudioFormat.ENCODING_PCM_16BIT,
                            minBuf,
                            AudioTrack.MODE_STREAM
                    );
                    currentAudioTrack.play();
                    currentAudioTrack.write(pcm, 0, pcm.length);

                    long durationMs = (long) ((pcm.length / 2.0 / sampleRate) * 1000) + 250;
                    handler.postDelayed(this::finishSpeaking, durationMs);
                } else {
                    runOnUiThread(() -> {
                        if (tts != null) tts.speak(reply, TextToSpeech.QUEUE_FLUSH, new Bundle(), "glitch_utt");
                        else finishSpeaking();
                    });
                }
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (tts != null) tts.speak(reply, TextToSpeech.QUEUE_FLUSH, new Bundle(), "glitch_utt");
                    else finishSpeaking();
                });
            }
        }).start();
    }

    private void speak(String userPrompt, String reply) {
        runOnUiThread(() -> {
            setStatus(COLOR_SPEAKING, userPrompt + "\n\n" + reply);
            String selectedVoice = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_VOICE, "Puck");
            if (selectedVoice.startsWith("Android-TTS")) {
                if (tts != null) {
                    tts.speak(reply, TextToSpeech.QUEUE_FLUSH, new Bundle(), "glitch_utt");
                } else {
                    handler.postDelayed(this::finishSpeaking, 3000);
                }
            } else {
                playGeminiTTS(reply, selectedVoice);
            }
        });
    }


    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            volUpPressed = true;
            if (volDownPressed) {
                showModernSettingsDialog();
                return true;
            }
        } else if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            volDownPressed = true;
            if (volUpPressed) {
                showModernSettingsDialog();
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            volUpPressed = false;
        } else if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            volDownPressed = false;
        }
        return super.onKeyUp(keyCode, event);
    }


    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(xboxRefreshTask);
        handler.postDelayed(xboxRefreshTask, 1000);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(xboxRefreshTask);
    }

    @Override
    protected void onDestroy() {
        stopService(new Intent(this, GlitchService.class));
        cancelListenTimeout();
        handler.removeCallbacks(xboxRefreshTask);
        stopPulse();
        cancelLocalTimer();
        if (colorAnimator != null) colorAnimator.cancel();
        if (speechRecognizer != null) speechRecognizer.destroy();
        if (tts != null) { tts.stop(); tts.shutdown(); }
        try { unregisterReceiver(serviceReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
