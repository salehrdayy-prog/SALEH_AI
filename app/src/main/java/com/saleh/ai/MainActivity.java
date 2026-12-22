package com.saleh.ai;

import android.os.Bundle;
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

import java.util.concurrent.Executor;

public class MainActivity extends AppCompatActivity {
    private WebView webView;
    private BiometricPrompt biometricPrompt;
    private String pendingAction = "";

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
                    sendResult(action, true, "احراز هویت با موفقیت انجام شد.");
                }

                @Override
                public void onAuthenticationFailed() {
                    super.onAuthenticationFailed();
                    sendResult(pendingAction, false, "اثر انگشت شناسایی نشد؛ دوباره تلاش کن.");
                }

                @Override
                public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                    super.onAuthenticationError(errorCode, errString);
                    String action = pendingAction;
                    pendingAction = "";
                    sendResult(action, false, errString.toString());
                }
            });
    }

    private void requestBiometric(String action) {
        if (!"wake".equals(action) && !"sleep".equals(action)) {
            sendResult(action, false, "فرمان نامعتبر است.");
            return;
        }
        int authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG;
        if (BiometricManager.from(this).canAuthenticate(authenticators)
                != BiometricManager.BIOMETRIC_SUCCESS) {
            sendResult(action, false, "اثر انگشت قوی در دستگاه در دسترس یا ثبت‌شده نیست.");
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

    private void sendResult(String action, boolean success, String message) {
        if (webView == null) return;
        String safeAction = JSONObject.quote(action == null ? "" : action);
        String safeMessage = JSONObject.quote(message == null ? "" : message);
        String script = "window.onBiometricResult && window.onBiometricResult("
                + safeAction + "," + success + "," + safeMessage + ");";
        runOnUiThread(() -> webView.evaluateJavascript(script, null));
    }

    private class SalehAndroidBridge {
        @JavascriptInterface
        public void requestBiometric(String action) {
            runOnUiThread(() -> MainActivity.this.requestBiometric(action));
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.removeJavascriptInterface("SalehAndroid");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
