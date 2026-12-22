package com.saleh.ai;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import org.vosk.android.RecognitionListener;
import org.vosk.android.SpeechService;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class WakeWordService extends Service implements RecognitionListener {
    public static final String ACTION_START = "com.saleh.ai.action.START_WAKE_LISTENER";
    public static final String ACTION_STOP = "com.saleh.ai.action.STOP_WAKE_LISTENER";
    public static final String ACTION_AUTHORIZED = "com.saleh.ai.action.AUTHORIZED";
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_CONFIRM_ACTION = "confirm_action";

    private static final String CHANNEL_ID = "saleh_wake_listener";
    private static final int NOTIFICATION_ID = 7201;
    private static final String MODEL_URL =
        "https://alphacephei.com/vosk/models/vosk-model-small-fa-0.42.zip";
    private static final String MODEL_FOLDER = "vosk-model-small-fa-0.42";

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean stopping = false;
    private volatile boolean confirmationPending = false;
    private Model model;
    private Recognizer recognizer;
    private SpeechService speechService;
    private NotificationManager notificationManager;

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();

        if (ACTION_STOP.equals(action)) {
            getSharedPreferences("saleh_ai", MODE_PRIVATE)
                .edit().putBoolean("listener_enabled", false).apply();
            stopListener();
            return START_NOT_STICKY;
        }

        if (ACTION_AUTHORIZED.equals(action)) {
            String mode = intent.getStringExtra(EXTRA_MODE);
            SharedPreferences prefs = getSharedPreferences("saleh_ai", MODE_PRIVATE);
            if (!"resume".equals(mode)) {
                prefs.edit().putBoolean("assistant_awake", "awake".equals(mode)).apply();
            }
            confirmationPending = false;
            worker.execute(this::startRecognition);
            return START_NOT_STICKY;
        }

        if (ACTION_START.equals(action)) {
            stopping = false;
            getSharedPreferences("saleh_ai", MODE_PRIVATE)
                .edit().putBoolean("listener_enabled", true).apply();
            try {
                Notification notification = buildNotification(
                    "SALEH AI آماده‌سازی شنود فارسی",
                    "میکروفون فقط برای تشخیص عبارت‌های مجاز استفاده می‌شود.",
                    null
                );
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    ServiceCompat.startForeground(
                        this, NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    );
                } else {
                    startForeground(NOTIFICATION_ID, notification);
                }
            } catch (SecurityException exception) {
                stopSelf();
                return START_NOT_STICKY;
            }
            worker.execute(this::prepareModelAndListen);
        }

        return START_NOT_STICKY;
    }

    private void prepareModelAndListen() {
        try {
            File modelDirectory = new File(getFilesDir(), MODEL_FOLDER);
            File marker = new File(modelDirectory, "am/final.mdl");

            if (!marker.isFile()) {
                downloadAndExtractModel(modelDirectory);
            }

            if (stopping) return;
            model = new Model(modelDirectory.getAbsolutePath());
            updateNotification(
                "SALEH AI در حال شنود است",
                "تشخیص آفلاین فارسی فعال است؛ برای توقف از اعلان استفاده کن.",
                null
            );
            startRecognition();
        } catch (Exception exception) {
            updateNotification(
                "راه‌اندازی شنود ناموفق بود",
                "مدل فارسی دریافت یا بارگذاری نشد. برنامه را باز و دوباره تلاش کن.",
                null
            );
        }
    }

    private void downloadAndExtractModel(File destination) throws Exception {
        File zipFile = new File(getFilesDir(), "vosk-fa-model.zip");
        HttpURLConnection connection = (HttpURLConnection) new URL(MODEL_URL).openConnection();
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(60000);
        connection.setInstanceFollowRedirects(true);
        connection.connect();

        int response = connection.getResponseCode();
        if (response < 200 || response >= 300) {
            connection.disconnect();
            throw new IllegalStateException("Model download failed: " + response);
        }

        try (InputStream input = new BufferedInputStream(connection.getInputStream());
             FileOutputStream output = new FileOutputStream(zipFile)) {
            byte[] buffer = new byte[8192];
            int count;
            while (!stopping && (count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }
        } finally {
            connection.disconnect();
        }

        if (stopping) return;

        File parent = getFilesDir();
        String canonicalParent = parent.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(
                new java.io.FileInputStream(zipFile)))) {
            ZipEntry entry;
            while (!stopping && (entry = zip.getNextEntry()) != null) {
                File outputFile = new File(parent, entry.getName());
                String canonicalOutput = outputFile.getCanonicalPath();
                if (!canonicalOutput.startsWith(canonicalParent)) {
                    throw new SecurityException("Invalid model archive path");
                }
                if (entry.isDirectory()) {
                    if (!outputFile.isDirectory() && !outputFile.mkdirs()) {
                        throw new IllegalStateException("Cannot create model directory");
                    }
                } else {
                    File directory = outputFile.getParentFile();
                    if (directory != null && !directory.isDirectory() && !directory.mkdirs()) {
                        throw new IllegalStateException("Cannot create model folder");
                    }
                    try (FileOutputStream output = new FileOutputStream(outputFile)) {
                        byte[] buffer = new byte[8192];
                        int count;
                        while ((count = zip.read(buffer)) != -1) {
                            output.write(buffer, 0, count);
                        }
                    }
                }
                zip.closeEntry();
            }
        }
        zipFile.delete();
    }

    private synchronized void startRecognition() {
        if (stopping || confirmationPending || model == null) return;
        releaseRecognizer();
        try {
            String grammar =
                "[\"صالح بیدار شو\",\"صالح بیدار\",\"صالح بخواب\",\"[unk]\"]";
            recognizer = new Recognizer(model, 16000.0f, grammar);
            speechService = new SpeechService(recognizer, 16000.0f);
            speechService.startListening(this);
            updateNotification(
                "SALEH AI در حال شنود است",
                "عبارت بیدارباش یا خواب را بگو؛ برای توقف اعلان را باز کن.",
                null
            );
        } catch (Exception exception) {
            releaseRecognizer();
            updateNotification(
                "تشخیص گفتار متوقف شد",
                "موتور فارسی شروع نشد. برنامه را باز و دوباره تلاش کن.",
                null
            );
        }
    }

    private void inspectHypothesis(String hypothesis) {
        if (stopping || confirmationPending || hypothesis == null) return;
        try {
            JSONObject json = new JSONObject(hypothesis);
            String text = json.optString("partial", json.optString("text", ""));
            String normalized = normalize(text);

            if (!normalized.contains("صالح")) return;

            boolean awake = getSharedPreferences("saleh_ai", MODE_PRIVATE)
                .getBoolean("assistant_awake", false);
            String command = null;
            if (!awake && normalized.contains("بیدار")) command = "wake";
            else if (awake && (normalized.contains("بخواب") || normalized.contains("خواب"))) {
                command = "sleep";
            }

            if (command != null) requestConfirmation(command);
        } catch (Exception ignored) {
            // Ignore incomplete recognition fragments.
        }
    }

    private String normalize(String value) {
        return value.replace('ي', 'ی')
            .replace('ى', 'ی')
            .replace('ك', 'ک')
            .toLowerCase(Locale.ROOT)
            .trim();
    }

    private synchronized void requestConfirmation(String command) {
        if (confirmationPending || stopping) return;
        confirmationPending = true;
        if (speechService != null) {
            speechService.stop();
            speechService.shutdown();
            speechService = null;
        }
        if (recognizer != null) {
            recognizer.close();
            recognizer = null;
        }

        String title = "عبارت بیدارباش تشخیص داده شد";
        String body = "برای " + ("wake".equals(command) ? "بیدارکردن" : "خواباندن")
            + " دستیار، اعلان را لمس و اثر انگشت را تأیید کن.";
        updateNotification(title, body, command);
    }

    private Notification buildNotification(String title, String body, @Nullable String command) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (command != null) openIntent.putExtra(EXTRA_CONFIRM_ACTION, command);

        PendingIntent contentIntent = PendingIntent.getActivity(
            this, 7202, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent stopIntent = new Intent(this, WakeWordService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPendingIntent = PendingIntent.getService(
            this, 7203, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "توقف شنود", stopPendingIntent)
            .build();
    }

    private void updateNotification(String title, String body, @Nullable String command) {
        if (notificationManager != null) {
            notificationManager.notify(NOTIFICATION_ID, buildNotification(title, body, command));
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "شنود آشکار SALEH AI", NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("اعلان دائمی برای سرویس تشخیص عبارت بیدارباش");
            notificationManager.createNotificationChannel(channel);
        }
    }

    private synchronized void releaseRecognizer() {
        if (speechService != null) {
            try {
                speechService.stop();
                speechService.shutdown();
            } catch (Exception ignored) { }
            speechService = null;
        }
        if (recognizer != null) {
            try { recognizer.close(); } catch (Exception ignored) { }
            recognizer = null;
        }
    }

    private void stopListener() {
        stopping = true;
        releaseRecognizer();
        if (model != null) {
            try { model.close(); } catch (Exception ignored) { }
            model = null;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onResult(String hypothesis) {
        inspectHypothesis(hypothesis);
    }

    @Override
    public void onPartialResult(String hypothesis) {
        inspectHypothesis(hypothesis);
    }

    @Override
    public void onFinalResult(String hypothesis) {
        inspectHypothesis(hypothesis);
    }

    @Override
    public void onError(Exception exception) {
        updateNotification(
            "خطای تشخیص گفتار",
            "شنود متوقف شد. برنامه را باز و دوباره فعال کن.",
            null
        );
    }

    @Override
    public void onTimeout() {
        if (!stopping && !confirmationPending) worker.execute(this::startRecognition);
    }

    @Override
    public void onDestroy() {
        stopping = true;
        releaseRecognizer();
        if (model != null) {
            try { model.close(); } catch (Exception ignored) { }
            model = null;
        }
        worker.shutdownNow();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
