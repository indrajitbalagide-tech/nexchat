package app.agentchat;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * AgentChat — WhatsApp-style chat between an owner and their AI agent.
 * Only three things: messaging, file upload, share. Nothing else.
 */
public class MainActivity extends Activity {

    private static final int PICK_FILE = 42;

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<JSONObject> messages = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private final List<String> rows = new ArrayList<>();

    private EditText serverInput, roomInput, nameInput, msgInput;
    private TextView statusView;
    private ListView listView;
    private SharedPreferences prefs;
    private long sinceId = 0;
    private boolean connected = false;
    private boolean polling = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("agentchat", MODE_PRIVATE);
        setContentView(buildUi());
        serverInput.setText(prefs.getString("server", "http://127.0.0.1:8765"));
        roomInput.setText(prefs.getString("room", ""));
        nameInput.setText(prefs.getString("name", "Owner"));
        if (!roomInput.getText().toString().trim().isEmpty()) connect();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B141A"));

        TextView title = new TextView(this);
        title.setText("AgentChat");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setPadding(dp(16), dp(14), dp(16), dp(2));
        root.addView(title);

        statusView = new TextView(this);
        statusView.setText("Not connected. Server + room code daalo, Connect dabao.");
        statusView.setTextColor(Color.parseColor("#8696A0"));
        statusView.setPadding(dp(16), 0, dp(16), dp(8));
        root.addView(statusView);

