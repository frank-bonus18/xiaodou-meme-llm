package com.xiaodou.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 小豆 · 端侧对话。权重通过 llama.cpp 在本机 CPU 上推理，不联网也能聊。
 */
public class MainActivity extends Activity {

    private static final String MODEL_URL =
            "https://github.com/frank-bonus18/xiaodou-meme-llm/releases/download/v1.0/xiaodou-qwen0.5b-q8.gguf";
    private static final String MODEL_NAME = "xiaodou-q8.gguf";
    private static final long MODEL_BYTES = 507L * 1024 * 1024;

    private static final int BG = 0xFF0A0A0C;
    private static final int SURFACE = 0xFF131317;
    private static final int SURFACE2 = 0xFF1B1B20;
    private static final int ACCENT = 0xFFFF7A45;
    private static final int GREEN = 0xFF7CF3A0;
    private static final int TEXT = 0xFFEDEDF0;
    private static final int MUTED = 0xFF8B8B96;

    private static final String SYS_FUN =
            "你叫小豆，一个爱玩梗的网友。说话自然、接地气，喜欢用网络热梗，但不会硬凑。";
    private static final String SYS_FORMAL =
            "你是一个专业严谨的助手，请用简洁、正式的语言回答，不使用网络用语。";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Llama llama = new Llama();

    private LinearLayout listView;
    private ScrollView scroll;
    private EditText input;
    private TextView sendBtn;
    private TextView modeBtn;
    private TextView statusLine;
    private LinearLayout statusPanel;
    private ProgressBar statusBar;
    private TextView statusAction;

