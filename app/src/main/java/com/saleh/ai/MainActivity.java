package com.saleh.ai;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.concurrent.Executor;

public class MainActivity extends AppCompatActivity {
    private static final int REQUEST_AUDIO_PERMISSION = 7401;
    private static final int REQUEST_NOTIFICATION_PERMISSION = 7402;

    private WebView webView;
    private BiometricPrompt biometricPrompt;
    private SpeechRecognizer speechRecognizer;
    private TextToSpeech textToSpeech;
    private boolean textToSpeechReady = false;
    private String pendingAction = "";
    private boolean waitingForAudioPermission = false;
    private boolean waitingForNotificationPermission = false;
    private boolean pageLoaded = false;
    private String pendingLaunchConfirmation = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        getSharedPreferences("saleh_ai", MODE_PRIVATE)
            .edit().putBoolean("assistant_awake", false).apply();

        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setAllowFileAccess(true);
        webView.getSettings().setAllowContentAccess(false);
        webView.getSettings().setDomStorageEnabled(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                pageLoaded = true;
                if (!pendingLaunchConfirmation.isEmpty()) {
                    String action = pendingLaunchConfirmation;
                    pendingLaunchConfirmation = "";
                    requestBiometric(action);
                }
                boolean active = getSharedPreferences("saleh_ai", MODE_PRIVATE)
                    .getBoolean("listener_enabled", false);
                sendVoiceStatus(active ? "شنود دائمی فعال است." : "شنود متوقف است.");
                sendAssistantState(false);
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new SalehAndroidBridge(), "SalehAndroid");

