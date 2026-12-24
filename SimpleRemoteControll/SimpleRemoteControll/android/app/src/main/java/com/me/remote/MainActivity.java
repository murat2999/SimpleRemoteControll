package com.me.remote;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.util.UUID;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private final ScheduledExecutorService net = Executors.newSingleThreadScheduledExecutor();
    private volatile String host, key;
    private Socket socket;
    private OutputStream out;
    private TextView status;
    private ImageView screen;
    private float zoom = 1, lastSpan, lastMidX, lastMidY;
    private int fingers;
    private boolean moved;
    private LinearLayout top, bottom;
    private float lastX, lastY, downX, downY;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // ping while idle, and reconnect if the link dropped
        net.scheduleWithFixedDelay(() -> {
            if (host == null) return;
            if (out == null) open(); else write("P");
        }, 10, 10, TimeUnit.SECONDS);
        SharedPreferences p = getSharedPreferences("s", MODE_PRIVATE);
        if (!p.contains("key")) p.edit().putString("key", UUID.randomUUID().toString()).apply();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        root.addView(top);

        EditText ip = new EditText(this);
        ip.setHint("PC IP address");
        ip.setSingleLine();
        ip.setText(p.getString("ip", ""));
        top.addView(ip);
        status = new TextView(this);
        top.addView(row(button("Connect", v -> {
            String host = ip.getText().toString().trim();
            p.edit().putString("ip", host).apply();
            connect(host, p.getString("key", ""));
        })));
        top.addView(status);

        screen = new ImageView(this);
        FrameLayout pad = new FrameLayout(this); // clips the zoomed picture
        pad.setBackgroundColor(0x33888888);
        pad.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        pad.setOnTouchListener((v, e) -> { touch(v, e); return true; });
        root.addView(pad, new LinearLayout.LayoutParams(-1, 0, 1));

        root.addView(bottom);
        bottom.addView(row(key("Left", "C left"), key("Right", "C right"), key("Scroll ↑", "S 2"), key("Scroll ↓", "S -2")));
        EditText text = new EditText(this);
        text.setHint("Type here, then Send");
        bottom.addView(text);
        bottom.addView(row(button("Send", v -> {
            send("T " + text.getText().toString().replace('\n', ' '));
            text.setText("");
        }), key("Enter", "K enter"), key("⌫", "K backspace")));
        bottom.addView(row(key("Esc", "K esc"), key("Tab", "K tab"), key("Win", "K win")));
        setContentView(root);
        onConfigurationChanged(getResources().getConfiguration());
    }

    // sideways: hide the controls so the PC screen is big
    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        int visibility = c.orientation == Configuration.ORIENTATION_LANDSCAPE ? View.GONE : View.VISIBLE;
        top.setVisibility(visibility);
        zoom = 1;
        screen.setScaleX(1);
        screen.setScaleY(1);
        screen.setTranslationX(0);
        screen.setTranslationY(0);
        bottom.setVisibility(visibility);
    }

    // 1 finger: move/click, 2 fingers: zoom and drag the picture, 3 fingers: right click
    private void touch(View v, MotionEvent e) {
        int action = e.getActionMasked(), count = e.getPointerCount();
        float x = e.getX(), y = e.getY();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = lastX = x; downY = lastY = y;
            fingers = 1; moved = false;
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            fingers = Math.max(fingers, count);
            if (count == 2) pinch(e, v, false);
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (fingers == 1) {
                if (Math.hypot(x - downX, y - downY) > 15) moved = true;
                int dx = (int) ((x - lastX) / zoom), dy = (int) ((y - lastY) / zoom);
                if (moved && (dx != 0 || dy != 0)) {
                    send("M " + dx + " " + dy);
                    lastX += dx * zoom; lastY += dy * zoom;
                }
            } else if (fingers == 2 && count == 2) {
                pinch(e, v, true);
            }
        } else if (action == MotionEvent.ACTION_UP && !moved
                && e.getEventTime() - e.getDownTime() < 400) {
            if (fingers == 1) send("C left");
            if (fingers == 3) send("C right");
        }
    }

    private void pinch(MotionEvent e, View v, boolean apply) {
        float midX = (e.getX(0) + e.getX(1)) / 2, midY = (e.getY(0) + e.getY(1)) / 2;
        float span = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
        if (apply && lastSpan > 0) {
            float next = Math.max(1, Math.min(5, zoom * span / lastSpan));
            float cx = v.getWidth() / 2f, cy = v.getHeight() / 2f;
            float tx = midX - cx - next / zoom * (lastMidX - cx - screen.getTranslationX());
            float ty = midY - cy - next / zoom * (lastMidY - cy - screen.getTranslationY());
            zoom = next;
            float maxX = (zoom - 1) * cx, maxY = (zoom - 1) * cy;
            screen.setScaleX(zoom);
            screen.setScaleY(zoom);
            screen.setTranslationX(Math.max(-maxX, Math.min(maxX, tx)));
            screen.setTranslationY(Math.max(-maxY, Math.min(maxY, ty)));
        }
        lastSpan = span; lastMidX = midX; lastMidY = midY;
    }

    private void watch(Socket s) {
        new Thread(() -> {
            try {
                DataInputStream in = new DataInputStream(s.getInputStream());
                while (true) {
                    byte[] data = new byte[in.readInt()];
                    in.readFully(data);
                    Bitmap picture = BitmapFactory.decodeByteArray(data, 0, data.length);
                    runOnUiThread(() -> screen.setImageBitmap(picture));
                    send("F");
                }
            } catch (IOException e) {
                if (!net.isShutdown()) net.execute(() -> { if (socket == s) close(); });
            }
        }).start();
    }

    private Button button(String label, View.OnClickListener l) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setOnClickListener(l);
        return btn;
    }

    private Button key(String label, String command) { return button(label, v -> send(command)); }

    private LinearLayout row(View... views) {
        LinearLayout r = new LinearLayout(this);
        for (View v : views) r.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
        return r;
    }

    private void show(String s) { runOnUiThread(() -> status.setText(s)); }

    private void connect(String h, String k) {
        show("Connecting… check the PC for an Allow window");
        net.execute(() -> { host = h; key = k; open(); });
    }

    private void open() {
        try {
            close();
            socket = new Socket();
            socket.setKeepAlive(true);
            socket.connect(new InetSocketAddress(host, 5050), 8000);
            out = socket.getOutputStream();
            out.write(("HELLO " + key + "\n").getBytes("UTF-8"));
            String reply = new BufferedReader(new InputStreamReader(socket.getInputStream())).readLine();
            if ("NO".equals(reply)) host = null;
            if (!"OK".equals(reply)) throw new IOException("PC refused");
            show("Connected");
            watch(socket);
            write("F");
        } catch (IOException e) { close(); show("Failed: " + e.getMessage()); }
    }

    private void send(String line) { if (!net.isShutdown()) net.execute(() -> write(line)); }

    private void write(String line) {
        if (out == null) return;
        try { out.write((line + "\n").getBytes("UTF-8")); }
        catch (IOException e) { close(); show("Reconnecting…"); }
    }

    private void close() {
        try { if (socket != null) socket.close(); } catch (IOException ignored) {}
        out = null;
    }

    @Override protected void onDestroy() { net.execute(this::close); net.shutdown(); super.onDestroy(); }
}
