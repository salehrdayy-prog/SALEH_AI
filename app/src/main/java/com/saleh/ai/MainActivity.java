package com.saleh.ai;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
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
import java.util.Locale;
import java.util.concurrent.Executor;

public class MainActivity extends AppCompatActivity {
    private static final int REQUEST_AUDIO_PERMISSION = 7401;

    private WebView webView;
    private BiometricPrompt biometricPrompt;
    private SpeechRecognizer speechRecognizer;
    private String pendingAction = "";
    private boolean waitingForAudioPermission = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        webView.getSettings().setJavaScriptEnabled(true);
        webView.getSettings().setAllowFileAccess(true);
        webView.getSettings().setAllowContentAccess(false);
        webView.getSettings().setDomStorageEnabled(false);
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new SalehAndroidBridge(), "SalehAndroid");

        setupBiometricPrompt();
        webView.loadUrl("file:///android_asset/index.html");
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
                    sendBiometricResult(action, true, "احراز هویت با موفقیت انجام شد.");
                }

                @Override
                public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                    super.onAuthenticationError(errorCode, errString);
                    String action = pendingAction;
                    pendingAction = "";
                    sendBiometricResult(action, false, errString.toString());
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

    private void startVoiceRecognition() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            sendVoiceResult(false, "", "سرویس تشخیص گفتار فارسی در این دستگاه در دسترس نیست.");
            return;
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            waitingForAudioPermission = true;
            sendVoiceStatus("برای استفاده از فرمان صوتی، اجازه میکروفون لازم است.");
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

                @Override
                public void onRmsChanged(float rmsdB) { }

                @Override
                public void onBufferReceived(byte[] buffer) { }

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
                        ? ""
                        : matches.get(0);

                    releaseSpeechRecognizer();

                    if (spokenText.trim().isEmpty()) {
                        sendVoiceResult(false, "", "گفتاری تشخیص داده نشد؛ دوباره تلاش کن.");
                    } else {
                        sendVoiceResult(true, spokenText, "گفتار دریافت شد.");
                    }
                }

                @Override
                public void onPartialResults(Bundle partialResults) { }

                @Override
                public void onEvent(int eventType, Bundle params) { }
            });

            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR");
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR");
            intent.putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false);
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
            } catch (Exception ignored) {
                // The recognizer may already have released its resources.
            }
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

    private class SalehAndroidBridge {
        @JavascriptInterface
        public void requestBiometric(String action) {
            runOnUiThread(() -> MainActivity.this.requestBiometric(action));
        }

        @JavascriptInterface
        public void startVoiceRecognition() {
            runOnUiThread(() -> MainActivity.this.startVoiceRecognition());
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQUEST_AUDIO_PERMISSION && waitingForAudioPermission) {
            waitingForAudioPermission = false;

            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                beginVoiceRecognition();
            } else {
                sendVoiceResult(false, "", "مجوز میکروفون داده نشد؛ فرمان صوتی فعال نشد.");
            }
        }
    }

    @Override
    protected void onDestroy() {
        releaseSpeechRecognizer();

        if (webView != null) {
            webView.removeJavascriptInterface("SalehAndroid");
            webView.destroy();
            webView = null;
        }

        super.onDestroy();
    }
}
