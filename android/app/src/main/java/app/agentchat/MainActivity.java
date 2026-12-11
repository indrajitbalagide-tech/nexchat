package app.agentchat;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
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
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * AgentChat — chat between an owner and their AI agent.
 * Only three things: messaging, file upload, share. Nothing else.
 * One-time pairing code, no login anywhere.
 */
public class MainActivity extends Activity {

    private static final int PICK_FILE = 42;
    private static final String DEFAULT_SERVER = "https://agentchat-relay.vercel.app";

    // WhatsApp-style dark palette (own implementation)
    private static final int BG = Color.parseColor("#0B141A");
    private static final int HEADER = Color.parseColor("#1F2C34");
    private static final int BUBBLE_IN = Color.parseColor("#1F2C34");
    private static final int BUBBLE_OUT = Color.parseColor("#005C4B");
    private static final int GREEN = Color.parseColor("#00A884");
    private static final int TEXT = Color.parseColor("#E9EDEF");
    private static final int MUTED = Color.parseColor("#8696A0");
    private static final int TICK = Color.parseColor("#53BDEB");
    private static final int NOTICE_BG = Color.parseColor("#182229");
    private static final int NOTICE_TEXT = Color.parseColor("#FFD279");

    private final ExecutorService io = Executors.newCachedThreadPool();
    private final ExecutorService pollIo = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<JSONObject> messages = new ArrayList<>();

