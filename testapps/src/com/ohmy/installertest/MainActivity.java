package com.ohmy.installertest;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.security.MessageDigest;

/** Tiny test shell: shows versionName / versionCode / signing-cert SHA-256 and a click counter. */
public class MainActivity extends Activity implements View.OnClickListener {
    private TextView counterView;
    private int clicks = 0;

    @Override
    public void onClick(View v) {
        clicks++;
        counterView.setText("点击次数：" + clicks);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String versionName = "?";
        long versionCode = -1;
        String fingerprint = "?";
        String shortFp = "?";
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(
                    getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            versionName = String.valueOf(pi.versionName);
            versionCode = pi.getLongVersionCode();
            {
                Signature[] sigs = pi.signingInfo != null ? pi.signingInfo.getApkContentsSigners() : null;
                if (sigs != null && sigs.length > 0) {
                    MessageDigest md = MessageDigest.getInstance("SHA-256");
                    byte[] d = md.digest(sigs[0].toByteArray());
                    StringBuilder hex = new StringBuilder();
                    for (byte b : d) {
                        hex.append(String.format("%02X", b));
                        if (hex.length() < d.length * 2) hex.append(':');
                    }
                    fingerprint = hex.toString();
                    shortFp = fingerprint.substring(0, 17) + "...";
                }
            }
        } catch (Throwable t) {
            fingerprint = "ERR " + t;
        }

        int bg = Color.parseColor("#FAF7F2");
        int card = Color.parseColor("#F1EAE0");
        int primary = Color.parseColor("#2B2620");
        int secondary = Color.parseColor("#6E655A");
        int accent = Color.parseColor("#B5643F");

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(22);
        root.setPadding(pad, dp(28), pad, dp(36));
        scroll.addView(root);

        TextView title = text("安装器测试壳子", 24, primary);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        root.addView(title);

        TextView sub = text(getPackageName(), 14, secondary);
        sub.setPadding(0, dp(4), 0, dp(18));
        root.addView(sub);

        LinearLayout cardView = new LinearLayout(this);
        cardView.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable CD = new GradientDrawable();
        CD.setColor(card);
        CD.setCornerRadius(dp(24));
        cardView.setBackground(CD);
        cardView.setPadding(dp(20), dp(18), dp(20), dp(20));
        root.addView(cardView);

        cardView.addView(label("版本名 versionName"));
        cardView.addView(value(versionName));
        cardView.addView(label("版本号 versionCode"));
        cardView.addView(value(String.valueOf(versionCode)));
        cardView.addView(label("签名证书 SHA-256（短码 " + shortFp + "）"));
        TextView fpView = value(fingerprint);
        fpView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        fpView.setTypeface(Typeface.MONOSPACE);
        cardView.addView(fpView);

        counterView = text("点击次数：0", 17, primary);
        counterView.setPadding(0, dp(22), 0, dp(12));
        root.addView(counterView);

        Button btn = new Button(this);
        btn.setText("点我 +1");
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        btn.setTextColor(Color.parseColor("#FFF8F2"));
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(accent);
        pill.setCornerRadius(dp(26));
        btn.setBackground(pill);
        btn.setStateListAnimator(null);
        btn.setPadding(dp(24), dp(12), dp(24), dp(12));
        btn.setOnClickListener(this);
        root.addView(btn, new LinearLayout.LayoutParams(dp(160), dp(52)));

        TextView hint = text("这是测试壳子，仅用于验证覆盖/降级安装。卸载即清除全部数据。", 13, secondary);
        hint.setPadding(0, dp(22), 0, 0);
        hint.setLineSpacing(0, 1.4f);
        root.addView(hint);

        setContentView(scroll);
    }

    private TextView label(String s) {
        TextView v = text(s, 12.5f, Color.parseColor("#8A7F72"));
        v.setPadding(0, dp(10), 0, dp(2));
        return v;
    }

    private TextView value(String s) {
        TextView v = text(s, 17, Color.parseColor("#2B2620"));
        v.setLineSpacing(0, 1.35f);
        return v;
    }

    private TextView text(String s, float sp, int color) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        return v;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