        serverInput = field("Relay server (e.g. http://127.0.0.1:8765)");
        roomInput = field("Room code (agent ke saath shared secret)");
        nameInput = field("Your name");
        root.addView(serverInput);
        root.addView(roomInput);
        root.addView(nameInput);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(dp(12), dp(4), dp(12), dp(8));
        Button genBtn = button("Generate code");
        genBtn.setOnClickListener(v -> roomInput.setText(randomCode()));
        Button connectBtn = button("Connect");
        connectBtn.setOnClickListener(v -> connect());
        btnRow.addView(genBtn, new LinearLayout.LayoutParams(0, -2, 1));
        btnRow.addView(connectBtn, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(btnRow);

        listView = new ListView(this);
        listView.setDividerHeight(dp(4));
        listView.setPadding(dp(8), dp(4), dp(8), dp(4));
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, rows) {
            @Override
            public View getView(int pos, View convert, ViewGroup parent) {
                TextView tv = (TextView) super.getView(pos, convert, parent);
                JSONObject m = messages.get(pos);
                boolean mine = m.optString("sender").equals(myName());
                tv.setTextColor(Color.WHITE);
                tv.setTextSize(16);
                tv.setPadding(dp(12), dp(8), dp(12), dp(8));
                tv.setGravity(mine ? Gravity.END : Gravity.START);
                tv.setBackgroundColor(Color.parseColor(mine ? "#005C4B" : "#1F2C34"));
                return tv;
            }
        };
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((p, v, pos, id) -> {
            JSONObject m = messages.get(pos);
            if ("file".equals(m.optString("kind"))) downloadAndShare(m);
        });
        root.addView(listView, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setPadding(dp(8), dp(6), dp(8), dp(10));
        Button attachBtn = button("📎");
        attachBtn.setOnClickListener(v -> pickFile());
        msgInput = field("Message likho...");
        Button sendBtn = button("Send");
        sendBtn.setOnClickListener(v -> sendText());
        inputRow.addView(attachBtn);
        inputRow.addView(msgInput, new LinearLayout.LayoutParams(0, -2, 1));
        inputRow.addView(sendBtn);
        root.addView(inputRow);
        return root;
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(Color.parseColor("#8696A0"));
        e.setTextColor(Color.WHITE);
        e.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(12), dp(2), dp(12), dp(2));
        e.setLayoutParams(lp);
        return e;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(Color.parseColor("#00A884"));
        return b;
    }

    private String randomCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder("room-");
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    private String server() {
        String s = serverInput.getText().toString().trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private String room() {
        return roomInput.getText().toString().trim();
    }

    private String myName() {
        String n = nameInput.getText().toString().trim();
        return n.isEmpty() ? "Owner" : n;
    }

    private void connect() {
        if (room().length() < 4) {
            toast("Room code kam se kam 4 character ka rakho");
            return;
        }
        prefs.edit().putString("server", server()).putString("room", room())
                .putString("name", myName()).apply();
        connected = true;
        sinceId = 0;
        messages.clear();
        rows.clear();
        adapter.notifyDataSetChanged();
        status("Connected: room " + room() + " — agent ko yahi code do");
        startPolling();
    }

    private void startPolling() {
        if (polling) return;
        polling = true;
        io.execute(() -> {
            while (connected) {
                try {
                    String url = server() + "/api/messages?room="
                            + URLEncoder.encode(room(), "UTF-8") + "&since=" + sinceId;
                    JSONObject res = new JSONObject(httpGet(url));
                    JSONArray arr = res.optJSONArray("messages");
                    if (arr != null && arr.length() > 0) {
                        List<JSONObject> fresh = new ArrayList<>();
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject m = arr.getJSONObject(i);
                            sinceId = Math.max(sinceId, m.optLong("id"));
                            fresh.add(m);
                        }
                        ui.post(() -> {
                            for (JSONObject m : fresh) {
                                messages.add(m);
                                rows.add(rowText(m));
                            }
                            adapter.notifyDataSetChanged();
                            listView.setSelection(rows.size() - 1);
                        });
                    }
                    ui.post(() -> status("Connected: room " + room()));
                } catch (Exception e) {
                    ui.post(() -> status("Relay nahi mil raha: " + server()
                            + " (relay chal raha hai?)"));
                }
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException ignored) {
                }
            }
            polling = false;
        });
    }

    private String rowText(JSONObject m) {
        String sender = m.optString("sender");
        if ("file".equals(m.optString("kind"))) {
            long kb = Math.max(1, m.optLong("file_size") / 1024);
            return sender + ": 📎 " + m.optString("file_name") + " (" + kb + " KB)"
                    + "\nTap = download + share";
        }
        return sender + ": " + m.optString("text");
    }

    private void sendText() {
        String text = msgInput.getText().toString().trim();
        if (text.isEmpty() || !connected) {
            if (!connected) toast("Pehle Connect karo");
            return;
        }
        msgInput.setText("");
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject()
                        .put("room", room()).put("sender", myName()).put("text", text);
                httpPostJson(server() + "/api/messages", body.toString());
            } catch (Exception e) {
                ui.post(() -> toast("Send fail: " + e.getMessage()));
            }
        });
    }

    private void pickFile() {
        if (!connected) {
            toast("Pehle Connect karo");
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("*/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(i, PICK_FILE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_FILE || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        String name = queryName(uri);
        toast("Upload ho raha hai: " + name);
        io.execute(() -> {
            try {
                byte[] bytes;
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    bytes = bos.toByteArray();
                }
                String url = server() + "/api/files?room="
                        + URLEncoder.encode(room(), "UTF-8")
                        + "&sender=" + URLEncoder.encode(myName(), "UTF-8")
                        + "&name=" + URLEncoder.encode(name, "UTF-8");
                httpPostBytes(url, bytes);
                ui.post(() -> toast("File bhej diya: " + name));
            } catch (Exception e) {
                ui.post(() -> toast("Upload fail: " + e.getMessage()));
            }
        });
    }

    private String queryName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) {
        }
        return "file";
    }

    private void downloadAndShare(JSONObject m) {
        String fileId = m.optString("file_id");
        String name = m.optString("file_name", "file");
        toast("Download ho raha hai: " + name);
        io.execute(() -> {
            try {
                byte[] bytes = httpGetBytes(server() + "/api/files/" + fileId);
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
                cv.put(MediaStore.Downloads.RELATIVE_PATH, "Download/AgentChat");
                Uri uri = getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    out.write(bytes);
                }
                ui.post(() -> {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("*/*");
                    share.putExtra(Intent.EXTRA_STREAM, uri);
                    share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(share, "Share / open: " + name));
                });
            } catch (Exception e) {
                ui.post(() -> toast("Download fail: " + e.getMessage()));
            }
        });
    }

    // ---- tiny HTTP helpers ----

    private String httpGet(String url) throws Exception {
        return new String(httpGetBytes(url), StandardCharsets.UTF_8);
    }

    private byte[] httpGetBytes(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(30000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    private void httpPostJson(String url, String json) throws Exception {
        httpPostBytes(url, json.getBytes(StandardCharsets.UTF_8),
                "application/json");
    }

    private void httpPostBytes(String url, byte[] bytes) throws Exception {
        httpPostBytes(url, bytes, "application/octet-stream");
    }

    private void httpPostBytes(String url, byte[] bytes, String type) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(10000);
        c.setReadTimeout(60000);
        c.setRequestProperty("Content-Type", type);
        try (OutputStream out = c.getOutputStream()) {
            out.write(bytes);
        }
        int code = c.getResponseCode();
        c.disconnect();
        if (code < 200 || code >= 300) throw new Exception("HTTP " + code);
    }

    private void status(String s) {
        statusView.setText(s);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        connected = false;
        super.onDestroy();
    }
}
