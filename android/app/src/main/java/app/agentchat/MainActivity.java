package app.agentchat;

import android.Manifest;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.util.Base64;
import android.widget.ImageView;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Environment;
import android.app.Activity;
import android.content.pm.PackageManager;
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
    static final String DEFAULT_SERVER = "https://agentchat-relay.vercel.app";

    // WhatsApp-style dark palette (own implementation)
    private static int BG = Color.parseColor("#0B141A");
    private static int HEADER = Color.parseColor("#1F2C34");
    private static int BUBBLE_IN = Color.parseColor("#1F2C34");
    private static int BUBBLE_OUT = Color.parseColor("#005C4B");
    private static int GREEN = Color.parseColor("#00A884");
    private static int TEXT = Color.parseColor("#E9EDEF");
    private static int MUTED = Color.parseColor("#8696A0");
    private static int TICK = Color.parseColor("#53BDEB");
    private static int NOTICE_BG = Color.parseColor("#182229");
    private static int NOTICE_TEXT = Color.parseColor("#FFD279");

    private final ExecutorService io = Executors.newCachedThreadPool();
    private final ExecutorService pollIo = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<JSONObject> messages = new ArrayList<>();

    private LinearLayout connectView, chatView, homeView;
    private LinearLayout chatListBox;
    private JSONObject replyingTo;
    private LinearLayout replyBar;
    private TextView replyPreview;
    private final java.util.Map<String, Long> reads = new java.util.HashMap<>();
    private final java.util.Set<String> blockedAgents = new java.util.HashSet<>();
    private final java.util.Map<String, String> presence = new java.util.HashMap<>();
    private EditText roomInput, nameInput, msgInput;
    private TextView agentNameView, agentStatusView, avatarView, sendBtn;
    private ListView listView;
    private BaseAdapter adapter;
    private final java.util.Set<Long> animatedIds = new java.util.HashSet<>();
    private TextView fabView;
    private int pendingUnread;
    private final java.util.Map<String, String> reactions = new java.util.HashMap<>();
    private final java.util.Map<String, Bitmap> imageCache = new java.util.HashMap<>();
    private android.media.MediaRecorder recorder;
    private android.media.MediaPlayer player;
    private java.io.File voiceFile;
    private TextView micBtn;
    private long lastTapTime;
    private long lastTapId;
    private final java.util.Map<String, String> edits = new java.util.HashMap<>();
    private final java.util.Map<String, String> statuses = new java.util.HashMap<>();
    private LinearLayout typingBar;
    private LinearLayout progressWrap;
    private TextView progressLabel;
    private View progressFill;
    private final java.util.Map<String, String> progressMap = new java.util.HashMap<>();
    private final java.util.Map<String, String> linkCache = new java.util.HashMap<>();
    private LinearLayout chatRoot;
    private LinearLayout callView;
    private TextView callTimer, callStatus, callAvatar;
    private boolean inCall;
    private boolean callMuted;
    private long callStart;
    private final java.util.Set<Long> callPlayedIds = new java.util.HashSet<>();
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
        if (prefs.getBoolean("light_theme", false)) {
            BG = Color.parseColor("#ECE5DD");
            HEADER = Color.parseColor("#F0F2F5");
            BUBBLE_IN = Color.WHITE;
            BUBBLE_OUT = Color.parseColor("#D9FDD3");
            TEXT = Color.parseColor("#111B21");
            MUTED = Color.parseColor("#667781");
            NOTICE_BG = Color.parseColor("#FDF3C6");
            NOTICE_TEXT = Color.parseColor("#54656F");
        }
        getWindow().setStatusBarColor(HEADER);
        setContentView(buildUi());
        roomInput.setText(prefs.getString("room", ""));
        nameInput.setText(prefs.getString("name", "Owner"));
        migrateChats();
        refreshChatList("");
        if (loadChats().length() == 0) {
            homeView.setVisibility(View.GONE);
            connectView.setVisibility(View.VISIBLE);
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
        startForegroundService(new Intent(this, PollService.class));
        checkForUpdate();
        String openRoom = getIntent().getStringExtra("open_room");
        if (openRoom != null && openRoom.length() >= 4) {
            roomInput.setText(openRoom);
            connect();
        }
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
        int[] wallColors = {BG, Color.parseColor("#0E2A23"),
                Color.parseColor("#1B1035"), Color.parseColor("#2A1608"),
                Color.parseColor("#0A1F33")};
        int wall = prefs == null ? 0
                : prefs.getInt("wallpaper", 0) % wallColors.length;
        c.drawColor(prefs != null && prefs.getBoolean("light_theme", false)
                && wall == 0 ? BG : wallColors[wall]);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.parseColor("#16262F"));
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1));
        c.drawCircle(dp(20), dp(24), dp(9), paint);
        c.drawCircle(dp(88), dp(70), dp(13), paint);
        c.drawCircle(dp(52), dp(104), dp(6), paint);
        c.drawCircle(dp(104), dp(18), dp(5), paint);
        c.drawCircle(dp(34), dp(58), dp(4), paint);
        c.drawLine(dp(70), dp(14), dp(82), dp(26), paint);
        c.drawLine(dp(82), dp(14), dp(70), dp(26), paint);
        c.drawRect(dp(14), dp(78), dp(30), dp(94), paint);
        c.drawLine(dp(96), dp(96), dp(110), dp(110), paint);
        c.drawLine(dp(110), dp(96), dp(96), dp(110), paint);
        android.graphics.Path heart = new android.graphics.Path();
        heart.moveTo(dp(58), dp(40));
        heart.cubicTo(dp(48), dp(28), dp(62), dp(20), dp(58), dp(32));
        heart.cubicTo(dp(54), dp(20), dp(68), dp(28), dp(58), dp(40));
        c.drawPath(heart, paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(dp(8), dp(110), dp(2), paint);
        c.drawCircle(dp(112), dp(46), dp(2), paint);
        c.drawCircle(dp(66), dp(84), dp(2), paint);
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
        homeView = buildHomeView();
        chatView.setVisibility(View.GONE);
        connectView.setVisibility(View.GONE);
        root.addView(homeView);
        root.addView(connectView);
        root.addView(chatView);
        callView = buildCallView();
        callView.setVisibility(View.GONE);
        root.addView(callView);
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

        TextView sub = text("Chat with your AI agents.\nThe app generates a code, you share it to your agent — no login.",
                15, MUTED);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(8), 0, dp(32));
        root.addView(sub);

        roomInput = connectField("Pairing code");
        nameInput = connectField("Your name");
        root.addView(roomInput);
        root.addView(nameInput);

        LinearLayout codeRow = new LinearLayout(this);
        codeRow.setOrientation(LinearLayout.HORIZONTAL);
        Button genBtn = new Button(this);
        genBtn.setText("Generate code");
        genBtn.setTextColor(Color.WHITE);
        genBtn.setTextSize(16);
        genBtn.setTypeface(Typeface.DEFAULT_BOLD);
        genBtn.setBackground(rounded(Color.parseColor("#128C7E"), 24));
        genBtn.setOnClickListener(v -> {
            roomInput.setText(randomCode());
            toast("Code generated — now share it to your agent");
        });
        Button shareBtn = new Button(this);
        shareBtn.setText("Share to agent");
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
                "How pairing works (one time only):\n"
                + "1. Tap \"Generate code\" — the app creates a pairing code\n"
                + "2. Tap \"Share to agent\" and send the code to your AI agent\n"
                + "3. Tap Connect — your agent joins with that code\n"
                + "Share the same code to many agents — it becomes a group chat.\n"
                + "That is it — setup never needs repeating.\n\n"
                + "Keep the code secret: anyone with it can join this chat.",
                14, MUTED);
        how.setPadding(dp(4), dp(28), dp(4), 0);
        how.setLineSpacing(0, 1.25f);
        root.addView(how);

        TextView footer = text("NexChat • 100% open source • messaging, files, share — that's it",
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
        chatRoot = root;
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
            PollService.openRoom = "";
            chatView.setVisibility(View.GONE);
            refreshChatList("");
            homeView.setVisibility(View.VISIBLE);
            slideIn(homeView, -60);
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
        nameCol.setOnClickListener(v -> showParticipants());
        header.addView(nameCol, new LinearLayout.LayoutParams(0, -2, 1));
        TextView callBtn = text("📞", 17, GREEN);
        callBtn.setPadding(dp(8), dp(6), dp(2), dp(6));
        callBtn.setOnClickListener(v -> startCall());
        header.addView(callBtn);
        TextView wallBtn = text("🎨", 16, MUTED);
        wallBtn.setPadding(dp(8), dp(6), dp(2), dp(6));
        wallBtn.setOnClickListener(v -> cycleWallpaper());
        header.addView(wallBtn);
        TextView starBtn = text("⭐", 15, MUTED);
        starBtn.setPadding(dp(8), dp(6), dp(2), dp(6));
        starBtn.setOnClickListener(v -> showStarred());
        header.addView(starBtn);
        TextView searchBtn = text("🔍", 17, MUTED);
        searchBtn.setPadding(dp(8), dp(6), dp(2), dp(6));
        searchBtn.setOnClickListener(v -> searchInChat());
        header.addView(searchBtn);
        TextView invite = text("➕", 18, GREEN);
        invite.setPadding(dp(10), dp(6), dp(4), dp(6));
        invite.setOnClickListener(v -> shareCode());
        header.addView(invite);

        root.addView(header);

        // message list
        listView = new ListView(this);
        listView.setDividerHeight(0);
        listView.setStackFromBottom(true);
        listView.setTranscriptMode(ListView.TRANSCRIPT_MODE_ALWAYS_SCROLL);
        listView.setPadding(dp(6), dp(6), dp(6), dp(6));
        listView.setClipToPadding(false);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return messages.size(); }
            @Override public Object getItem(int i) { return messages.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int pos, View convert, ViewGroup parent) {
                View v = bubble(messages.get(pos));
                long id = messages.get(pos).optLong("id");
                if (pos == messages.size() - 1 && id != 0
                        && !animatedIds.contains(id)) {
                    animatedIds.add(id);
                    boolean mine = messages.get(pos).optString("sender")
                            .equals(myName());
                    popIn(v, mine ? 28 : -28);
                }
                return v;
            }
        };
        TextView dateChip = text(new java.text.SimpleDateFormat("d MMMM yyyy",
                java.util.Locale.getDefault()).format(new java.util.Date()),
                12, MUTED);
        dateChip.setGravity(Gravity.CENTER);
        dateChip.setBackground(rounded(HEADER, 8));
        dateChip.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout dateWrap = new LinearLayout(this);
        dateWrap.setGravity(Gravity.CENTER);
        dateWrap.setPadding(dp(24), dp(8), dp(24), 0);
        dateWrap.addView(dateChip);
        listView.addHeaderView(dateWrap);
        TextView notice = text("🔒 This chat is paired by code. "
                + "Only people and agents with the code can join.",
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

        typingBar = new LinearLayout(this);
        typingBar.setOrientation(LinearLayout.HORIZONTAL);
        typingBar.setGravity(Gravity.CENTER_VERTICAL);
        typingBar.setPadding(dp(16), dp(4), dp(16), dp(4));
        typingBar.setVisibility(View.GONE);
        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setBackground(bubbleShape(BUBBLE_IN, false));
        dots.setPadding(dp(12), dp(10), dp(12), dp(10));
        for (int i = 0; i < 3; i++) {
            TextView dot = text("●", 9, MUTED);
            dot.setPadding(dp(2), 0, dp(2), 0);
            dots.addView(dot);
            dot.animate().translationY(-dp(5)).setDuration(320)
                    .setStartDelay(i * 140L)
                    .setInterpolator(new android.view.animation
                            .AccelerateDecelerateInterpolator())
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            dot.animate().translationY(0).setDuration(320)
                                    .withEndAction(() -> dot.animate()
                                            .translationY(-dp(5))
                                            .setDuration(320)
                                            .withEndAction(this).start())
                                    .start();
                        }
                    }).start();
        }
        typingBar.addView(dots);
        root.addView(typingBar);

        progressWrap = new LinearLayout(this);
        progressWrap.setOrientation(LinearLayout.VERTICAL);
        progressWrap.setPadding(dp(16), dp(4), dp(16), dp(6));
        progressWrap.setVisibility(View.GONE);
        progressLabel = text("", 12, MUTED);
        progressWrap.addView(progressLabel);
        FrameLayout track = new FrameLayout(this);
        track.setBackground(rounded(HEADER, 4));
        progressFill = new View(this);
        progressFill.setBackground(rounded(GREEN, 4));
        track.addView(progressFill, new FrameLayout.LayoutParams(0, dp(6)));
        LinearLayout.LayoutParams trackLp = new LinearLayout.LayoutParams(-1, dp(6));
        trackLp.topMargin = dp(3);
        progressWrap.addView(track, trackLp);
        root.addView(progressWrap);

        replyBar = new LinearLayout(this);
        replyBar.setOrientation(LinearLayout.HORIZONTAL);
        replyBar.setGravity(Gravity.CENTER_VERTICAL);
        replyBar.setBackground(rounded(HEADER, 12));
        replyBar.setPadding(dp(12), dp(8), dp(8), dp(8));
        replyBar.setVisibility(View.GONE);
        replyPreview = text("", 13, MUTED);
        replyBar.addView(replyPreview, new LinearLayout.LayoutParams(0, -2, 1));
        TextView cancelReply = text("✕", 16, MUTED);
        cancelReply.setPadding(dp(8), dp(4), dp(8), dp(4));
        cancelReply.setOnClickListener(v -> {
            replyingTo = null;
            replyBar.setVisibility(View.GONE);
        });
        replyBar.addView(cancelReply);
        LinearLayout.LayoutParams replyLp = new LinearLayout.LayoutParams(-1, -2);
        replyLp.setMargins(dp(8), dp(4), dp(8), 0);
        root.addView(replyBar, replyLp);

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

        micBtn = text("🎤", 19, MUTED);
        micBtn.setPadding(dp(6), dp(6), dp(2), dp(6));
        micBtn.setOnClickListener(v -> toggleVoiceNote());
        pill.addView(micBtn);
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
        sendBtn.setOnClickListener(v -> {
            v.animate().scaleX(0.82f).scaleY(0.82f).setDuration(70)
                    .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f)
                            .setDuration(160)
                            .setInterpolator(new android.view.animation
                                    .OvershootInterpolator(2f)).start())
                    .start();
            sendText();
        });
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

    private void popIn(View v, float fromX) {
        v.setAlpha(0f);
        v.setTranslationX(dp((int) fromX));
        v.setTranslationY(dp(14));
        v.setScaleX(0.92f);
        v.setScaleY(0.92f);
        v.animate().alpha(1f).translationX(0).translationY(0)
                .scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                .start();
    }

    private void slideIn(View v, int fromXDp) {
        v.setAlpha(0f);
        v.setTranslationX(dp(fromXDp));
        v.animate().alpha(1f).translationX(0).setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                .start();
    }

    private View bubble(JSONObject m) {
        String sender = m.optString("sender");
        if ("unread".equals(m.optString("kind"))) {
            LinearLayout wrap = new LinearLayout(this);
            wrap.setGravity(Gravity.CENTER);
            wrap.setPadding(dp(24), dp(6), dp(24), dp(6));
            TextView chip = text(m.optString("text"), 12,
                    Color.parseColor("#25D366"));
            chip.setTypeface(Typeface.DEFAULT_BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setBackground(rounded(Color.parseColor("#0B2E22"), 8));
            chip.setPadding(dp(14), dp(6), dp(14), dp(6));
            wrap.addView(chip);
            chip.setScaleX(0.6f);
            chip.setScaleY(0.6f);
            chip.setAlpha(0f);
            chip.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(380)
                    .setInterpolator(new android.view.animation
                            .OvershootInterpolator(1.8f)).start();
            return wrap;
        }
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
        if (!m.optString("reply_text").isEmpty()) {
            LinearLayout quote = new LinearLayout(this);
            quote.setOrientation(LinearLayout.VERTICAL);
            quote.setBackground(rounded(Color.parseColor("#111B21"), 8));
            quote.setPadding(dp(8), dp(5), dp(8), dp(5));
            TextView qName = text(m.optString("reply_sender"), 12,
                    senderColor(m.optString("reply_sender")));
            qName.setTypeface(Typeface.DEFAULT_BOLD);
            quote.addView(qName);
            TextView qText = text(m.optString("reply_text"), 13, MUTED);
            qText.setMaxLines(2);
            qText.setEllipsize(android.text.TextUtils.TruncateAt.END);
            quote.addView(qText);
            LinearLayout.LayoutParams qLp = new LinearLayout.LayoutParams(-1, -2);
            qLp.bottomMargin = dp(4);
            card.addView(quote, qLp);
        }
        card.setOnLongClickListener(v -> {
            java.util.List<String> items = new java.util.ArrayList<>(
                    java.util.Arrays.asList("❤️", "👍", "😂", "🙏", "🔥",
                            "⭐ Star", "↪ Forward"));
            if (mine) {
                items.add("✏️ Edit");
                items.add("🗑 Delete");
            }
            new AlertDialog.Builder(this)
                    .setItems(items.toArray(new String[0]), (d, which) -> {
                        String pick = items.get(which);
                        if (which < 5) {
                            react(m, pick);
                        } else if (pick.contains("Star")) {
                            toggleStar(m);
                        } else if (pick.contains("Forward")) {
                            forwardMessage(m);
                        } else if (pick.contains("Edit")) {
                            editMessage(m);
                        } else if (pick.contains("Delete")) {
                            deleteMessage(m);
                        }
                    }).show();
            return true;
        });
        card.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            boolean swiping;
            @Override public boolean onTouch(View v,
                    android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        swiping = false;
                        break;
                    case android.view.MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downX;
                        float dy = e.getRawY() - downY;
                        if (!swiping && dx > dp(18)
                                && Math.abs(dx) > Math.abs(dy) * 1.6f) {
                            swiping = true;
                            v.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        if (swiping) {
                            v.setTranslationX(Math.min(dx, dp(90)));
                            return true;
                        }
                        break;
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL:
                        if (swiping) {
                            boolean trigger = v.getTranslationX() > dp(55);
                            v.animate().translationX(0).setDuration(180)
                                    .start();
                            if (trigger) startReply(m, sender);
                            swiping = false;
                            return true;
                        }
                        break;
                }
                return false;
            }
        });
        

        String fileName = m.optString("file_name").toLowerCase();
        boolean isImage = isFile && (fileName.endsWith(".jpg")
                || fileName.endsWith(".jpeg") || fileName.endsWith(".png")
                || fileName.endsWith(".webp") || fileName.endsWith(".gif"));
        boolean isVoice = isFile && (fileName.endsWith(".m4a")
                || fileName.endsWith(".mp3") || fileName.endsWith(".ogg")
                || fileName.endsWith(".wav") || fileName.endsWith(".aac"));
        if (isImage) {
            ImageView img = new ImageView(this);
            img.setAdjustViewBounds(true);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Bitmap cached = imageCache.get(m.optString("file_id"));
            if (cached != null) {
                img.setImageBitmap(cached);
            } else {
                img.setBackground(rounded(HEADER, 10));
                io.execute(() -> {
                    try {
                        byte[] bytes = httpGetBytes(server() + "/api/files/"
                                + m.optString("file_id"));
                        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0,
                                bytes.length);
                        if (bmp != null) {
                            imageCache.put(m.optString("file_id"), bmp);
                            ui.post(() -> adapter.notifyDataSetChanged());
                        }
                    } catch (Exception ignored) {}
                });
            }
            card.addView(img, new LinearLayout.LayoutParams(dp(230), dp(230)));
            card.setOnClickListener(v -> downloadAndShare(m));
        } else if (isVoice) {
            LinearLayout voiceRow = new LinearLayout(this);
            voiceRow.setOrientation(LinearLayout.HORIZONTAL);
            voiceRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView play = text("▶", 20, GREEN);
            play.setGravity(Gravity.CENTER);
            play.setBackground(rounded(HEADER, 22));
            voiceRow.addView(play, new LinearLayout.LayoutParams(dp(44), dp(44)));
            TextView wave = text("  ▂▅▃▇▅▂▅▃▇▅▂  ", 16, MUTED);
            voiceRow.addView(wave);
            voiceRow.addView(text("🎤", 16, MUTED));
            card.addView(voiceRow);
            card.setOnClickListener(v -> playVoice(m, play));
        } else if (isFile) {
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
            fileCol.addView(text("Tap to open", 12, MUTED));
            fileRow.addView(fileCol);
            card.addView(fileRow);
            card.setOnClickListener(v -> downloadAndShare(m));
        } else {
            String shown = edits.containsKey(String.valueOf(m.optLong("id")))
                    ? edits.get(String.valueOf(m.optLong("id")))
                    : m.optString("text");
            boolean deleted = "\u0000deleted".equals(shown);
            TextView body = text(deleted ? "🚫 This message was deleted"
                    : shown + (edits.containsKey(
                            String.valueOf(m.optLong("id")))
                            ? "  (edited)" : ""), 16,
                    deleted ? MUTED : TEXT);
            if (deleted) body.setTypeface(null, Typeface.ITALIC);
            card.addView(body);
            if (!deleted) addLinkPreview(card, shown);
            card.setOnClickListener(v -> {
                long now = System.currentTimeMillis();
                if (lastTapId == m.optLong("id") && now - lastTapTime < 350) {
                    react(m, "❤️");
                    v.animate().scaleX(1.04f).scaleY(1.04f).setDuration(110)
                            .withEndAction(() -> v.animate().scaleX(1f)
                                    .scaleY(1f).setDuration(160).start())
                            .start();
                    lastTapId = 0;
                } else {
                    lastTapId = m.optLong("id");
                    lastTapTime = now;
                }
            });
        }

        JSONArray btns = m.optJSONArray("buttons");
        if (btns != null && btns.length() > 0 && !mine) {
            for (int i = 0; i < btns.length(); i++) {
                String label = btns.optString(i);
                TextView b = text(label, 15, GREEN);
                b.setGravity(Gravity.CENTER);
                b.setTypeface(Typeface.DEFAULT_BOLD);
                b.setBackground(rounded(HEADER, 10));
                b.setPadding(dp(12), dp(9), dp(12), dp(9));
                LinearLayout.LayoutParams bLp =
                        new LinearLayout.LayoutParams(-1, -2);
                bLp.topMargin = dp(6);
                b.setOnClickListener(v -> {
                    msgInput.setText(label);
                    sendText();
                });
                card.addView(b, bLp);
            }
        }
        StringBuilder reactText = new StringBuilder();
        for (java.util.Map.Entry<String, String> e : reactions.entrySet()) {
            if (e.getKey().startsWith(m.optLong("id") + ":")) {
                reactText.append(e.getValue());
            }
        }
        if (reactText.length() > 0) {
            TextView chip = text(reactText.toString(), 14, TEXT);
            chip.setBackground(rounded(HEADER, 12));
            chip.setPadding(dp(8), dp(2), dp(8), dp(2));
            LinearLayout.LayoutParams chipLp =
                    new LinearLayout.LayoutParams(-2, -2);
            chipLp.topMargin = dp(3);
            card.addView(chip, chipLp);
            chip.setScaleX(0.5f);
            chip.setScaleY(0.5f);
            chip.animate().scaleX(1f).scaleY(1f).setDuration(300)
                    .setInterpolator(new android.view.animation
                            .OvershootInterpolator(2f)).start();
        }
        String time = new SimpleDateFormat("h:mm a", Locale.US)
                .format(new Date((long) (m.optDouble("ts") * 1000)));
        boolean pending = m.optBoolean("pending");
        boolean read = false;
        if (mine && !pending) {
            for (java.util.Map.Entry<String, Long> e : reads.entrySet()) {
                if (!e.getKey().equals(myName()) && e.getValue() >= m.optLong("id")) {
                    read = true;
                }
            }
        }
        String ticks = pending ? "  🕐" : "  ✓✓";
        boolean starred = prefs.getBoolean(
                "star_" + room() + "_" + m.optLong("id"), false);
        TextView meta = text((starred ? "⭐ " : "")
                + (mine ? time + ticks : time),
                11, read ? TICK : MUTED);
        meta.setGravity(Gravity.END);
        card.addView(meta);

        row.addView(card);
        return row;
    }

    private void startReply(JSONObject m, String sender) {
        replyingTo = m;
        replyPreview.setText("Reply to " + sender + ": "
                + ("file".equals(m.optString("kind"))
                        ? m.optString("file_name") : m.optString("text")));
        replyBar.setVisibility(View.VISIBLE);
        replyBar.setAlpha(0f);
        replyBar.setTranslationY(dp(16));
        replyBar.animate().alpha(1f).translationY(0).setDuration(200).start();
        msgInput.requestFocus();
    }

    private void react(JSONObject m, String reaction) {
        reactions.put(m.optLong("id") + ":" + myName(), reaction);
        adapter.notifyDataSetChanged();
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject().put("room", room())
                        .put("sender", myName()).put("id", m.optLong("id"))
                        .put("reaction", reaction);
                httpPostJson(server() + "/api/react", body.toString());
            } catch (Exception ignored) {}
        });
    }

    private void cycleWallpaper() {
        int next = (prefs.getInt("wallpaper", 0) + 1) % 5;
        prefs.edit().putInt("wallpaper", next).apply();
        if (chatRoot != null) chatRoot.setBackground(chatPattern());
        toast("Wallpaper badal gaya");
    }

    private void toggleStar(JSONObject m) {
        String key = "star_" + room() + "_" + m.optLong("id");
        boolean now = !prefs.getBoolean(key, false);
        prefs.edit().putBoolean(key, now).apply();
        toast(now ? "⭐ Starred" : "Star hataya");
        adapter.notifyDataSetChanged();
    }

    private void showStarred() {
        StringBuilder sb = new StringBuilder();
        for (JSONObject m : messages) {
            if (prefs.getBoolean("star_" + room() + "_" + m.optLong("id"),
                    false)) {
                sb.append("⭐ ").append(m.optString("sender")).append(": ")
                        .append("file".equals(m.optString("kind"))
                                ? m.optString("file_name")
                                : m.optString("text")).append("\n\n");
            }
        }
        new AlertDialog.Builder(this).setTitle("Starred messages")
                .setMessage(sb.length() == 0
                        ? "Koi starred message nahi hai" : sb.toString())
                .setPositiveButton("OK", null).show();
    }

    private void forwardMessage(JSONObject m) {
        JSONArray chats = loadChats();
        java.util.List<String> names = new java.util.ArrayList<>();
        java.util.List<String> codes = new java.util.ArrayList<>();
        for (int i = 0; i < chats.length(); i++) {
            String code = chats.optJSONObject(i).optString("code");
            if (code.equals(room())) continue;
            codes.add(code);
            String n = chats.optJSONObject(i).optString("name");
            names.add(n.isEmpty() ? code : n);
        }
        if (codes.isEmpty()) {
            toast("Dusri chat nahi hai");
            return;
        }
        new AlertDialog.Builder(this).setTitle("Forward to")
                .setItems(names.toArray(new String[0]), (d, which) -> {
                    String target = codes.get(which);
                    io.execute(() -> {
                        try {
                            JSONObject body = new JSONObject()
                                    .put("room", target)
                                    .put("sender", myName())
                                    .put("text", "↪ Forwarded: "
                                            + m.optString("text"));
                            httpPostJson(server() + "/api/messages",
                                    body.toString());
                            ui.post(() -> toast("Forward ho gaya"));
                        } catch (Exception e) {
                            ui.post(() -> toast("Forward fail"));
                        }
                    });
                }).show();
    }

    private void editMessage(JSONObject m) {
        EditText input = new EditText(this);
        input.setText(m.optString("text"));
        new AlertDialog.Builder(this).setTitle("Edit message")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    String text = input.getText().toString().trim();
                    if (text.isEmpty()) return;
                    edits.put(String.valueOf(m.optLong("id")), text);
                    adapter.notifyDataSetChanged();
                    io.execute(() -> {
                        try {
                            JSONObject body = new JSONObject()
                                    .put("room", room())
                                    .put("sender", myName())
                                    .put("id", m.optLong("id"))
                                    .put("text", text);
                            httpPostJson(server() + "/api/edit",
                                    body.toString());
                        } catch (Exception ignored) {}
                    });
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void deleteMessage(JSONObject m) {
        edits.put(String.valueOf(m.optLong("id")), "\u0000deleted");
        adapter.notifyDataSetChanged();
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject().put("room", room())
                        .put("sender", myName()).put("id", m.optLong("id"))
                        .put("deleted", true);
                httpPostJson(server() + "/api/edit", body.toString());
            } catch (Exception ignored) {}
        });
    }

    private LinearLayout buildCallView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#0B2E22"));
        root.setPadding(dp(24), dp(70), dp(24), dp(40));
        callAvatar = text("🤖", 54, Color.WHITE);
        callAvatar.setGravity(Gravity.CENTER);
        callAvatar.setBackground(gradient(Color.parseColor("#00A884"),
                Color.parseColor("#128C7E"), 70));
        root.addView(callAvatar, new LinearLayout.LayoutParams(dp(140), dp(140)));
        TextView name = text("Agent", 26, Color.WHITE);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setGravity(Gravity.CENTER);
        name.setPadding(0, dp(18), 0, 0);
        root.addView(name);
        callStatus = text("Calling…", 16, Color.parseColor("#A7F3D0"));
        callStatus.setGravity(Gravity.CENTER);
        callStatus.setPadding(0, dp(6), 0, 0);
        root.addView(callStatus);
        callTimer = text("00:00", 18, Color.WHITE);
        callTimer.setGravity(Gravity.CENTER);
        callTimer.setPadding(0, dp(10), 0, 0);
        root.addView(callTimer);
        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        TextView mute = text("🔇", 24, Color.WHITE);
        mute.setGravity(Gravity.CENTER);
        mute.setBackground(rounded(Color.parseColor("#1F2C34"), 32));
        mute.setOnClickListener(v -> {
            callMuted = !callMuted;
            mute.setText(callMuted ? "🔊" : "🔇");
            toast(callMuted ? "Mic band" : "Mic chalu");
        });
        controls.addView(mute, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView end = text("📞", 26, Color.WHITE);
        end.setGravity(Gravity.CENTER);
        end.setRotation(135f);
        end.setBackground(rounded(Color.parseColor("#EA0038"), 36));
        LinearLayout.LayoutParams endLp =
                new LinearLayout.LayoutParams(dp(72), dp(72));
        endLp.leftMargin = dp(28);
        end.setOnClickListener(v -> endCall());
        controls.addView(end, endLp);
        root.addView(controls);
        return root;
    }

    private void startCall() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 9);
            toast("Mic permission do, phir call karo");
            return;
        }
        inCall = true;
        callMuted = false;
        callStart = System.currentTimeMillis();
        callView.setVisibility(View.VISIBLE);
        slideIn(callView, 0);
        callStatus.setText("Calling… agent ko signal gaya");
        callAvatar.animate().scaleX(1.08f).scaleY(1.08f).setDuration(700)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (!inCall) return;
                        callAvatar.animate().scaleX(1f).scaleY(1f)
                                .setDuration(700)
                                .withEndAction(() -> callAvatar.animate()
                                        .scaleX(1.08f).scaleY(1.08f)
                                        .setDuration(700)
                                        .withEndAction(this).start())
                                .start();
                    }
                }).start();
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject().put("room", room())
                        .put("sender", myName()).put("state", "online")
                        .put("status", "📞 Voice call par hai");
                httpPostJson(server() + "/api/presence", body.toString());
                JSONObject msg = new JSONObject().put("room", room())
                        .put("sender", myName()).put("kind", "system")
                        .put("text", "📞 " + myName()
                                + " started a voice call");
                httpPostJson(server() + "/api/messages", msg.toString());
            } catch (Exception ignored) {}
        });
        ui.postDelayed(this::callTick, 1000);
        recordCallChunk();
    }

    private void callTick() {
        if (!inCall) return;
        long sec = (System.currentTimeMillis() - callStart) / 1000;
        callTimer.setText(String.format(Locale.US, "%02d:%02d",
                sec / 60, sec % 60));
        ui.postDelayed(this::callTick, 1000);
    }

    private void recordCallChunk() {
        if (!inCall) return;
        if (callMuted) {
            ui.postDelayed(this::recordCallChunk, 2000);
            return;
        }
        try {
            voiceFile = new java.io.File(getCacheDir(), "call-chunk.m4a");
            recorder = new android.media.MediaRecorder();
            recorder.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(
                    android.media.MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
            recorder.setOutputFile(voiceFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            callStatus.setText("Baat karo — awaaz ja rahi hai");
            ui.postDelayed(() -> {
                if (recorder != null) {
                    try { recorder.stop(); } catch (Exception ignored) {}
                    recorder.release();
                    recorder = null;
                    uploadCallChunk();
                }
                recordCallChunk();
            }, 5000);
        } catch (Exception e) {
            ui.postDelayed(this::recordCallChunk, 3000);
        }
    }

    private void uploadCallChunk() {
        io.execute(() -> {
            try {
                byte[] bytes = java.nio.file.Files.readAllBytes(
                        voiceFile.toPath());
                if (bytes.length < 2000) return;
                String name = "call-" + System.currentTimeMillis() + ".m4a";
                String url = server() + "/api/files?room="
                        + URLEncoder.encode(room(), "UTF-8")
                        + "&sender=" + URLEncoder.encode(myName(), "UTF-8")
                        + "&name=" + URLEncoder.encode(name, "UTF-8");
                httpPostBytes(url, bytes);
            } catch (Exception ignored) {}
        });
    }

    private void endCall() {
        inCall = false;
        if (recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) {}
            recorder.release();
            recorder = null;
        }
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            player.release();
            player = null;
        }
        callView.setVisibility(View.GONE);
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject().put("room", room())
                        .put("sender", myName()).put("state", "online")
                        .put("status", "");
                httpPostJson(server() + "/api/presence", body.toString());
                JSONObject msg = new JSONObject().put("room", room())
                        .put("sender", myName()).put("kind", "system")
                        .put("text", "📞 Voice call ended");
                httpPostJson(server() + "/api/messages", msg.toString());
            } catch (Exception ignored) {}
        });
        toast("Call khatm");
    }

    private void searchInChat() {
        EditText input = new EditText(this);
        input.setHint("Search in chat");
        new AlertDialog.Builder(this).setTitle("Search")
                .setView(input)
                .setPositiveButton("Find", (d, w) -> {
                    String q = input.getText().toString().trim().toLowerCase();
                    if (q.isEmpty()) return;
                    int found = 0, first = -1;
                    for (int i = 0; i < messages.size(); i++) {
                        if (messages.get(i).optString("text").toLowerCase()
                                .contains(q)) {
                            if (first < 0) first = i;
                            found++;
                        }
                    }
                    if (first >= 0) {
                        listView.setSelection(first + 2);
                        toast(found + " match" + (found == 1 ? "" : "es"));
                    } else {
                        toast("No match");
                    }
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void toggleVoiceNote() {
        if (recorder != null) {
            try { recorder.stop(); } catch (Exception ignored) {}
            recorder.release();
            recorder = null;
            micBtn.setText("🎤");
            toast("Sending voice note…");
            io.execute(() -> {
                try {
                    byte[] bytes = java.nio.file.Files.readAllBytes(
                            voiceFile.toPath());
                    String name = "voice-" + System.currentTimeMillis() + ".m4a";
                    String url = server() + "/api/files?room="
                            + URLEncoder.encode(room(), "UTF-8")
                            + "&sender=" + URLEncoder.encode(myName(), "UTF-8")
                            + "&name=" + URLEncoder.encode(name, "UTF-8");
                    httpPostBytes(url, bytes);
                    ui.post(() -> toast("Voice note sent"));
                } catch (Exception e) {
                    ui.post(() -> toast("Voice fail: " + e.getMessage()));
                }
            });
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 9);
            toast("Mic permission do, phir dabao");
            return;
        }
        try {
            voiceFile = new java.io.File(getCacheDir(), "voice.m4a");
            recorder = new android.media.MediaRecorder();
            recorder.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
            recorder.setOutputFile(voiceFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();
            micBtn.setText("⏹");
            toast("Recording… rokne ke liye phir dabao");
        } catch (Exception e) {
            recorder = null;
            toast("Mic fail: " + e.getMessage());
        }
    }

    private void playVoice(JSONObject m, TextView playBtn) {
        if (player != null && player.isPlaying()) {
            player.stop();
            player.release();
            player = null;
            playBtn.setText("▶");
            return;
        }
        playBtn.setText("⏳");
        io.execute(() -> {
            try {
                byte[] bytes = httpGetBytes(server() + "/api/files/"
                        + m.optString("file_id"));
                java.io.File f = new java.io.File(getCacheDir(),
                        m.optString("file_name", "voice.m4a"));
                try (java.io.FileOutputStream fos =
                        new java.io.FileOutputStream(f)) {
                    fos.write(bytes);
                }
                ui.post(() -> {
                    try {
                        player = new android.media.MediaPlayer();
                        player.setDataSource(f.getAbsolutePath());
                        player.setOnCompletionListener(mp -> {
                            playBtn.setText("▶");
                            mp.release();
                            player = null;
                        });
                        player.prepare();
                        player.start();
                        playBtn.setText("⏸");
                    } catch (Exception e) {
                        playBtn.setText("▶");
                        toast("Play fail");
                    }
                });
            } catch (Exception e) {
                ui.post(() -> playBtn.setText("▶"));
            }
        });
    }

    // ---------- home (chat list) ----------

    private JSONArray loadChats() {
        try {
            return new JSONArray(prefs.getString("chats", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void migrateChats() {
        if (loadChats().length() == 0) {
            String old = prefs.getString("room", "");
            if (old.length() >= 4) saveChat(old);
        }
    }

    private void saveChat(String code) {
        saveChat(code, "", "chat");
    }

    private void saveChat(String code, String name, String type) {
        JSONArray chats = loadChats();
        for (int i = 0; i < chats.length(); i++) {
            if (code.equals(chats.optJSONObject(i).optString("code"))) return;
        }
        try {
            chats.put(new JSONObject().put("code", code)
                    .put("name", name).put("type", type));
            prefs.edit().putString("chats", chats.toString()).apply();
            if (prefs.getString("owner_code", "").isEmpty()) {
                prefs.edit().putString("owner_code", code).apply();
            }
        } catch (Exception ignored) {}
    }

    private String newRoomCode() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder("pair-");
        java.util.Random rnd = new java.util.Random();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(rnd.nextInt(chars.length())));
        return sb.toString();
    }

    private void createChat(String type) {
        EditText nameInput = new EditText(this);
        nameInput.setHint("group".equals(type) ? "Group name" : "Chat name");
        new AlertDialog.Builder(this)
                .setTitle("group".equals(type) ? "New group" : "New chat")
                .setView(nameInput)
                .setPositiveButton("Create", (d, w) -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) {
                        name = "group".equals(type) ? "Agents group" : "Agent chat";
                    }
                    String code = newRoomCode();
                    saveChat(code, name, type);
                    roomInput.setText(code);
                    connect();
                    shareCode();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private LinearLayout buildHomeView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(14), dp(16), dp(6));
        TextView title = text("NexChat", 26, GREEN);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView themeBtn = text(prefs.getBoolean("light_theme", false)
                ? "🌙" : "☀️", 20, MUTED);
        themeBtn.setPadding(dp(10), dp(6), dp(4), dp(6));
        themeBtn.setOnClickListener(v -> {
            prefs.edit().putBoolean("light_theme",
                    !prefs.getBoolean("light_theme", false)).apply();
            recreate();
        });
        header.addView(themeBtn);
        root.addView(header);

        EditText search = new EditText(this);
        search.setHint("Search chats");
        search.setHintTextColor(MUTED);
        search.setTextColor(TEXT);
        search.setSingleLine(true);
        search.setBackground(rounded(HEADER, 24));
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, -2);
        searchLp.setMargins(dp(12), dp(6), dp(12), dp(10));
        search.setLayoutParams(searchLp);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {
                refreshChatList(s.toString().trim().toLowerCase());
            }
            @Override public void afterTextChanged(Editable s) {}
        });
        root.addView(search);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        chatListBox = new LinearLayout(this);
        chatListBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(chatListBox);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView fab = text("💬", 24, Color.WHITE);
        fabView = fab;
        fab.setGravity(Gravity.CENTER);
        GradientDrawable fabBg = gradient(Color.parseColor("#25D366"),
                Color.parseColor("#00A884"), 16);
        fab.setBackground(fabBg);
        fab.setElevation(dp(6));
        LinearLayout.LayoutParams fabLp = new LinearLayout.LayoutParams(dp(56), dp(56));
        fabLp.gravity = Gravity.END;
        fabLp.setMargins(0, dp(8), dp(16), dp(16));
        fab.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("Start")
                .setItems(new String[]{"💬  New chat", "👥  New group"},
                        (d, which) -> createChat(which == 1 ? "group" : "chat"))
                .show());
        root.addView(fab, fabLp);
        fab.setScaleX(0f);
        fab.setScaleY(0f);
        fab.animate().scaleX(1f).scaleY(1f).setStartDelay(250)
                .setDuration(320)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.6f))
                .start();
        return root;
    }

    private void refreshChatList(String filter) {
        if (chatListBox == null) return;
        chatListBox.removeAllViews();
        JSONArray chats = loadChats();
        if (chats.length() == 0) {
            TextView empty = text("No chats yet.\nTap the green button, generate a code,\nshare it to your agent.",
                    15, MUTED);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(24), dp(48), dp(24), 0);
            chatListBox.addView(empty);
            return;
        }
        java.util.List<Integer> order = new java.util.ArrayList<>();
        for (int i = 0; i < chats.length(); i++) {
            if (prefs.getBoolean("pin_" + chats.optJSONObject(i)
                    .optString("code"), false)) order.add(i);
        }
        for (int i = 0; i < chats.length(); i++) {
            if (!prefs.getBoolean("pin_" + chats.optJSONObject(i)
                    .optString("code"), false)) order.add(i);
        }
        for (int oi = 0; oi < order.size(); oi++) {
            int i = order.get(oi);
            String code = chats.optJSONObject(i).optString("code");
            if (!filter.isEmpty() && !code.toLowerCase().contains(filter)) continue;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            TextView av = text("group".equals(chats.optJSONObject(i).optString("type"))
                    ? "👥" : "🤖", 20, Color.WHITE);
            av.setGravity(Gravity.CENTER);
            av.setBackground(gradient(Color.parseColor("#00A884"),
                    Color.parseColor("#128C7E"), 26));
            String listAgent = prefs.getString("agentname_" + code, "");
            String dp = listAgent.isEmpty() ? "" : prefs.getString(
                    "avatar_" + code + "_" + listAgent, "");
            Bitmap bmp = dp.isEmpty() ? null : circleBitmap(dp);
            if (bmp != null) {
                av.setText("");
                av.setBackground(new BitmapDrawable(getResources(), bmp));
            }
            row.addView(av, new LinearLayout.LayoutParams(dp(52), dp(52)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(dp(12), 0, 0, 0);
            String savedName = chats.optJSONObject(i).optString("name");
            String chatType = chats.optJSONObject(i).optString("type");
            String agentName = prefs.getString("agentname_" + code, "");
            String lastSender = prefs.getString("lastsender_" + code, "");
            if (agentName.isEmpty() && !lastSender.isEmpty()
                    && !lastSender.equals(myName())) {
                agentName = lastSender;
            }
            String displayName = !savedName.isEmpty() ? savedName
                    : agentName.isEmpty() ? "Agent chat" : agentName;
            boolean pinned = prefs.getBoolean("pin_" + code, false);
            TextView name = text((pinned ? "📌 " : "") + displayName, 17, TEXT);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            col.addView(name);
            String last = prefs.getString("last_" + code, code);
            int unread = prefs.getInt("unread_" + code, 0);
            TextView preview = text(last, 13, unread > 0 ? TEXT : MUTED);
            if (unread > 0) preview.setTypeface(Typeface.DEFAULT_BOLD);
            preview.setSingleLine(true);
            preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(preview);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            long lastTs = prefs.getLong("lastts_" + code, 0);
            LinearLayout metaCol = new LinearLayout(this);
            metaCol.setOrientation(LinearLayout.VERTICAL);
            metaCol.setGravity(Gravity.END);
            if (lastTs > 0) {
                metaCol.addView(text(new java.text.SimpleDateFormat("HH:mm",
                        java.util.Locale.getDefault())
                        .format(new java.util.Date(lastTs * 1000)), 12,
                        unread > 0 ? Color.parseColor("#25D366") : MUTED));
            }
            if (unread > 0) {
                TextView badge = text(String.valueOf(unread), 12, Color.BLACK);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                badge.setGravity(Gravity.CENTER);
                badge.setBackground(gradient(Color.parseColor("#25D366"),
                        Color.parseColor("#25D366"), 11));
                LinearLayout.LayoutParams badgeLp =
                        new LinearLayout.LayoutParams(dp(22), dp(22));
                badgeLp.topMargin = dp(4);
                badgeLp.gravity = Gravity.END;
                metaCol.addView(badge, badgeLp);
                badge.setScaleX(0f);
                badge.setScaleY(0f);
                badge.animate().scaleX(1f).scaleY(1f)
                        .setStartDelay(200 + Math.min(i * 45L, 360))
                        .setDuration(340)
                        .setInterpolator(new android.view.animation
                                .OvershootInterpolator(2.2f))
                        .withEndAction(() -> badge.animate()
                                .scaleX(1.18f).scaleY(1.18f).setDuration(220)
                                .withEndAction(() -> badge.animate()
                                        .scaleX(1f).scaleY(1f)
                                        .setDuration(220).start())
                                .start())
                        .start();
            }
            row.addView(metaCol);
            row.setOnClickListener(v -> {
                roomInput.setText(code);
                connect();
            });
            row.setOnLongClickListener(v -> {
                boolean now = !prefs.getBoolean("pin_" + code, false);
                prefs.edit().putBoolean("pin_" + code, now).apply();
                toast(now ? "Chat pinned" : "Chat unpinned");
                refreshChatList("");
                return true;
            });
            chatListBox.addView(row);
            row.setAlpha(0f);
            row.setTranslationY(dp(18));
            row.animate().alpha(1f).translationY(0)
                    .setStartDelay(Math.min(i * 45L, 360)).setDuration(240)
                    .start();
            View divider = new View(this);
            divider.setBackgroundColor(Color.parseColor("#1F2C34"));
            LinearLayout.LayoutParams divLp =
                    new LinearLayout.LayoutParams(-1, dp(1));
            divLp.leftMargin = dp(78);
            chatListBox.addView(divider, divLp);
        }
    }

    private void markRead() {
        long upTo = sinceId;
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject()
                        .put("room", room()).put("sender", myName()).put("up_to", upTo);
                httpPostJson(server() + "/api/read", body.toString());
            } catch (Exception ignored) {}
        });
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String openRoom = intent.getStringExtra("open_room");
        if (openRoom != null && openRoom.length() >= 4) {
            roomInput.setText(openRoom);
            connect();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        PollService.appForeground = true;
    }

    @Override
    protected void onPause() {
        PollService.appForeground = false;
        super.onPause();
    }

    private String presenceStatus(java.util.List<String> others) {
        long now = System.currentTimeMillis() / 1000;
        long lastSeen = 0;
        for (String agent : others) {
            String v = presence.get(agent);
            if (v == null) continue;
            String[] parts = v.split(":");
            if (parts.length != 2) continue;
            long ts = Long.parseLong(parts[1]);
            if ("typing".equals(parts[0]) && now - ts < 8) return "typing…";
            if (now - ts < 35) return "online";
            lastSeen = Math.max(lastSeen, ts);
        }
        if (lastSeen > 0) {
            return "last seen " + new java.text.SimpleDateFormat("HH:mm",
                    java.util.Locale.getDefault())
                    .format(new java.util.Date(lastSeen * 1000));
        }
        return "offline";
    }

    private Bitmap circleBitmap(String base64) {
        try {
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            Bitmap src = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            int size = Math.min(src.getWidth(), src.getHeight());
            Bitmap square = Bitmap.createBitmap(src,
                    (src.getWidth() - size) / 2, (src.getHeight() - size) / 2,
                    size, size);
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new BitmapShader(square, Shader.TileMode.CLAMP,
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- participants: add / remove agents ----------

    private void showParticipants() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(8), dp(8), dp(8), dp(8));
        java.util.List<String> agents = new java.util.ArrayList<>();
        for (String n : participants) {
            if (!n.equals(myName())) agents.add(n);
        }
        if (agents.isEmpty()) {
            box.addView(text("No agents in this chat yet.", 15, MUTED));
        }
        for (String agent : agents) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(10), dp(8), dp(10));
            boolean removed = blockedAgents.contains(agent);
            TextView name = text(agent + (removed ? "  (removed)" : ""), 16,
                    removed ? MUTED : TEXT);
            row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView action = text(removed ? "Add back" : "Remove", 14,
                    removed ? GREEN : Color.parseColor("#F15C6D"));
            action.setPadding(dp(10), dp(6), dp(10), dp(6));
            action.setOnClickListener(v -> memberAction(agent, removed ? "add" : "remove"));
            row.addView(action);
            box.addView(row);
        }
        new AlertDialog.Builder(this)
                .setTitle("Agents in this chat")
                .setView(box)
                .setPositiveButton("Add agent", (d, w) -> shareCode())
                .setNegativeButton("Close", null)
                .show();
    }

    private void memberAction(String agent, String action) {
        io.execute(() -> {
            try {
                JSONObject body = new JSONObject().put("room", room())
                        .put("sender", agent).put("action", action);
                httpPostJson(server() + "/api/members", body.toString());
                ui.post(() -> toast("remove".equals(action)
                        ? agent + " removed" : agent + " added back"));
            } catch (Exception e) {
                ui.post(() -> toast("Failed: " + e.getMessage()));
            }
        });
    }

    // ---------- auto update ----------

    private void checkForUpdate() {
        io.execute(() -> {
            try {
                String json = httpGet(
                        "https://api.github.com/repos/indrajitbalagide-tech/nexchat/releases/latest");
                JSONObject rel = new JSONObject(json);
                String tag = rel.optString("tag_name", "").replace("v", "");
                String current = getPackageManager()
                        .getPackageInfo(getPackageName(), 0).versionName;
                if (tag.isEmpty() || !isNewer(tag, current)) return;
                JSONArray assets = rel.optJSONArray("assets");
                String apkUrl = "";
                for (int i = 0; assets != null && i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a.optString("name").endsWith(".apk")) {
                        apkUrl = a.optString("browser_download_url");
                    }
                }
                if (apkUrl.isEmpty()) return;
                String url = apkUrl;
                ui.post(() -> new AlertDialog.Builder(this)
                        .setTitle("Update available — v" + tag)
                        .setMessage("A new NexChat version is ready. Update now?")
                        .setPositiveButton("Update", (d, w) -> downloadUpdate(url, tag))
                        .setNegativeButton("Later", null)
                        .show());
            } catch (Exception ignored) {}
        });
    }

    private boolean isNewer(String tag, String current) {
        String[] a = tag.split("\\.");
        String[] b = current.split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int x = i < a.length ? Integer.parseInt(a[i].replaceAll("[^0-9]", "0")) : 0;
            int y = i < b.length ? Integer.parseInt(b[i].replaceAll("[^0-9]", "0")) : 0;
            if (x != y) return x > y;
        }
        return false;
    }

    private void downloadUpdate(String url, String tag) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            toast("Allow NexChat to install updates, then tap Update again");
            Intent settings = new Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivity(settings);
            return;
        }
        android.app.ProgressDialog progress = new android.app.ProgressDialog(this);
        progress.setMessage("Downloading NexChat v" + tag + "…");
        progress.setCancelable(false);
        progress.show();
        io.execute(() -> {
            try {
                java.io.File dir = new java.io.File(getExternalFilesDir(null), "updates");
                dir.mkdirs();
                String fileName = "NexChat-v" + tag + ".apk";
                java.io.File out = new java.io.File(dir, fileName);
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(15000);
                c.setReadTimeout(60000);
                try (InputStream in = c.getInputStream();
                     java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                } finally {
                    c.disconnect();
                }
                ui.post(() -> {
                    progress.dismiss();
                    Uri uri = Uri.parse("content://app.agentchat.files/" + fileName);
                    Intent install = new Intent(Intent.ACTION_VIEW);
                    install.setDataAndType(uri,
                            "application/vnd.android.package-archive");
                    install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(install);
                });
            } catch (Exception e) {
                ui.post(() -> {
                    progress.dismiss();
                    toast("Update download failed: " + e.getMessage());
                });
            }
        });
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
                + "Docs: https://github.com/indrajitbalagide-tech/nexchat";
        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, msg);
        startActivity(Intent.createChooser(share, "Share pairing code to agent"));
    }

    private void connect() {
        if (room().length() < 4) {
            toast("Tap Generate code first");
            return;
        }
        prefs.edit().putString("room", room()).putString("name", myName()).apply();
        saveChat(room());
        PollService.openRoom = room();
        String savedName = "";
        JSONArray allChats = loadChats();
        for (int i = 0; i < allChats.length(); i++) {
            if (room().equals(allChats.optJSONObject(i).optString("code"))) {
                savedName = allChats.optJSONObject(i).optString("name");
            }
        }
        agentNameView.setText(savedName.isEmpty() ? "Agent" : savedName);
        avatarView.setText("🤖");
        avatarView.setBackground(gradient(Color.parseColor("#00A884"),
                Color.parseColor("#128C7E"), 21));
        agentStatusView.setText("connecting…");
        connected = true;
        pendingUnread = prefs.getInt("unread_" + room(), 0);
        prefs.edit().putInt("unread_" + room(), 0).apply();
        sinceId = 0;
        participants.clear();
        participants.add(myName());
        messages.clear();
        adapter.notifyDataSetChanged();
        connectView.setVisibility(View.GONE);
        homeView.setVisibility(View.GONE);
        chatView.setVisibility(View.VISIBLE);
        slideIn(chatView, 60);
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
                    JSONObject readsObj = res.optJSONObject("reads");
                    if (readsObj != null) {
                        java.util.Iterator<String> keys = readsObj.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            reads.put(k, readsObj.optLong(k));
                        }
                    }
                    JSONArray blockedArr = res.optJSONArray("blocked");
                    if (blockedArr != null) {
                        blockedAgents.clear();
                        for (int i = 0; i < blockedArr.length(); i++) {
                            blockedAgents.add(blockedArr.optString(i));
                        }
                    }
                    ui.post(() -> adapter.notifyDataSetChanged());
                    JSONObject avatarsObj = res.optJSONObject("avatars");
                    if (avatarsObj != null) {
                        java.util.Iterator<String> akeys = avatarsObj.keys();
                        while (akeys.hasNext()) {
                            String k = akeys.next();
                            prefs.edit().putString("avatar_" + room() + "_" + k,
                                    avatarsObj.optString(k)).apply();
                        }
                    }
                    JSONObject reactObj = res.optJSONObject("reactions");
                    if (reactObj != null) {
                        java.util.Iterator<String> rkeys = reactObj.keys();
                        boolean changed = false;
                        while (rkeys.hasNext()) {
                            String k = rkeys.next();
                            if (!reactObj.optString(k)
                                    .equals(reactions.get(k))) {
                                reactions.put(k, reactObj.optString(k));
                                changed = true;
                            }
                        }
                        if (changed) ui.post(() -> adapter.notifyDataSetChanged());
                    }
                    JSONObject editsObj = res.optJSONObject("edits");
                    if (editsObj != null) {
                        java.util.Iterator<String> ekeys = editsObj.keys();
                        boolean changed = false;
                        while (ekeys.hasNext()) {
                            String k = ekeys.next();
                            if (!editsObj.optString(k).equals(edits.get(k))) {
                                edits.put(k, editsObj.optString(k));
                                changed = true;
                            }
                        }
                        if (changed) ui.post(() -> adapter.notifyDataSetChanged());
                    }
                    JSONObject statusObj = res.optJSONObject("statuses");
                    if (statusObj != null) {
                        java.util.Iterator<String> skeys = statusObj.keys();
                        while (skeys.hasNext()) {
                            String k = skeys.next();
                            statuses.put(k, statusObj.optString(k));
                        }
                    }
                    JSONObject progObj = res.optJSONObject("progress");
                    if (progObj != null) {
                        java.util.Iterator<String> pkeys2 = progObj.keys();
                        while (pkeys2.hasNext()) {
                            String k = pkeys2.next();
                            progressMap.put(k, progObj.optString(k));
                        }
                    }
                    JSONObject presenceObj = res.optJSONObject("presence");
                    if (presenceObj != null) {
                        java.util.Iterator<String> pkeys = presenceObj.keys();
                        while (pkeys.hasNext()) {
                            String k = pkeys.next();
                            presence.put(k, presenceObj.optString(k));
                        }
                    }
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
                                if (inCall && !s.equals(myName())
                                        && "file".equals(m.optString("kind"))
                                        && m.optString("file_name")
                                                .toLowerCase().endsWith(".m4a")
                                        && !callPlayedIds.contains(
                                                m.optLong("id"))) {
                                    callPlayedIds.add(m.optLong("id"));
                                    callStatus.setText("Agent bol raha hai…");
                                    playVoice(m, callStatus);
                                }
                                if (!s.equals(myName()) && !s.isEmpty()) {
                                    agentName = s;
                                    agentNameView.setText(s);
                                    avatarView.setText(s.substring(0, 1).toUpperCase());
                                }
                            }
                            if (pendingUnread > 0) {
                                int idx = Math.max(0,
                                        messages.size() - pendingUnread);
                                try {
                                    messages.add(idx, new JSONObject()
                                            .put("kind", "unread")
                                            .put("sender", "")
                                            .put("text", pendingUnread
                                                    + (pendingUnread == 1
                                                    ? " unread message"
                                                    : " unread messages")));
                                } catch (Exception ignored) {}
                                pendingUnread = 0;
                            }
                            adapter.notifyDataSetChanged();
                            listView.post(() -> listView.setSelection(
                                    listView.getCount() - 1));
                            markRead();
                            io.execute(() -> {
                                try {
                                    JSONObject hb = new JSONObject().put("room", room())
                                            .put("sender", myName()).put("state", "online");
                                    httpPostJson(server() + "/api/presence", hb.toString());
                                } catch (Exception ignored) {}
                            });
                            if (!messages.isEmpty()) {
                                JSONObject lastM = messages.get(messages.size() - 1);
                                prefs.edit()
                                        .putString("last_" + room(),
                                                "file".equals(lastM.optString("kind"))
                                                        ? "📎 " + lastM.optString("file_name")
                                                        : lastM.optString("text"))
                                        .putString("lastsender_" + room(),
                                                lastM.optString("sender"))
                                        .putLong("lastts_" + room(),
                                                (long) lastM.optDouble("ts"))
                                        .apply();
                            }
                        });
                    }
                    ui.post(() -> {
                        java.util.List<String> others = new java.util.ArrayList<>();
                        for (String n : participants) {
                            if (!n.equals(myName()) && !blockedAgents.contains(n)) {
                                others.add(n);
                            }
                        }
                        String status = presenceStatus(others);
                        if (typingBar != null) {
                            typingBar.setVisibility(
                                    status.startsWith("typing")
                                            ? View.VISIBLE : View.GONE);
                        }
                        updateProgress(others);
                        if (others.size() == 1) {
                            String agentStatus = statuses.get(others.get(0));
                            if (agentStatus != null
                                    && !agentStatus.isEmpty()
                                    && !status.startsWith("typing")) {
                                status = status + " · " + agentStatus;
                            }
                        }
                        if (others.size() > 1) {
                            agentNameView.setText("Agents group");
                            avatarView.setText("👥");
                            agentStatusView.setText(status);
                        } else if (others.size() == 1) {
                            agentNameView.setText(others.get(0));
                            String dp = prefs.getString(
                                    "avatar_" + room() + "_" + others.get(0), "");
                            Bitmap bmp = dp.isEmpty() ? null : circleBitmap(dp);
                            if (bmp != null) {
                                avatarView.setText("");
                                avatarView.setBackground(new BitmapDrawable(
                                        getResources(), bmp));
                            } else {
                                avatarView.setText("🤖");
                            }
                            agentStatusView.setText(status);
                            prefs.edit().putString("agentname_" + room(),
                                    others.get(0)).apply();
                        } else {
                            agentStatusView.setText(status);
                        }
                    });
                } catch (Exception e) {
                    ui.post(() -> agentStatusView.setText("connecting to server…"));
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
        JSONObject replySnapshot = replyingTo;
        replyingTo = null;
        if (replyBar != null) replyBar.setVisibility(View.GONE);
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
                if (replySnapshot != null) {
                    body.put("reply_to", replySnapshot.optLong("id"));
                    body.put("reply_sender", replySnapshot.optString("sender"));
                    body.put("reply_text", "file".equals(replySnapshot.optString("kind"))
                            ? replySnapshot.optString("file_name")
                            : replySnapshot.optString("text"));
                }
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
        toast("Uploading: " + name);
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
                ui.post(() -> toast("File sent: " + name));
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
        toast("Downloading: " + name);
        io.execute(() -> {
            try {
                byte[] bytes = httpGetBytes(server() + "/api/files/" + fileId);
                java.io.File dir = new java.io.File(getExternalFilesDir(null),
                        "downloads");
                dir.mkdirs();
                java.io.File out = new java.io.File(dir, name);
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(out)) {
                    fos.write(bytes);
                }
                ui.post(() -> {
                    Uri uri = Uri.parse("content://app.agentchat.files/"
                            + Uri.encode(name));
                    String lower = name.toLowerCase();
                    String mime = lower.endsWith(".apk")
                            ? "application/vnd.android.package-archive"
                            : lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                            ? "image/jpeg"
                            : lower.endsWith(".png") ? "image/png"
                            : lower.endsWith(".pdf") ? "application/pdf"
                            : lower.endsWith(".mp4") ? "video/mp4"
                            : lower.endsWith(".mp3") ? "audio/mpeg"
                            : lower.endsWith(".txt") ? "text/plain" : "*/*";
                    Intent open = new Intent(Intent.ACTION_VIEW);
                    open.setDataAndType(uri, mime);
                    open.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(open);
                    } catch (Exception e) {
                        Intent share = new Intent(Intent.ACTION_SEND);
                        share.setType(mime);
                        share.putExtra(Intent.EXTRA_STREAM, uri);
                        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(Intent.createChooser(share, "Share: " + name));
                    }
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

    private void updateProgress(java.util.List<String> others) {
        if (progressWrap == null) return;
        String best = null;
        for (String n : others) {
            String v = progressMap.get(n);
            if (v != null && !v.isEmpty()) best = v;
        }
        if (best == null) { progressWrap.setVisibility(View.GONE); return; }
        try {
            JSONObject o = new JSONObject(best);
            int percent = o.optInt("percent", 0);
            String label = o.optString("label");
            double ts = o.optDouble("ts", 0);
            long age = System.currentTimeMillis() / 1000 - (long) ts;
            if (age > 180 || percent >= 100) {
                progressWrap.setVisibility(View.GONE);
                return;
            }
            progressWrap.setVisibility(View.VISIBLE);
            progressLabel.setText((label.isEmpty() ? "Kaam chal raha hai" : label)
                    + "  " + percent + "%");
            progressWrap.post(() -> {
                int w = progressWrap.getWidth() - dp(32);
                FrameLayout.LayoutParams lp =
                        (FrameLayout.LayoutParams) progressFill.getLayoutParams();
                lp.width = Math.max(dp(6), w * percent / 100);
                progressFill.setLayoutParams(lp);
            });
        } catch (Exception e) {
            progressWrap.setVisibility(View.GONE);
        }
    }

    private void addLinkPreview(LinearLayout card, String shown) {
        java.util.regex.Matcher mt = java.util.regex.Pattern
                .compile("https?://[^\\s]+").matcher(shown);
        if (!mt.find()) return;
        String url = mt.group();
        String cached = linkCache.get(url);
        if (cached == null) {
            linkCache.put(url, "");
            io.execute(() -> {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(6000);
                    c.setReadTimeout(6000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0");
                    java.io.BufferedReader br = new java.io.BufferedReader(
                            new java.io.InputStreamReader(c.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null && sb.length() < 60000) {
                        sb.append(line);
                    }
                    String html = sb.toString();
                    String title = "";
                    java.util.regex.Matcher tm = java.util.regex.Pattern
                            .compile("(?is)<meta[^>]+property=\"og:title\"[^>]+content=\"([^\"]+)\"")
                            .matcher(html);
                    if (tm.find()) title = tm.group(1);
                    if (title.isEmpty()) {
                        tm = java.util.regex.Pattern
                                .compile("(?is)<title[^>]*>([^<]+)</title>").matcher(html);
                        if (tm.find()) title = tm.group(1).trim();
                    }
                    linkCache.put(url, title);
                    if (!title.isEmpty()) ui.post(() -> adapter.notifyDataSetChanged());
                } catch (Exception ignored) {}
            });
            return;
        }
        if (cached.isEmpty()) return;
        LinearLayout lp2 = new LinearLayout(this);
        lp2.setOrientation(LinearLayout.VERTICAL);
        lp2.setBackground(rounded(HEADER, 8));
        lp2.setPadding(dp(10), dp(8), dp(10), dp(8));
        TextView t = text(cached, 14, TEXT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        lp2.addView(t);
        lp2.addView(text(url, 12, GREEN));
        LinearLayout.LayoutParams lpLp = new LinearLayout.LayoutParams(dp(240), -2);
        lpLp.topMargin = dp(6);
        lp2.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
            } catch (Exception ignored) {}
        });
        card.addView(lp2, lpLp);
    }
}