    private LinearLayout connectView, chatView;
    private EditText roomInput, nameInput, msgInput;
    private TextView agentNameView, agentStatusView, avatarView, sendBtn;
    private ListView listView;
    private BaseAdapter adapter;
    private SharedPreferences prefs;
    private long sinceId = 0;
    private boolean connected = false;
    private boolean polling = false;
    private String agentName = "Agent";
    private final java.util.LinkedHashSet<String> participants =
            new java.util.LinkedHashSet<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("agentchat", MODE_PRIVATE);
        getWindow().setStatusBarColor(HEADER);
        setContentView(buildUi());
        roomInput.setText(prefs.getString("room", ""));
        nameInput.setText(prefs.getString("name", "Owner"));
        if (!roomInput.getText().toString().trim().isEmpty()) connect();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp((int) radiusDp));
        return g;
    }

    private GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    private GradientDrawable gradient(int c1, int c2, float radiusDp) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        g.setCornerRadius(dp((int) radiusDp));
        return g;
    }

    private GradientDrawable bubbleShape(int color, boolean mine) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        float r = dp(10), tail = dp(2);
        if (mine) {
            g.setCornerRadii(new float[]{r, r, tail, tail, r, r, r, r});
        } else {
            g.setCornerRadii(new float[]{tail, tail, r, r, r, r, r, r});
        }
        return g;
    }

    private BitmapDrawable chatPattern() {
        int size = dp(120);
        Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(BG);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.parseColor("#122028"));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        c.drawCircle(dp(20), dp(24), dp(9), paint);
        c.drawCircle(dp(88), dp(70), dp(13), paint);
        c.drawCircle(dp(52), dp(104), dp(6), paint);
        c.drawLine(dp(70), dp(14), dp(82), dp(26), paint);
        c.drawLine(dp(82), dp(14), dp(70), dp(26), paint);
        c.drawRect(dp(14), dp(78), dp(30), dp(94), paint);
        BitmapDrawable d = new BitmapDrawable(getResources(), bmp);
        d.setTileModeXY(android.graphics.Shader.TileMode.REPEAT,
                android.graphics.Shader.TileMode.REPEAT);
        return d;
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private View buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        connectView = buildConnectView();
        chatView = buildChatView();
        chatView.setVisibility(View.GONE);
        root.addView(connectView);
        root.addView(chatView);
        return root;
    }

    // ---------- connect screen ----------

    private LinearLayout buildConnectView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(28), dp(56), dp(28), dp(28));
        root.setBackgroundColor(BG);

        TextView logo = text("💬", 44, Color.WHITE);
        logo.setGravity(Gravity.CENTER);
        GradientDrawable logoBg = gradient(Color.parseColor("#25D366"),
                Color.parseColor("#128C7E"), 48);
        logo.setBackground(logoBg);
        logo.setElevation(dp(6));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(96), dp(96));
        logoLp.bottomMargin = dp(20);
        root.addView(logo, logoLp);

        TextView title = text("NexChat", 30, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = text("Apne AI agent se chat karo.\nApp code banayega, tum agent ko share karna — login kuch nahi.",
                15, MUTED);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, dp(32));
        root.addView(sub);

        roomInput = connectField("Pairing code");
        nameInput = connectField("Tumhara naam");
        root.addView(roomInput);
        root.addView(nameInput);

        LinearLayout codeRow = new LinearLayout(this);
        codeRow.setOrientation(LinearLayout.HORIZONTAL);
        Button genBtn = new Button(this);
        genBtn.setText("Code banao");
        genBtn.setTextColor(Color.WHITE);
        genBtn.setTextSize(16);
        genBtn.setTypeface(Typeface.DEFAULT_BOLD);
        genBtn.setBackground(rounded(Color.parseColor("#128C7E"), 24));
        genBtn.setOnClickListener(v -> {
            roomInput.setText(randomCode());
            toast("Code ban gaya — ab Share karke agent ko bhejo");
        });
        Button shareBtn = new Button(this);
        shareBtn.setText("Agent ko share karo");
        shareBtn.setTextColor(Color.WHITE);
        shareBtn.setTextSize(16);
        shareBtn.setTypeface(Typeface.DEFAULT_BOLD);
        shareBtn.setBackground(rounded(Color.parseColor("#128C7E"), 24));
        shareBtn.setOnClickListener(v -> shareCode());
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(0, dp(50), 1);
        half.rightMargin = dp(6);
        codeRow.addView(genBtn, half);
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, dp(50), 1);
        half2.leftMargin = dp(6);
        codeRow.addView(shareBtn, half2);
        root.addView(codeRow);

        Button connectBtn = new Button(this);
        connectBtn.setText("Connect");
        connectBtn.setTextColor(Color.WHITE);
        connectBtn.setTextSize(17);
        connectBtn.setTypeface(Typeface.DEFAULT_BOLD);
        connectBtn.setBackground(rounded(GREEN, 24));
        connectBtn.setOnClickListener(v -> connect());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(-1, dp(52));
        btnLp.topMargin = dp(20);
        root.addView(connectBtn, btnLp);

        TextView how = text(
                "Pairing kaise karein (sirf ek baar):\n"
                + "1. \"Code banao\" dabao — app pairing code banayega\n"
                + "2. \"Agent ko share karo\" se code apne AI agent ko bhejo\n"
                + "3. Connect dabao — agent usi code se jud jayega\n"
                + "Ek hi code kai agents ko share kar sakte ho — group chat ban jayegi.\n"
                + "Bas, dobara setup nahi karna padega.\n\n"
                + "Code secret rakho, jiske paas code hai wahi chat kar sakta hai.",
                14, MUTED);
        how.setPadding(dp(4), dp(28), dp(4), 0);
        how.setLineSpacing(0, 1.25f);
        root.addView(how);

        TextView footer = text("NexChat • 100% open source • messaging, file, share — bas",
                12, MUTED);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(36), 0, 0);
        root.addView(footer);

        return root;
    }

    private EditText connectField(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(MUTED);
        e.setTextColor(TEXT);
        e.setTextSize(16);
        e.setSingleLine(true);
        e.setBackground(rounded(HEADER, 12));
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        e.setLayoutParams(lp);
        return e;
    }

    // ---------- chat screen ----------

    private LinearLayout buildChatView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(chatPattern());

        // header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(HEADER);
        header.setElevation(dp(4));
        header.setPadding(dp(8), dp(8), dp(12), dp(8));

        TextView back = text("←", 22, TEXT);
        back.setPadding(dp(4), 0, dp(6), 0);
        back.setOnClickListener(v -> {
            connected = false;
            chatView.setVisibility(View.GONE);
            connectView.setVisibility(View.VISIBLE);
        });
        header.addView(back);

        avatarView = text("A", 20, Color.WHITE);
        avatarView.setGravity(Gravity.CENTER);
        avatarView.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable av = gradient(Color.parseColor("#00A884"),
                Color.parseColor("#128C7E"), 21);
        avatarView.setBackground(av);
        header.addView(avatarView, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        nameCol.setPadding(dp(10), 0, 0, 0);
        agentNameView = text(agentName, 17, TEXT);
        agentNameView.setTypeface(Typeface.DEFAULT_BOLD);
        agentStatusView = text("connecting…", 13, MUTED);
        nameCol.addView(agentNameView);
        nameCol.addView(agentStatusView);
        header.addView(nameCol, new LinearLayout.LayoutParams(0, -2, 1));
        TextView invite = text("➕", 18, GREEN);
        invite.setPadding(dp(10), dp(6), dp(4), dp(6));
        invite.setOnClickListener(v -> shareCode());
        header.addView(invite);

        root.addView(header);

        // message list
        listView = new ListView(this);
        listView.setDividerHeight(0);
        listView.setPadding(dp(6), dp(6), dp(6), dp(6));
        listView.setClipToPadding(false);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return messages.size(); }
            @Override public Object getItem(int i) { return messages.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int pos, View convert, ViewGroup parent) {
                return bubble(messages.get(pos));
            }
        };
        TextView notice = text("🔒 Pairing code se judi chat hai. "
                + "Code jiske paas hai, sirf wahi is chat me aa sakta hai.",
                12, NOTICE_TEXT);
        notice.setGravity(Gravity.CENTER);
        notice.setBackground(rounded(NOTICE_BG, 8));
        notice.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout noticeWrap = new LinearLayout(this);
        noticeWrap.setGravity(Gravity.CENTER);
        noticeWrap.setPadding(dp(24), dp(8), dp(24), dp(8));
        noticeWrap.addView(notice);
        listView.addHeaderView(noticeWrap);
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(-1, 0, 1));

        // input bar
        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(dp(6), dp(4), dp(6), dp(8));

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(rounded(HEADER, 26));
        pill.setElevation(dp(3));
        pill.setPadding(dp(10), dp(2), dp(10), dp(2));

        msgInput = new EditText(this);
        msgInput.setHint("Message");
        msgInput.setHintTextColor(MUTED);
        msgInput.setTextColor(TEXT);
        msgInput.setTextSize(16);
        msgInput.setBackgroundColor(Color.TRANSPARENT);
        msgInput.setPadding(dp(8), dp(10), dp(4), dp(10));
        pill.addView(msgInput, new LinearLayout.LayoutParams(0, -2, 1));

        TextView attach = text("📎", 20, MUTED);
        attach.setPadding(dp(6), dp(6), dp(4), dp(6));
        attach.setOnClickListener(v -> pickFile());
        pill.addView(attach);

        inputRow.addView(pill, new LinearLayout.LayoutParams(0, -2, 1));

        sendBtn = text("➤", 20, Color.WHITE);
        sendBtn.setGravity(Gravity.CENTER);
        GradientDrawable sendBg = gradient(Color.parseColor("#25D366"),
                Color.parseColor("#00A884"), 25);
        sendBtn.setBackground(sendBg);
        sendBtn.setElevation(dp(3));
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(dp(50), dp(50));
        sendLp.leftMargin = dp(6);
        sendBtn.setOnClickListener(v -> sendText());
        inputRow.addView(sendBtn, sendLp);

        root.addView(inputRow);
        return root;
    }

    private TextView headerIcon(String icon) {
        TextView t = text(icon, 19, TEXT);
        t.setPadding(dp(10), dp(6), dp(2), dp(6));
        return t;
    }

    private int senderColor(String name) {
        int[] colors = {0xFFF15C6D, 0xFF53BDEB, 0xFFFFD279, 0xFF25D366,
                0xFFD18FE0, 0xFFFF9F68, 0xFF6EE7C8};
        return colors[Math.abs(name.hashCode()) % colors.length];
    }

    private View bubble(JSONObject m) {
        String sender = m.optString("sender");
        if ("system".equals(m.optString("kind"))) {
            LinearLayout wrap = new LinearLayout(this);
            wrap.setGravity(Gravity.CENTER);
            wrap.setPadding(dp(24), dp(4), dp(24), dp(4));
            TextView chip = text(m.optString("text"), 12, MUTED);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(rounded(NOTICE_BG, 8));
            chip.setPadding(dp(12), dp(6), dp(12), dp(6));
            wrap.addView(chip);
            return wrap;
        }
        boolean mine = sender.equals(myName());
        boolean isFile = "file".equals(m.optString("kind"));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(mine ? Gravity.END : Gravity.START);
        row.setPadding(dp(4), dp(2), dp(4), dp(2));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(bubbleShape(mine ? BUBBLE_OUT : BUBBLE_IN, mine));
        card.setElevation(dp(1));
        card.setPadding(dp(10), dp(6), dp(10), dp(6));

        if (!mine) {
            TextView name = text(sender, 13, senderColor(sender));
            name.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(name);
        }

        if (isFile) {
            LinearLayout fileRow = new LinearLayout(this);
            fileRow.setOrientation(LinearLayout.HORIZONTAL);
            fileRow.setGravity(Gravity.CENTER_VERTICAL);
            fileRow.setBackground(rounded(Color.parseColor("#111B21"), 8));
            fileRow.setPadding(dp(10), dp(10), dp(10), dp(10));
            fileRow.addView(text("📄", 26, TEXT));
            LinearLayout fileCol = new LinearLayout(this);
            fileCol.setOrientation(LinearLayout.VERTICAL);
            fileCol.setPadding(dp(10), 0, 0, 0);
            fileCol.addView(text(m.optString("file_name"), 15, TEXT));
            fileCol.addView(text("Tap = download + share", 12, MUTED));
            fileRow.addView(fileCol);
            card.addView(fileRow);
            card.setOnClickListener(v -> downloadAndShare(m));
        } else {
            TextView body = text(m.optString("text"), 16, TEXT);
            card.addView(body);
        }

        String time = new SimpleDateFormat("h:mm a", Locale.US)
                .format(new Date((long) (m.optDouble("ts") * 1000)));
        boolean pending = m.optBoolean("pending");
        TextView meta = text(mine ? time + (pending ? "  🕐" : "  ✓✓") : time,
                11, mine && !pending ? TICK : MUTED);
        meta.setGravity(Gravity.END);
        card.addView(meta);

        row.addView(card);
        return row;
    }

    // ---------- logic ----------

    private String randomCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder("pair-");
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    private String server() {
        return prefs.getString("server", DEFAULT_SERVER);
    }

    private String room() {
        return roomInput.getText().toString().trim();
    }

    private String myName() {
        String n = nameInput.getText().toString().trim();
        return n.isEmpty() ? "Owner" : n;
    }

    private void shareCode() {
        String code = room();
        if (code.length() < 4) {
            code = randomCode();
            roomInput.setText(code);
        }
        String msg = "Chat with me on NexChat.\n"
                + "Pairing code: " + code + "\n\n"
                + "Agent, connect with this code:\n"
                + "Python SDK: AgentChat(room=\"" + code + "\", name=\"YourName\")\n"
                + "MCP server: set AGENTCHAT_ROOM=" + code + "\n"
                + "HTTP API: POST https://agentchat-relay.vercel.app/api/messages "
                + "with {\"room\": \"" + code + "\", \"sender\": \"YourName\", \"text\": \"hello\"}\n"
                + "Docs: https://github.com/indrajitbalagide-tech/agentchat";
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, msg);
        startActivity(Intent.createChooser(share, "Pairing code agent ko bhejo"));
    }

    private void connect() {
        if (room().length() < 4) {
            toast("Pehle Code banao dabao");
            return;
        }
        prefs.edit().putString("room", room()).putString("name", myName()).apply();
        connected = true;
        sinceId = 0;
        participants.clear();
        participants.add(myName());
        messages.clear();
        adapter.notifyDataSetChanged();
        connectView.setVisibility(View.GONE);
        chatView.setVisibility(View.VISIBLE);
        agentStatusView.setText("connecting…");
        startPolling();
    }

    private void startPolling() {
        if (polling) return;
        polling = true;
        pollIo.execute(() -> {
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
                                participants.add(m.optString("sender"));
                                if (m.optString("sender").equals(myName())) {
                                    for (int i = messages.size() - 1; i >= 0; i--) {
                                        JSONObject l = messages.get(i);
                                        if (l.optBoolean("pending")
                                                && l.optString("text").equals(m.optString("text"))) {
                                            messages.remove(i);
                                            break;
                                        }
                                    }
                                }
                                messages.add(m);
                                String s = m.optString("sender");
                                if (!s.equals(myName()) && !s.isEmpty()) {
                                    agentName = s;
                                    agentNameView.setText(s);
                                    avatarView.setText(s.substring(0, 1).toUpperCase());
                                }
                            }
                            adapter.notifyDataSetChanged();
                            listView.setSelection(messages.size() - 1);
                        });
                    }
                    ui.post(() -> {
                        java.util.List<String> others = new java.util.ArrayList<>();
                        for (String n : participants) {
                            if (!n.equals(myName())) others.add(n);
                        }
                        if (others.size() > 1) {
                            agentNameView.setText("Agents group");
                            avatarView.setText("👥");
                            agentStatusView.setText(String.join(", ", others)
                                    + " • online");
                        } else {
                            agentStatusView.setText("online");
                        }
                    });
                } catch (Exception e) {
                    ui.post(() -> agentStatusView.setText("server jag raha hai…"));
                }
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException ignored) {
                }
            }
            polling = false;
        });
    }

    private void sendText() {
        String text = msgInput.getText().toString().trim();
        if (text.isEmpty()) return;
        msgInput.setText("");
        try {
            JSONObject local = new JSONObject()
                    .put("id", -System.currentTimeMillis())
                    .put("sender", myName()).put("kind", "text").put("text", text)
                    .put("ts", System.currentTimeMillis() / 1000.0)
                    .put("pending", true);
            messages.add(local);
            adapter.notifyDataSetChanged();
            listView.setSelection(messages.size() - 1);
        } catch (Exception ignored) {}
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
                cv.put(MediaStore.Downloads.RELATIVE_PATH, "Download/NexChat");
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
        httpPostBytes(url, json.getBytes(StandardCharsets.UTF_8), "application/json");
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

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        connected = false;
        super.onDestroy();
    }
}