        setupBiometricPrompt();
        initializeTextToSpeech();
        webView.loadUrl("file:///android_asset/index.html");
        handleLaunchIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent == null) return;
        String action = intent.getStringExtra(WakeWordService.EXTRA_CONFIRM_ACTION);
        if ("wake".equals(action) || "sleep".equals(action)) {
            intent.removeExtra(WakeWordService.EXTRA_CONFIRM_ACTION);
            if (pageLoaded) requestBiometric(action);
            else pendingLaunchConfirmation = action;
        }
    }

    private void setupBiometricPrompt() {
        Executor executor = ContextCompat.getMainExecutor(this);
        biometricPrompt = new BiometricPrompt(this, executor,
            new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                    super.onAuthenticationSucceeded(result);
                    String action = pendingAction;
                    pendingAction = "";
                    boolean awake = "wake".equals(action);
                    getSharedPreferences("saleh_ai", MODE_PRIVATE)
                        .edit().putBoolean("assistant_awake", awake).apply();

                    boolean listenerEnabled = getSharedPreferences("saleh_ai", MODE_PRIVATE)
                        .getBoolean("listener_enabled", false);
                    if (listenerEnabled) {
                        Intent serviceIntent = new Intent(MainActivity.this, WakeWordService.class);
                        serviceIntent.setAction(WakeWordService.ACTION_AUTHORIZED);
                        serviceIntent.putExtra(
                            WakeWordService.EXTRA_MODE, awake ? "awake" : "asleep"
                        );
                        startService(serviceIntent);
                    }
                    sendBiometricResult(action, true, "اثر انگشت تأیید شد.");
                }

                @Override
                public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                    super.onAuthenticationError(errorCode, errString);
                    String action = pendingAction;
                    pendingAction = "";
                    sendAuthorizationFailure();
                    sendBiometricResult(action, false, errString.toString());
                }

                @Override
                public void onAuthenticationFailed() {
                    super.onAuthenticationFailed();
                    sendBiometricResult(pendingAction, false, "اثر انگشت شناسایی نشد؛ دوباره تلاش کن.");
                }
            });
    }

    private void requestBiometric(String action) {
        if (!"wake".equals(action) && !"sleep".equals(action)) {
            sendBiometricResult(action, false, "فرمان نامعتبر است.");
            return;
        }

        int authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG;
        if (BiometricManager.from(this).canAuthenticate(authenticators)
                != BiometricManager.BIOMETRIC_SUCCESS) {
            sendBiometricResult(action, false, "اثر انگشت قوی در دستگاه در دسترس یا ثبت‌شده نیست.");
            return;
        }

        pendingAction = action;
        BiometricPrompt.PromptInfo promptInfo = new BiometricPrompt.PromptInfo.Builder()
            .setTitle("تأیید هویت برای SALEH AI")
            .setSubtitle("برای ادامه، اثر انگشت خودت را تأیید کن")
            .setDescription("این برنامه اثر انگشت تو را ذخیره نمی‌کند.")
            .setNegativeButtonText("انصراف")
            .setAllowedAuthenticators(authenticators)
            .build();

        biometricPrompt.authenticate(promptInfo);
    }

    private void sendAuthorizationFailure() {
        boolean listenerEnabled = getSharedPreferences("saleh_ai", MODE_PRIVATE)
            .getBoolean("listener_enabled", false);
        if (listenerEnabled) {
            Intent serviceIntent = new Intent(this, WakeWordService.class);
            serviceIntent.setAction(WakeWordService.ACTION_AUTHORIZED);
            serviceIntent.putExtra(WakeWordService.EXTRA_MODE, "resume");
            startService(serviceIntent);
        }
    }

    private void startWakeListener() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            waitingForAudioPermission = true;
            requestPermissions(
                new String[]{Manifest.permission.RECORD_AUDIO},
                REQUEST_AUDIO_PERMISSION
            );
            return;
        }

        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            waitingForNotificationPermission = true;
            requestPermissions(
                new String[]{Manifest.permission.POST_NOTIFICATIONS},
                REQUEST_NOTIFICATION_PERMISSION
            );
            return;
        }

        Intent serviceIntent = new Intent(this, WakeWordService.class);
        serviceIntent.setAction(WakeWordService.ACTION_START);
        ContextCompat.startForegroundService(this, serviceIntent);
        sendVoiceStatus("شنود آشکار فعال شد؛ دریافت اولیه مدل فارسی ممکن است کمی زمان ببرد.");
    }

    private void stopWakeListener() {
        Intent serviceIntent = new Intent(this, WakeWordService.class);
        serviceIntent.setAction(WakeWordService.ACTION_STOP);
        startService(serviceIntent);
        sendVoiceStatus("شنود متوقف شد.");
    }

    private void startVoiceRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            sendVoiceResult(false, "", "سرویس تشخیص گفتار فارسی در این دستگاه در دسترس نیست.");
            return;
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            waitingForAudioPermission = false;
            requestPermissions(
                new String[]{Manifest.permission.RECORD_AUDIO},
                REQUEST_AUDIO_PERMISSION
            );
            return;
        }

        beginVoiceRecognition();
    }

    private void beginVoiceRecognition() {
        releaseSpeechRecognizer();

        try {
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this);
            speechRecognizer.setRecognitionListener(new RecognitionListener() {
                @Override
                public void onReadyForSpeech(Bundle params) {
                    sendVoiceStatus("در حال گوش‌دادن؛ فرمانت را بگو...");
                }

                @Override
                public void onBeginningOfSpeech() {
                    sendVoiceStatus("صدایت دریافت شد...");
                }

                @Override public void onRmsChanged(float rmsdB) { }
                @Override public void onBufferReceived(byte[] buffer) { }

                @Override
                public void onEndOfSpeech() {
                    sendVoiceStatus("در حال تشخیص گفتار...");
                }

                @Override
                public void onError(int error) {
                    releaseSpeechRecognizer();
                    sendVoiceResult(false, "", voiceErrorMessage(error));
                }

                @Override
                public void onResults(Bundle results) {
                    ArrayList<String> matches = results == null
                        ? null
                        : results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String spokenText = (matches == null || matches.isEmpty())
                        ? "" : matches.get(0);
                    releaseSpeechRecognizer();

                    if (spokenText.trim().isEmpty()) {
                        sendVoiceResult(false, "", "گفتاری تشخیص داده نشد؛ دوباره تلاش کن.");
                    } else {
                        sendVoiceResult(true, spokenText, "گفتار دریافت شد.");
                    }
                }

                @Override public void onPartialResults(Bundle partialResults) { }
                @Override public void onEvent(int eventType, Bundle params) { }
            });

            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR");
            intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false);
            speechRecognizer.startListening(intent);
        } catch (Exception exception) {
            releaseSpeechRecognizer();
            sendVoiceResult(false, "", "شروع تشخیص گفتار ممکن نشد. سرویس گفتار دستگاه را بررسی کن.");
        }
    }

    private String voiceErrorMessage(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_AUDIO:
                return "خطا در دریافت صدا از میکروفون.";
            case SpeechRecognizer.ERROR_CLIENT:
                return "درخواست تشخیص گفتار متوقف شد.";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "مجوز میکروفون داده نشده است.";
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                return "ارتباط شبکه برای تشخیص گفتار برقرار نشد.";
            case SpeechRecognizer.ERROR_NO_MATCH:
                return "گفتار واضحی تشخیص داده نشد؛ دوباره بگو.";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "سرویس تشخیص گفتار مشغول است؛ چند لحظه بعد تلاش کن.";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "صدایی دریافت نشد؛ برای تلاش دوباره دکمه میکروفون را بزن.";
            default:
                return "تشخیص گفتار با خطا روبه‌رو شد؛ دوباره تلاش کن.";
        }
    }

    private void releaseSpeechRecognizer() {
        if (speechRecognizer != null) {
            try {
                speechRecognizer.cancel();
                speechRecognizer.destroy();
            } catch (Exception ignored) { }
            speechRecognizer = null;
        }
    }

    private void sendBiometricResult(String action, boolean success, String message) {
        if (webView == null) return;
        String safeAction = JSONObject.quote(action == null ? "" : action);
        String safeMessage = JSONObject.quote(message == null ? "" : message);
        String script = "window.onBiometricResult && window.onBiometricResult("
            + safeAction + "," + success + "," + safeMessage + ");";
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(script, null);
        });
    }

    private void sendVoiceStatus(String message) {
        if (webView == null) return;
        String safeMessage = JSONObject.quote(message == null ? "" : message);
        String script = "window.onVoiceStatus && window.onVoiceStatus(" + safeMessage + ");";
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(script, null);
        });
    }

    private void sendAssistantState(boolean awake) {
        if (webView == null) return;
        String script = "window.onAssistantState && window.onAssistantState(" + awake + ");";
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(script, null);
        });
    }

    private void sendVoiceResult(boolean success, String spokenText, String message) {
        if (webView == null) return;
        String safeText = JSONObject.quote(spokenText == null ? "" : spokenText);
        String safeMessage = JSONObject.quote(message == null ? "" : message);
        String script = "window.onVoiceResult && window.onVoiceResult("
            + success + "," + safeText + "," + safeMessage + ");";
        runOnUiThread(() -> {
            if (webView != null) webView.evaluateJavascript(script, null);
        });
    }


    private void initializeTextToSpeech() {
        textToSpeech = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS && textToSpeech != null) {
                int languageStatus = textToSpeech.setLanguage(new java.util.Locale("fa", "IR"));
                textToSpeechReady = languageStatus != TextToSpeech.LANG_MISSING_DATA
                    && languageStatus != TextToSpeech.LANG_NOT_SUPPORTED;
            } else {
                textToSpeechReady = false;
            }
        });
    }

    private void speakAssistantResponse(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String safeText = text.trim();
        if (safeText.length() > 2500) safeText = safeText.substring(0, 2500);
        final String responseText = safeText;
        runOnUiThread(() -> {
            if (textToSpeechReady && textToSpeech != null) {
                textToSpeech.stop();
                textToSpeech.speak(responseText, TextToSpeech.QUEUE_FLUSH, null, "saleh-ai-answer");
            } else {
                sendVoiceStatus("موتور گفتار فارسی در دستگاه آماده نیست؛ پاسخ به‌صورت متنی نمایش داده شد.");
            }
        });
    }

    private void stopAssistantSpeech() {
        if (textToSpeech != null) {
            textToSpeech.stop();
        }
    }

    private class SalehAndroidBridge {
        @JavascriptInterface
        public void requestBiometric(String action) {
            runOnUiThread(() -> MainActivity.this.requestBiometric(action));
        }

        @JavascriptInterface
        public void speakText(String text) {
            runOnUiThread(() -> MainActivity.this.speakAssistantResponse(text));
        }

        @JavascriptInterface
        public void stopSpeaking() {
            runOnUiThread(() -> MainActivity.this.stopAssistantSpeech());
        }

        @JavascriptInterface
        public void startVoiceRecognition() {
            runOnUiThread(() -> MainActivity.this.startVoiceRecognition());
        }

        @JavascriptInterface
        public void startWakeListener() {
            runOnUiThread(() -> MainActivity.this.startWakeListener());
        }

        @JavascriptInterface
        public void stopWakeListener() {
            runOnUiThread(() -> MainActivity.this.stopWakeListener());
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQUEST_AUDIO_PERMISSION) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (waitingForAudioPermission) {
                    waitingForAudioPermission = false;
                    startWakeListener();
                } else {
                    beginVoiceRecognition();
                }
            } else {
                waitingForAudioPermission = false;
                sendVoiceResult(false, "", "مجوز میکروفون داده نشد.");
            }
        } else if (requestCode == REQUEST_NOTIFICATION_PERMISSION) {
            waitingForNotificationPermission = false;
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startWakeListener();
            } else {
                sendVoiceStatus("برای اعلان دائمی، مجوز اعلان لازم است؛ شنود شروع نشد.");
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null && pageLoaded) {
            boolean active = getSharedPreferences("saleh_ai", MODE_PRIVATE)
                .getBoolean("listener_enabled", false);
            sendVoiceStatus(active ? "شنود دائمی فعال است." : "شنود متوقف است.");
        }
    }

    @Override
    protected void onDestroy() {
        releaseSpeechRecognizer();
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
            textToSpeech = null;
        }
        if (webView != null) {
            webView.removeJavascriptInterface("SalehAndroid");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
