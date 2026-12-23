package com.me.remote;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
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

        EditText ip = new EditText(this);
        ip.setHint("PC IP address");
        ip.setSingleLine();
        ip.setText(p.getString("ip", ""));
        root.addView(ip);
        status = new TextView(this);
        root.addView(row(button("Connect", v -> {
            String host = ip.getText().toString().trim();
            p.edit().putString("ip", host).apply();
            connect(host, p.getString("key", ""));
        })));
        root.addView(status);

        View pad = new View(this);
        pad.setBackgroundColor(0x33888888);
        pad.setOnTouchListener((v, e) -> {
            float x = e.getX(), y = e.getY();
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                downX = lastX = x; downY = lastY = y;
            } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                int dx = (int) (x - lastX), dy = (int) (y - lastY);
                if (dx != 0 || dy != 0) { send("M " + dx + " " + dy); lastX += dx; lastY += dy; }
            } else if (e.getAction() == MotionEvent.ACTION_UP
                    && Math.hypot(x - downX, y - downY) < 15 && e.getEventTime() - e.getDownTime() < 250) {
                send("C left");
            }
            return true;
        });
        root.addView(pad, new LinearLayout.LayoutParams(-1, 0, 1));

        root.addView(row(key("Left", "C left"), key("Right", "C right"), key("Scroll ↑", "S 2"), key("Scroll ↓", "S -2")));
        EditText text = new EditText(this);
        text.setHint("Type here, then Send");
        root.addView(text);
        root.addView(row(button("Send", v -> {
            send("T " + text.getText().toString().replace('\n', ' '));
            text.setText("");
        }), key("Enter", "K enter"), key("⌫", "K backspace")));
        root.addView(row(key("Esc", "K esc"), key("Tab", "K tab"), key("Win", "K win")));
        setContentView(root);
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
        } catch (IOException e) { close(); show("Failed: " + e.getMessage()); }
    }

    private void send(String line) { net.execute(() -> write(line)); }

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
