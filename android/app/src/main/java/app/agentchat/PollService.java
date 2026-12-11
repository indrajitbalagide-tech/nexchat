package app.agentchat;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Background poller: checks saved chats and posts a phone notification
 * when an agent sends a message while the app is not in front.
 */
public class PollService extends Service {

    static final String CHANNEL = "nexchat_messages";
    static volatile boolean appForeground = false;
    static volatile String openRoom = "";

    private volatile boolean running = true;
    private Thread thread;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                CHANNEL, "Messages", NotificationManager.IMPORTANCE_HIGH));
        // Android requires a foreground-service notification; keep it silent
        // and minimal so only real message notifications alert the owner.
        NotificationChannel bg = new NotificationChannel(
                "nexchat_background", "Background service",
                NotificationManager.IMPORTANCE_MIN);
        bg.setShowBadge(false);
        bg.setSound(null, null);
        nm.createNotificationChannel(bg);
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        startForeground(1, new Notification.Builder(this, "nexchat_background")
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle("NexChat")
                .setContentIntent(pi)
                .setOngoing(true)
                .build());
        thread = new Thread(this::loop);
        thread.start();
    }

    private Notification buildNotification(String title, String text) {
        return buildNotification(title, text, "");
    }

    private Notification buildNotification(String title, String text, String room) {
        Intent open = new Intent(this, MainActivity.class);
        open.putExtra("open_room", room);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
    }

    private void loop() {
        SharedPreferences prefs = getSharedPreferences("agentchat", MODE_PRIVATE);
        while (running) {
            try {
                String myName = prefs.getString("name", "Owner");
                JSONArray chats = new JSONArray(prefs.getString("chats", "[]"));
                for (int i = 0; i < chats.length(); i++) {
                    JSONObject chat = chats.getJSONObject(i);
                    String code = chat.optString("code");
                    long since = prefs.getLong("seen_" + code, 0);
                    String url = MainActivity.DEFAULT_SERVER + "/api/messages?room="
                            + URLEncoder.encode(code, "UTF-8") + "&since=" + since;
                    JSONObject res = new JSONObject(httpGet(url));
                    JSONArray arr = res.optJSONArray("messages");
                    if (arr == null) continue;
                    for (int j = 0; j < arr.length(); j++) {
                        JSONObject m = arr.getJSONObject(j);
                        long id = m.optLong("id");
                        if (id > since) {
                            prefs.edit().putLong("seen_" + code, id).apply();
                            since = id;
                        }
                        String sender = m.optString("sender");
                        prefs.edit()
                                .putString("last_" + code,
                                        "file".equals(m.optString("kind"))
                                                ? "📎 " + m.optString("file_name")
                                                : m.optString("text"))
                                .putString("lastsender_" + code, sender)
                                .putLong("lastts_" + code, (long) m.optDouble("ts"))
                                .apply();
                        if (!sender.equals(myName)) {
                            prefs.edit().putString("agentname_" + code, sender).apply();
                        }
                        if (!sender.equals(myName)
                                && !"system".equals(m.optString("kind"))
                                && !(appForeground && code.equals(openRoom))) {
                            prefs.edit().putInt("unread_" + code,
                                    prefs.getInt("unread_" + code, 0) + 1).apply();
                            String body = "file".equals(m.optString("kind"))
                                    ? "📎 " + m.optString("file_name")
                                    : m.optString("text");
                            NotificationManager nm =
                                    getSystemService(NotificationManager.class);
                            nm.notify((code + id).hashCode(),
                                    buildNotification(sender, body, code));
                        }
                    }
                }
            } catch (Exception e) {
                Log.d("NexChat", "poll: " + e.getMessage());
            }
            try {
                Thread.sleep(10000);
            } catch (InterruptedException ignored) {
            }
        }
    }

    private String httpGet(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toString(StandardCharsets.UTF_8.name());
        } finally {
            c.disconnect();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (thread == null || !thread.isAlive()) {
            running = true;
            thread = new Thread(this::loop);
            thread.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
