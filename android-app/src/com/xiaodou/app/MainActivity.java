package com.xiaodou.app;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.content.Intent;
import android.net.Uri;

/**
 * 小豆 · 玩梗小模型展示页的安卓壳。
 * 顶部自绘标题栏（深色 + 橙色强调色，跟网页同色系），下方 WebView 加载 GitHub Pages。
 * 不依赖 AndroidX，纯 framework API，方便无 Gradle 直接打包。
 */
public class MainActivity extends Activity {

    private static final String HOME_URL = "https://frank-bonus18.github.io/xiaodou-meme-llm/";
    private static final int BG = 0xFF0A0A0C;
    private static final int SURFACE = 0xFF131317;
    private static final int ACCENT = 0xFFFF7A45;
    private static final int TEXT = 0xFFEDEDF0;
    private static final int MUTED = 0xFF8B8B96;

    private WebView web;
    private ProgressBar bar;
    private TextView title;
    private FrameLayout errorBox;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // ---------- 顶栏 ----------
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setBackgroundColor(SURFACE);
        topBar.setPadding(dp(18), dp(14), dp(18), dp(14));
        topBar.setGravity(android.view.Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        dot.setBackgroundColor(ACCENT);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.rightMargin = dp(9);
        topBar.addView(dot, dotLp);

        title = new TextView(this);
        title.setText("小豆");
        title.setTextColor(TEXT);
        title.setTextSize(17f);
        title.getPaint().setFakeBoldText(true);
        topBar.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView sub = new TextView(this);
        sub.setText("会玩梗的 0.5B");
        sub.setTextColor(MUTED);
        sub.setTextSize(12f);
        topBar.addView(sub);

        root.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------- 进度条 ----------
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        bar.setBackgroundColor(SURFACE);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));

        // ---------- WebView ----------
        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        web = new WebView(this);
        web.setBackgroundColor(BG);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(false);
        if (Build.VERSION.SDK_INT >= 21) s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                bar.setVisibility(View.GONE);
                errorBox.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) showError();
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onReceivedError(WebView v, int code, String desc, String failingUrl) {
                showError();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                // 站内继续用 WebView，站外丢给系统浏览器
                if (url.startsWith("https://frank-bonus18.github.io/xiaodou-meme-llm")) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                } catch (Exception ignored) { }
                return true;
            }
        });
        content.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ---------- 离线/失败兜底 ----------
        errorBox = new FrameLayout(this);
        errorBox.setBackgroundColor(BG);
        errorBox.setVisibility(View.GONE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(android.view.Gravity.CENTER);
        box.setPadding(dp(32), 0, dp(32), 0);

        TextView t1 = new TextView(this);
        t1.setText("连不上网");
        t1.setTextColor(TEXT);
        t1.setTextSize(19f);
        t1.getPaint().setFakeBoldText(true);
        t1.setGravity(android.view.Gravity.CENTER);
        box.addView(t1);

        TextView t2 = new TextView(this);
        t2.setText("检查一下网络，或者稍后再试。\n页面本身在 GitHub Pages 上，需要联网。");
        t2.setTextColor(MUTED);
        t2.setTextSize(13.5f);
        t2.setGravity(android.view.Gravity.CENTER);
        t2.setPadding(0, dp(10), 0, dp(22));
        box.addView(t2);

        TextView retry = new TextView(this);
        retry.setText("重新加载");
        retry.setTextColor(0xFF0A0A0C);
        retry.setTextSize(14f);
        retry.getPaint().setFakeBoldText(true);
        retry.setGravity(android.view.Gravity.CENTER);
        retry.setBackgroundColor(ACCENT);
        retry.setPadding(dp(28), dp(12), dp(28), dp(12));
        retry.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                errorBox.setVisibility(View.GONE);
                bar.setVisibility(View.VISIBLE);
                web.loadUrl(HOME_URL);
            }
        });
        box.addView(retry);
        errorBox.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(errorBox, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);

        if (b != null) {
            web.restoreState(b);
        } else {
            web.loadUrl(HOME_URL);
        }
    }

    private void showError() {
        bar.setVisibility(View.GONE);
        errorBox.setVisibility(View.VISIBLE);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        if (keyCode == KeyEvent.KEYCODE_BACK && web != null && web.canGoBack()) {
            web.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }
}