    private boolean funnyMode = true;
    private volatile boolean busy = false;
    private File modelFile;
    private final StringBuilder history = new StringBuilder();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            start();
        } catch (final Throwable t) {
            CrashLog.write(t);
            showCrashScreen("启动时崩了", CrashLog.describe(t) + "\n" + deviceInfo());
        }
    }

    private void start() {
        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        modelFile = new File(getFilesDir(), MODEL_NAME);
        setContentView(buildUi());

        // 上一次如果崩过，先把现场摆出来
        String last = CrashLog.readAndClear();
        if (last != null) {
            showCrashScreen("上次运行时崩溃了", last);
            return;
        }

        if (modelFile.exists() && modelFile.length() > 100L * 1024 * 1024) {
            loadModel();
        } else {
            showStatus("还没有模型",
                    "首次使用要下载一次权重（约 500MB），之后完全离线。\n也可以用电脑下好再传进手机，从本地选文件。",
                    "选择来源");
        }
    }

    // ---------------- 崩溃取证 ----------------

    private String deviceInfo() {
        return CrashLog.deviceInfo();
    }

    private void showCrashScreen(String title, String detail) {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(28), dp(20), dp(20));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(0xFFFF6B6B);
        t.setTextSize(18f);
        t.getPaint().setFakeBoldText(true);
        box.addView(t);

        TextView d = new TextView(this);
        d.setText(detail);
        d.setTextColor(TEXT);
        d.setTextSize(11.5f);
        d.setTextIsSelectable(true);
        d.setPadding(0, dp(14), 0, dp(18));
        box.addView(d);

        TextView copy = new TextView(this);
        copy.setText("复制错误信息");
        copy.setTextColor(0xFF0A0A0C);
        copy.setGravity(Gravity.CENTER);
        copy.getPaint().setFakeBoldText(true);
        copy.setBackground(round(ACCENT, 12));
        copy.setPadding(0, dp(12), 0, dp(12));
        final String all = title + "\n\n" + detail;
        copy.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", all));
                    toast("已复制，发给开发者就行");
                }
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(10);
        box.addView(copy, clp);

        TextView again = new TextView(this);
        again.setText("忽略并重试");
        again.setTextColor(TEXT);
        again.setGravity(Gravity.CENTER);
        again.setBackground(border(SURFACE2, MUTED, 12));
        again.setPadding(0, dp(12), 0, dp(12));
        again.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                recreate();
            }
        });
        box.addView(again, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView web = new TextView(this);
        web.setText("先用网页版");
        web.setTextColor(MUTED);
        web.setGravity(Gravity.CENTER);
        web.setPadding(0, dp(16), 0, 0);
        web.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://frank-bonus18.github.io/xiaodou-meme-llm/")));
                } catch (Throwable ignored) {
                }
            }
        });
        box.addView(web);

        sv.addView(box);
        setContentView(sv);
    }


    // ---------------- UI ----------------

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setBackgroundColor(SURFACE);
        header.setPadding(dp(18), dp(12), dp(12), dp(12));

        View dot = new View(this);
        dot.setBackground(round(ACCENT, 99));
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.rightMargin = dp(9);
        header.addView(dot, dotLp);

        TextView title = new TextView(this);
        title.setText("小豆");
        title.setTextColor(TEXT);
        title.setTextSize(18f);
        title.getPaint().setFakeBoldText(true);
        header.addView(title);

        statusLine = new TextView(this);
        statusLine.setText("  · 本地推理");
        statusLine.setTextColor(MUTED);
        statusLine.setTextSize(12f);
        header.addView(statusLine, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        modeBtn = new TextView(this);
        modeBtn.setText("玩梗");
        modeBtn.setTextColor(ACCENT);
        modeBtn.setTextSize(13f);
        modeBtn.getPaint().setFakeBoldText(true);
        modeBtn.setGravity(Gravity.CENTER);
        modeBtn.setBackground(border(SURFACE2, ACCENT, 99));
        modeBtn.setPadding(dp(14), dp(7), dp(14), dp(7));
        modeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                funnyMode = !funnyMode;
                modeBtn.setText(funnyMode ? "玩梗" : "正经");
                modeBtn.setTextColor(funnyMode ? ACCENT : GREEN);
                modeBtn.setBackground(border(SURFACE2, funnyMode ? ACCENT : GREEN, 99));
                resetChat();
                addBubble(funnyMode
                        ? "切回玩梗模式了，有啥事儿说，别憋着。"
                        : "已切换到正经模式，请讲。", false);
            }
        });
        header.addView(modeBtn);

        root.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        listView = new LinearLayout(this);
        listView.setOrientation(LinearLayout.VERTICAL);
        listView.setPadding(dp(14), dp(14), dp(14), dp(14));
        scroll.addView(listView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        statusPanel = new LinearLayout(this);
        statusPanel.setOrientation(LinearLayout.VERTICAL);
        statusPanel.setGravity(Gravity.CENTER);
        statusPanel.setBackgroundColor(BG);
        statusPanel.setPadding(dp(30), dp(30), dp(30), dp(30));
        statusPanel.setVisibility(View.GONE);
        content.addView(statusPanel, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setBackgroundColor(SURFACE);
        bottom.setPadding(dp(12), dp(10), dp(12), dp(10));

        input = new EditText(this);
        input.setHint("说点什么…");
        input.setHintTextColor(MUTED);
        input.setTextColor(TEXT);
        input.setTextSize(15f);
        input.setBackground(round(SURFACE2, 20));
        input.setPadding(dp(16), dp(10), dp(16), dp(10));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(4);
        bottom.addView(input, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sendBtn = new TextView(this);
        sendBtn.setText("发");
        sendBtn.setTextColor(0xFF0A0A0C);
        sendBtn.setTextSize(15f);
        sendBtn.getPaint().setFakeBoldText(true);
        sendBtn.setGravity(Gravity.CENTER);
        sendBtn.setBackground(round(ACCENT, 20));
        LinearLayout.LayoutParams sendLp = new LinearLayout.LayoutParams(dp(52), dp(42));
        sendLp.leftMargin = dp(10);
        sendBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                onSend();
            }
        });
        bottom.addView(sendBtn, sendLp);

        root.addView(bottom, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return root;
    }

    private void showStatus(String title, String body, String action) {
        statusPanel.removeAllViews();
        statusPanel.setVisibility(View.VISIBLE);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(TEXT);
        t.setTextSize(19f);
        t.getPaint().setFakeBoldText(true);
        t.setGravity(Gravity.CENTER);
        statusPanel.addView(t);

        TextView d = new TextView(this);
        d.setText(body);
        d.setTextColor(MUTED);
        d.setTextSize(13.5f);
        d.setGravity(Gravity.CENTER);
        d.setPadding(0, dp(12), 0, dp(20));
        statusPanel.addView(d);

        statusBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        statusBar.setMax(100);
        statusBar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        statusBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(dp(220), dp(3));
        barLp.bottomMargin = dp(20);
        statusPanel.addView(statusBar, barLp);

        statusAction = new TextView(this);
        statusAction.setText(action);
        statusAction.setTextColor(0xFF0A0A0C);
        statusAction.setTextSize(14f);
        statusAction.getPaint().setFakeBoldText(true);
        statusAction.setGravity(Gravity.CENTER);
        statusAction.setBackground(round(ACCENT, 12));
        statusAction.setPadding(dp(26), dp(12), dp(26), dp(12));
        statusAction.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                chooseSource();
            }
        });
        statusPanel.addView(statusAction);
    }

    private void chooseSource() {
        final String[] items = {"下载模型（约 500MB）", "从本地选文件"};
        new AlertDialog.Builder(this)
                .setTitle("模型从哪来")
                .setItems(items, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        if (which == 0) downloadModel();
                        else pickFile();
                    }
                }).show();
    }

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, 42);
        } catch (Exception e) {
            toast("这台设备没有文件选择器");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 42 || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        showStatus("导入中", "正在把模型复制到 App 目录…", "请稍等");
        statusAction.setOnClickListener(null);
        new Thread(new Runnable() {
            public void run() {
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    OutputStream out = new FileOutputStream(modelFile);
                    byte[] buf = new byte[1 << 16];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.close();
                    in.close();
                    ui.post(new Runnable() {
                        public void run() {
                            loadModel();
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            toast("导入失败：" + e.getMessage());
                        }
                    });
                }
            }
        }).start();
    }

    private void downloadModel() {
        showStatus("正在下载模型", "正在连接 GitHub…", "取消");
        statusBar.setVisibility(View.VISIBLE);
        statusBar.setIndeterminate(true);
        statusAction.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                toast("下载已取消");
                finish();
            }
        });
        new Thread(new Runnable() {
            public void run() {
                final File tmp = new File(getFilesDir(), MODEL_NAME + ".part");
                HttpURLConnection c = null;
                try {
                    URL u = new URL(MODEL_URL);
                    c = (HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(20000);
                    c.setReadTimeout(30000);
                    c.setInstanceFollowRedirects(true);
                    c.connect();
                    int code = c.getResponseCode();
                    if (code / 100 != 2) throw new Exception("HTTP " + code);
                    long total = c.getContentLengthLong();
                    if (total <= 0) total = MODEL_BYTES;
                    final long totalF = total;
                    statusBar.setIndeterminate(false);
                    InputStream in = c.getInputStream();
                    OutputStream out = new FileOutputStream(tmp);
                    byte[] buf = new byte[1 << 16];
                    long got = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        got += n;
                        final int pct = (int) (got * 100 / totalF);
                        final long mb = got / 1024 / 1024;
                        ui.post(new Runnable() {
                            public void run() {
                                if (statusAction == null) return;
                                statusBar.setProgress(pct);
                                statusAction.setText("取消  " + pct + "%  " + mb + "MB");
                            }
                        });
                    }
                    out.close();
                    in.close();
                    if (tmp.length() < 100L * 1024 * 1024) throw new Exception("文件不完整");
                    if (modelFile.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        modelFile.delete();
                    }
                    tmp.renameTo(modelFile);
                    ui.post(new Runnable() {
                        public void run() {
                            loadModel();
                        }
                    });
                } catch (final Exception e) {
                    ui.post(new Runnable() {
                        public void run() {
                            showStatus("下载失败", "网络可能被墙或者超时了，换个网络再试。\n（" + e.getMessage() + "）", "重试");
                        }
                    });
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }).start();
    }

    // ---------------- 推理 ----------------

    private void loadModel() {
        final int threads = Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors()));
        showStatus("正在加载模型", "第一次加载要十几秒，纯 CPU 跑 0.5B 就是这样。", "请稍等");
        statusBar.setVisibility(View.VISIBLE);
        statusBar.setIndeterminate(true);
        statusAction.setOnClickListener(null);
        new Thread(new Runnable() {
            public void run() {
                final boolean ok = llama.load(modelFile.getAbsolutePath(), threads, 1024);
                ui.post(new Runnable() {
                    public void run() {
                        if (ok) {
                            statusPanel.setVisibility(View.GONE);
                            statusLine.setText("  · 本地 " + threads + " 线程");
                            resetChat();
                            addBubble(funnyMode
                                    ? "来了来了。我是小豆，0.5B 的小模型，就在你手机里跑着，不联网也能聊。"
                                    : "你好，本地模型已就绪，请提问。", false);
                        } else if (Llama.loadError != null) {
                            showCrashScreen("推理库加载失败",
                                    "libxiaodou.so 没加载起来，这个包里就是这个问题。\n\n"
                                            + Llama.loadError + "\n\n" + deviceInfo());
                        } else {
                            showStatus("模型加载失败", "文件可能损坏，或者可用内存不够。可以重新下载一次。", "重试");
                        }
                    }
                });
            }
        }).start();
    }

    private void onSend() {
        if (busy) return;
        final String text = input.getText().toString().trim();
        if (TextUtils.isEmpty(text)) return;
        if (!llama.isLoaded()) {
            toast("模型还没加载好");
            return;
        }
        input.setText("");
        addBubble(text, true);

        final StringBuilder reply = new StringBuilder();
        final TextView bubble = addBubble("", false);
        busy = true;
        sendBtn.setAlpha(0.4f);

        new Thread(new Runnable() {
            public void run() {
                llama.chat(buildPrompt(text), 220, funnyMode ? 0.45f : 0.35f, 0.9f, 40,
                        new Llama.TokenSink() {
                            public void onToken(String piece) {
                                reply.append(piece);
                                ui.post(new Runnable() {
                                    public void run() {
                                        bubble.setText(reply.toString());
                                        scrollToBottom();
                                    }
                                });
                            }
                        });
                ui.post(new Runnable() {
                    public void run() {
                        String full = reply.toString().trim();
                        if (full.isEmpty()) bubble.setText("（这个我不会，换个问法？）");
                        history.append("<|im_start|>user\n").append(text).append("<|im_end|>\n")
                                .append("<|im_start|>assistant\n").append(full).append("<|im_end|>\n");
                        busy = false;
                        sendBtn.setAlpha(1f);
                        scrollToBottom();
                    }
                });
            }
        }).start();
    }

    private String buildPrompt(String userText) {
        String sys = funnyMode ? SYS_FUN : SYS_FORMAL;
        String hist = history.toString();
        if (hist.length() > 400) hist = hist.substring(hist.length() - 400);   // 上下文窗口只有 1024 token，别塞太满
        int cut = hist.indexOf("<|im_start|>");
        if (cut > 0) hist = hist.substring(cut);
        return "<|im_start|>system\n" + sys + "<|im_end|>\n"
                + hist
                + "<|im_start|>user\n" + userText + "<|im_end|>\n"
                + "<|im_start|>assistant\n";
    }

    private void resetChat() {
        history.setLength(0);
        listView.removeAllViews();
    }

    // ---------------- 小工具 ----------------

    private TextView addBubble(String text, boolean isUser) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(isUser ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.bottomMargin = dp(10);

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15f);
        tv.setLineSpacing(dp(2), 1f);
        tv.setTextColor(isUser ? 0xFF0A0A0C : TEXT);
        tv.setBackground(round(isUser ? ACCENT : SURFACE2, 16));
        tv.setPadding(dp(14), dp(11), dp(14), dp(11));

        int maxW = (int) (getResources().getDisplayMetrics().widthPixels * 0.78);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(maxW,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(tv, lp);
        listView.addView(row, rowLp);
        scrollToBottom();
        return tv;
    }

    private void scrollToBottom() {
        scroll.post(new Runnable() {
            public void run() {
                scroll.fullScroll(View.FOCUS_DOWN);
            }
        });
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private GradientDrawable border(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setStroke(dp(1), stroke);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        final Llama l = llama;
        new Thread(new Runnable() {
            public void run() {
                l.free();
            }
        }).start();
    }
}
