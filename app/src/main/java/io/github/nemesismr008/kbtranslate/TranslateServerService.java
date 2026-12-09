package io.github.nemesismr008.kbtranslate;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.IBinder;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class TranslateServerService extends Service {

    public static final int PORT = 47821;
    private static final String CHANNEL_ID = "kb_offline_translate_ch";
    private static final ConcurrentHashMap<String, Translator> CACHE = new ConcurrentHashMap<>();

    private volatile boolean running = false;
    private ServerSocket serverSocket;
    private final ExecutorService pool = Executors.newCachedThreadPool();

    @Override
    public void onCreate() {
        super.onCreate();
        startServer();
        try {
            startForegroundNotification();
        } catch (Throwable ignored) {
        }
    }

    private void startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, "Offline Translate Service", NotificationManager.IMPORTANCE_MIN);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification notif = nb.setContentTitle("KB Offline Translate")
                .setContentText("Offline translation engine ready")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .setOngoing(true)
                .build();
        startForeground(1001, notif);
    }

    private void startServer() {
        if (running) return;
        running = true;
        pool.execute(() -> {
            try {
                serverSocket = new ServerSocket();
                serverSocket.setReuseAddress(true);
                serverSocket.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 16);
                while (running) {
                    Socket client = serverSocket.accept();
                    pool.execute(() -> handleClient(client));
                }
            } catch (Exception ignored) {
            }
        });
    }

    private void handleClient(Socket s) {
        try (Socket socket = s;
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             OutputStream out = socket.getOutputStream()) {

            String line = in.readLine();
            if (line == null || line.trim().isEmpty()) return;

            JSONObject req = new JSONObject(line);
            String action = req.optString("action", "translate");
            SharedPreferences prefs = getSharedPreferences(TranslateProvider.PREFS_NAME, MODE_PRIVATE);
            JSONObject resp = new JSONObject();

            if ("getConfig".equals(action)) {
                resp.put("source", prefs.getString(TranslateProvider.KEY_SOURCE, TranslateLanguage.BENGALI));
                resp.put("target", prefs.getString(TranslateProvider.KEY_TARGET, TranslateLanguage.ENGLISH));
                org.json.JSONArray arr = new org.json.JSONArray();
                try {
                    java.util.Set<com.google.mlkit.nl.translate.TranslateRemoteModel> models = Tasks.await(
                            com.google.mlkit.common.model.RemoteModelManager.getInstance()
                                    .getDownloadedModels(com.google.mlkit.nl.translate.TranslateRemoteModel.class),
                            4, TimeUnit.SECONDS);
                    for (com.google.mlkit.nl.translate.TranslateRemoteModel m : models) {
                        arr.put(m.getLanguage());
                    }
                } catch (Exception ignored) {}
                resp.put("downloaded", arr);
            } else if ("setConfig".equals(action)) {
                String src = req.optString("source", "");
                String tgt = req.optString("target", "");
                SharedPreferences.Editor ed = prefs.edit();
                if (!src.isEmpty()) ed.putString(TranslateProvider.KEY_SOURCE, src);
                if (!tgt.isEmpty()) ed.putString(TranslateProvider.KEY_TARGET, tgt);
                ed.apply();
                resp.put("source", prefs.getString(TranslateProvider.KEY_SOURCE, TranslateLanguage.BENGALI));
                resp.put("target", prefs.getString(TranslateProvider.KEY_TARGET, TranslateLanguage.ENGLISH));
            } else if ("swap".equals(action)) {
                String src = prefs.getString(TranslateProvider.KEY_SOURCE, TranslateLanguage.BENGALI);
                String tgt = prefs.getString(TranslateProvider.KEY_TARGET, TranslateLanguage.ENGLISH);
                prefs.edit().putString(TranslateProvider.KEY_SOURCE, tgt).putString(TranslateProvider.KEY_TARGET, src).apply();
                resp.put("source", tgt);
                resp.put("target", src);
            } else if ("translate".equals(action)) {
                String text = req.optString("text", "");
                String src = req.optString("source", prefs.getString(TranslateProvider.KEY_SOURCE, TranslateLanguage.BENGALI));
                String tgt = req.optString("target", prefs.getString(TranslateProvider.KEY_TARGET, TranslateLanguage.ENGLISH));
                if (text.trim().isEmpty()) {
                    resp.put("error", "No text");
                } else {
                    try {
                        String key = src + "->" + tgt;
                        Translator tr = CACHE.get(key);
                        if (tr == null) {
                            tr = Translation.getClient(new TranslatorOptions.Builder()
                                    .setSourceLanguage(src)
                                    .setTargetLanguage(tgt)
                                    .build());
                            CACHE.put(key, tr);
                        }
                        String translated = Tasks.await(tr.translate(text), 15, TimeUnit.SECONDS);
                        resp.put("translated", translated);
                    } catch (Exception e) {
                        String msg = e.getCause() != null ? e.getCause().getMessage() : e.getMessage();
                        resp.put("error", "Model missing or error (" + src + "->" + tgt + "): " + msg);
                    }
                }
            }

            byte[] bytes = (resp.toString() + "\n").getBytes(StandardCharsets.UTF_8);
            out.write(bytes);
            out.flush();
        } catch (Exception ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
